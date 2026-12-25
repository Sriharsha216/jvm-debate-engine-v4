package io.jvmdebate.client;

import com.google.gson.*;
import io.jvmdebate.concurrency.Deadline;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

/** NDJSON streaming with bounded buffering and explicit cancellation of the HTTP subscription. */
public final class StreamingOllamaClient {
    public enum Status { COMPLETE, DEADLINE, PREDICTED_DEADLINE, PRESSURE, ADMISSION_TIMEOUT,
        TRUNCATED, PROTOCOL_ERROR, HTTP_ERROR, IO_ERROR }

    public record Request(String model, String system, String prompt, int outputBudget,
                          int contextBudget, double temperature, double topP, long seed,
                          String keepAlive, int expectedNonEmptyFrames, boolean jsonMode) {
        public Request {
            Objects.requireNonNull(model); Objects.requireNonNull(system); Objects.requireNonNull(prompt);
            Objects.requireNonNull(keepAlive);
            if (model.isBlank() || prompt.isBlank() || outputBudget <= 0 || contextBudget <= outputBudget
                    || !Double.isFinite(temperature) || temperature < 0 || !Double.isFinite(topP)
                    || topP <= 0 || topP > 1 || expectedNonEmptyFrames < 0)
                throw new IllegalArgumentException("Invalid generation options");
        }
    }

    public record Generation(Status status, String answer, int inputTokens, int outputTokens,
                             int nonEmptyFrames, long latencyMs, String detail) {
        /** Partial text is deliberately never returned as a usable candidate. */
        public Optional<String> completedAnswer() {
            return status == Status.COMPLETE && !answer.isBlank() ? Optional.of(answer) : Optional.empty();
        }
    }

    private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(25);
    private static final int MAX_LINE_BYTES = 256 * 1024;
    private static final int MAX_ANSWER_CHARS = 256 * 1024;
    private final HttpClient http;
    private final URI endpoint;
    private final InferenceLimiter limiter;
    private final BooleanSupplier pressure;
    private final Duration cleanupReserve;
    private final double predictionMargin;

    public StreamingOllamaClient(HttpClient http, URI endpoint, InferenceLimiter limiter,
                          BooleanSupplier pressure, Duration cleanupReserve, double predictionMargin) {
        this.http = Objects.requireNonNull(http);
        this.endpoint = Objects.requireNonNull(endpoint);
        this.limiter = Objects.requireNonNull(limiter);
        this.pressure = Objects.requireNonNull(pressure);
        this.cleanupReserve = Objects.requireNonNull(cleanupReserve);
        this.predictionMargin = predictionMargin;
        if (cleanupReserve.isNegative() || cleanupReserve.compareTo(Duration.ofDays(1)) > 0
                || !Double.isFinite(predictionMargin) || predictionMargin < 1) throw new IllegalArgumentException();
    }

    public Generation generate(Request req, Deadline deadline) throws InterruptedException {
        return generate(req, deadline, null);
    }

    public Generation generate(Request req, Deadline deadline, JsonObject schema) throws InterruptedException {
        long started = System.nanoTime();
        Deadline workDeadline = deadline.reserve(cleanupReserve);
        if (workDeadline.expired()) return empty(Status.DEADLINE, started, "No budget");
        if (pressure.getAsBoolean()) return empty(Status.PRESSURE, started, "JVM pressure");
        if (!limiter.acquire(workDeadline)) return empty(Status.ADMISSION_TIMEOUT, started, "Inference queue");
        try {
            if (workDeadline.expired()) return empty(Status.DEADLINE, started, "Queue consumed budget");
            if (pressure.getAsBoolean()) return empty(Status.PRESSURE, started, "JVM pressure after queue");
            return stream(req, workDeadline, started, schema);
        } finally {
            limiter.release();
        }
    }

