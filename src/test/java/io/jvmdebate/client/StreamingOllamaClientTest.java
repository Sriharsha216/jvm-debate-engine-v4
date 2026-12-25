package io.jvmdebate.client;

import com.sun.net.httpserver.*;
import io.jvmdebate.concurrency.Deadline;
import org.junit.jupiter.api.*;
import java.io.*;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;
import static io.jvmdebate.client.StreamingOllamaClient.Status.*;

@Timeout(12)
class StreamingOllamaClientTest {
    private HttpServer server;
    private ExecutorService serverPool;
    private HttpClient http;
    @AfterEach void close() {
        if (server != null) server.stop(0);
        if (serverPool != null) serverPool.shutdownNow();
        if (http != null) http.shutdownNow();
    }
    private StreamingOllamaClient client(HttpHandler handler, BooleanSupplier pressure, InferenceLimiter limiter)
            throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        serverPool = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverPool);
        server.createContext("/api/generate", handler);
        server.start();
        http = HttpClient.newHttpClient();
        return new StreamingOllamaClient(http, URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/api/generate"),
                limiter, pressure, Duration.ZERO, 1.25);
    }
    private static StreamingOllamaClient.Request request(int expectedFrames) {
        return new StreamingOllamaClient.Request("test","system","question",128,2048,.3,.9,42,"5m",expectedFrames,false);
    }
    private static void headers(HttpExchange x) throws IOException {
        x.getRequestBody().readAllBytes();
        x.getResponseHeaders().set("Content-Type","application/x-ndjson");
        x.sendResponseHeaders(200,0);
    }
    private static void send(HttpExchange x, String line) throws IOException {
        x.getResponseBody().write(line.getBytes(StandardCharsets.UTF_8));
        x.getResponseBody().flush();
    }
    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Test void completeNdjsonAndMetrics() throws Exception {
        var c = client(x -> {
            try (x) {
                headers(x);
                send(x,"{\"response\":\"Hello \",\"done\":false}\n");
                send(x,"{\"response\":\"world\",\"done\":false}\n");
                send(x,"{\"response\":\"\",\"done\":true,\"done_reason\":\"stop\",\"prompt_eval_count\":11,\"eval_count\":2}");
            }
        }, () -> false, new InferenceLimiter(1));
        var r = c.generate(request(0), Deadline.after(Duration.ofSeconds(3)));
        assertEquals(COMPLETE,r.status()); assertEquals("Hello world",r.completedAnswer().orElseThrow());
        assertEquals(11,r.inputTokens()); assertEquals(2,r.outputTokens()); assertEquals(2,r.nonEmptyFrames());
    }

    @Test void stalledHeadersRespectDeadline() throws Exception {
        var c = client(x -> { try (x) { x.getRequestBody().readAllBytes(); sleep(8000); } },
                () -> false, new InferenceLimiter(1));
        long start=System.nanoTime();
        var r = c.generate(request(0), Deadline.after(Duration.ofMillis(300)));
        assertEquals(DEADLINE,r.status()); assertTrue(r.completedAnswer().isEmpty());
        assertTrue(Duration.ofNanos(System.nanoTime()-start).toMillis() < 3000);
    }

    @Test void stalledBodyAbortsAndReleasesPermit() throws Exception {
        var limiter = new InferenceLimiter(1);
        var c = client(x -> {
            try (x) {
                headers(x);
                send(x,"{\"response\":\"partial\",\"done\":false}\n");
                sleep(8000);
            }
        }, () -> false, limiter);
        var r = c.generate(request(0), Deadline.after(Duration.ofMillis(700)));
        assertEquals(DEADLINE,r.status()); assertTrue(r.completedAnswer().isEmpty());
        assertTrue(limiter.acquire(Deadline.after(Duration.ofMillis(200))));
        limiter.release();
    }

    @Test void pressureDuringStallAborts() throws Exception {
        AtomicBoolean high=new AtomicBoolean();
        var c = client(x -> {
            try (x) {
                headers(x);
                send(x,"{\"response\":\"partial\",\"done\":false}\n");
                high.set(true); sleep(8000);
            }
        }, high::get, new InferenceLimiter(1));
        var r = c.generate(request(0), Deadline.after(Duration.ofSeconds(5)));
        assertEquals(PRESSURE,r.status()); assertTrue(r.completedAnswer().isEmpty());
    }

    @Test void predictionCancelsWithoutAcceptingPartial() throws Exception {
        var c = client(x -> {
            try (x) {
                headers(x);
                for (int i=0;i<5;i++) {
                    send(x,"{\"response\":\"x\",\"done\":false}\n"); sleep(60);
                }
                sleep(8000);
            } catch (IOException ignored) { /* client cancelled */ }
        }, () -> false, new InferenceLimiter(1));
        var r = c.generate(request(1000), Deadline.after(Duration.ofSeconds(4)));
        assertEquals(PREDICTED_DEADLINE,r.status()); assertTrue(r.completedAnswer().isEmpty());
    }

    @Test void callerInterruptCancelsAndReleasesPermit() throws Exception {
        var limiter = new InferenceLimiter(1);
        CountDownLatch entered = new CountDownLatch(1);
        var c = client(x -> {
            try (x) { headers(x); entered.countDown(); sleep(8000); }
        }, () -> false, limiter);
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread worker = Thread.ofVirtual().start(() -> {
            try { c.generate(request(0), Deadline.after(Duration.ofSeconds(8))); }
            catch (InterruptedException ex) { interrupted.set(true); }
        });
        assertTrue(entered.await(3,TimeUnit.SECONDS));
        worker.interrupt(); worker.join(2000);
        assertFalse(worker.isAlive()); assertTrue(interrupted.get());
        assertTrue(limiter.acquire(Deadline.after(Duration.ofMillis(200))));
        limiter.release();
    }

    @Test void missingDoneAndTruncationAreNotAnswers() throws Exception {
        var c = client(x -> {
            try (x) { headers(x); send(x,"{\"response\":\"partial\",\"done\":false}\n"); }
        }, () -> false, new InferenceLimiter(1));
        assertEquals(PROTOCOL_ERROR,c.generate(request(0),Deadline.after(Duration.ofSeconds(3))).status());
    }

    @Test void lengthStopRejected() throws Exception {
        var c = client(x -> {
            try (x) { headers(x); send(x,"{\"response\":\"partial\",\"done\":true,\"done_reason\":\"length\"}\n"); }
        }, () -> false, new InferenceLimiter(1));
        var r=c.generate(request(0),Deadline.after(Duration.ofSeconds(3)));
        assertEquals(TRUNCATED,r.status()); assertTrue(r.completedAnswer().isEmpty());
    }

    @Test void non200Rejected() throws Exception {
        var c = client(x -> {
            try (x) {
                x.getRequestBody().readAllBytes(); x.sendResponseHeaders(503,0);
                send(x,"unavailable");
            }
        }, () -> false, new InferenceLimiter(1));
        assertEquals(HTTP_ERROR,c.generate(request(0), Deadline.after(Duration.ofSeconds(3))).status());
    }
}