    private Generation stream(Request req, Deadline deadline, long started, JsonObject schema) throws InterruptedException {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", req.model());
        payload.addProperty("prompt", req.prompt());
        payload.addProperty("system", req.system());
        payload.addProperty("stream", true);
        payload.addProperty("keep_alive", req.keepAlive());
        if (schema != null) payload.add("format", schema);
        else if (req.jsonMode()) payload.addProperty("format", "json");
        JsonObject options = new JsonObject();
        options.addProperty("temperature", req.temperature());
        options.addProperty("top_p", req.topP());
        options.addProperty("num_predict", req.outputBudget());
        options.addProperty("num_ctx", req.contextBudget());
        int cpuThreads = Integer.getInteger("jvmdebate.threads", 0);
        if (cpuThreads > 0) options.addProperty("num_thread", Math.min(cpuThreads, 128));
        options.addProperty("seed", req.seed());
        payload.add("options", options);

        Duration timeout = deadline.remaining();
        if (timeout.isZero()) return empty(Status.DEADLINE, started, "No HTTP budget");
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8)).build();

        Ndjson body = new Ndjson();
        CompletableFuture<HttpResponse<WireResult>> exchange = http.sendAsync(request, info -> {
            body.httpStatus = info.statusCode();
            return body;
        });
        try {
            while (true) {
                if (deadline.expired()) return body.abortResult(Status.DEADLINE, started, "Stream deadline");
                if (pressure.getAsBoolean()) return body.abortResult(Status.PRESSURE, started, "JVM pressure");
                // Frames are not guaranteed to correspond to model tokens.
                Progress p = body.progress;
                if (!exchange.isDone() && !p.done() && predictedOverrun(req, p, deadline))
                    return body.abortResult(Status.PREDICTED_DEADLINE, started, "Frame-rate forecast");

                try {
                    var response = exchange.get(Math.min(POLL_NANOS, deadline.remainingNanos()), TimeUnit.NANOSECONDS);
                    if (deadline.expired()) return body.abortResult(Status.DEADLINE, started, "Late completion");
                    WireResult w = response.body();
                    return new Generation(w.status(), w.status() == Status.COMPLETE ? w.text() : "",
                            w.inputTokens(), w.outputTokens(), pCount(body), elapsed(started), w.detail());
                } catch (TimeoutException ignored) {
                    // Continue polling even if NO bytes arrive (header or body stall).
                } catch (ExecutionException ex) {
                    WireResult known = body.result.isCompletedExceptionally() ? null : body.result.getNow(null);
                    if (known != null) return new Generation(known.status(), "", known.inputTokens(), known.outputTokens(), pCount(body), elapsed(started), known.detail());
                    Throwable cause = ex.getCause();
                    Status status = cause instanceof HttpTimeoutException ? Status.DEADLINE : Status.IO_ERROR;
                    return body.abortResult(status, started, cause == null ? "HTTP failure" : cause.toString());
                } catch (CancellationException ex) {
                    return body.abortResult(Status.IO_ERROR, started, "HTTP cancelled");
                }
            }
        } finally {
            // Handles both parent-thread interruption and all early-return paths.
            if (!exchange.isDone()) exchange.cancel(true);
            body.cancel();
        }
    }

    private boolean predictedOverrun(Request request, Progress p, Deadline deadline) {
        int expected = request.expectedNonEmptyFrames();
        if (expected == 0 || p.frames() < 4 || p.frames() >= expected) return false;
        long span = Math.max(1, System.nanoTime() - p.firstFrameNanos());
        double nsPerFrame = (double) span / (p.frames() - 1);
        double forecast = (expected - p.frames()) * nsPerFrame * predictionMargin;
        return forecast > deadline.remainingNanos();
    }

    private static int pCount(Ndjson body) { return body.progress.frames(); }
    private static long elapsed(long started) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started); }
    private static Generation empty(Status status, long started, String detail) {
        return new Generation(status, "", -1, -1, 0, elapsed(started), detail);
    }
    private record Progress(int frames, long firstFrameNanos, boolean done) {}
    private record WireResult(Status status, String text, int inputTokens, int outputTokens, String detail) {}

    /** One subscriber per exchange. Callbacks are serialized by Flow, while cancel is thread-safe. */
    private static final class Ndjson implements HttpResponse.BodySubscriber<WireResult> {
        private final CompletableFuture<WireResult> result = new CompletableFuture<>();
        private final AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();
        private final StringBuilder answer = new StringBuilder();
        private volatile Progress progress = new Progress(0, 0, false);
        private volatile int httpStatus;
        private WireResult terminal;

        @Override public CompletionStage<WireResult> getBody() { return result; }

        @Override public void onSubscribe(Flow.Subscription sub) {
            if (!subscription.compareAndSet(null, sub)) { sub.cancel(); return; }
            if (cancelled.get()) sub.cancel(); else sub.request(1);
        }

        @Override public void onNext(List<ByteBuffer> buffers) {
            if (cancelled.get()) return;
            try {
                if (httpStatus != 200) {
                    fail(Status.HTTP_ERROR, "HTTP " + httpStatus);
                    return;
                }
                for (ByteBuffer bytes : buffers) {
                    while (bytes.hasRemaining() && !cancelled.get()) {
                        byte b = bytes.get();
                        if (b == '\n') { decodeLine(); line.reset(); }
                        else {
                            if (line.size() >= MAX_LINE_BYTES) throw new IOException("NDJSON line too large");
                            line.write(b);
                        }
                    }
                }
                Flow.Subscription sub = subscription.get();
                if (!cancelled.get()) sub.request(1);
            } catch (Exception ex) { fail(Status.PROTOCOL_ERROR, ex.toString()); }
        }

        private void decodeLine() throws IOException {
            if (line.size() == 0) return;
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(line.toByteArray())).toString().strip();
            if (json.isEmpty()) return;
            if (terminal != null) throw new IOException("Frame after done");
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            if (obj.has("error")) { fail(Status.HTTP_ERROR, obj.get("error").toString()); return; }
            if (!obj.has("done") || !obj.get("done").isJsonPrimitive()
                    || !obj.getAsJsonPrimitive("done").isBoolean()) throw new IOException("Missing boolean done");
            if (obj.has("response")) {
                if (!obj.get("response").isJsonPrimitive() || !obj.getAsJsonPrimitive("response").isString())
                    throw new IOException("Invalid response field");
                String text = obj.get("response").getAsString();
                if (!text.isEmpty()) {
                    if (text.length() > MAX_ANSWER_CHARS - answer.length()) throw new IOException("Answer too large");
                    answer.append(text);
                    var p = progress;
                    progress = new Progress(p.frames()+1, p.frames()==0 ? System.nanoTime() : p.firstFrameNanos(), false);
                }
            }
            if (obj.get("done").getAsBoolean()) {
                String reason = obj.has("done_reason") && !obj.get("done_reason").isJsonNull()
                    ? obj.get("done_reason").getAsString() : "unknown";
                Status status = "stop".equals(reason) && !answer.toString().isBlank()
                    ? Status.COMPLETE : Status.TRUNCATED;
                terminal = new WireResult(status, answer.toString(), count(obj, "prompt_eval_count"),
                        count(obj, "eval_count"), reason);
                var p = progress;
                progress = new Progress(p.frames(), p.firstFrameNanos(), true);
            }
        }

        private static int count(JsonObject o, String name) {
            return o.has(name) && !o.get(name).isJsonNull() ? o.get(name).getAsInt() : -1;
        }

        @Override public void onError(Throwable throwable) {
            result.complete(new WireResult(Status.IO_ERROR, "", -1, -1, throwable.toString()));
        }
        @Override public void onComplete() {
            if (cancelled.get()) return;
            try {
                if (httpStatus != 200) { fail(Status.HTTP_ERROR, "HTTP " + httpStatus); return; }
                decodeLine(); // optional final newline
                if (terminal == null) fail(Status.PROTOCOL_ERROR, "EOF before done");
                else result.complete(terminal);
            } catch (Exception ex) { fail(Status.PROTOCOL_ERROR, ex.toString()); }
        }
        private void fail(Status status, String detail) {
            result.complete(new WireResult(status, "", -1, -1, detail));
            cancel();
        }
        void cancel() {
            cancelled.set(true);
            Flow.Subscription sub = subscription.get();
            if (sub != null) sub.cancel();
            result.cancel(false);
        }
        Generation abortResult(Status status, long started, String detail) {
            return new Generation(status, "", -1, -1, progress.frames(), elapsed(started), detail);
        }
    }
}
