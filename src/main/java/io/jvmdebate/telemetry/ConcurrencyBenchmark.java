package io.jvmdebate.telemetry;

import io.jvmdebate.agent.*;
import io.jvmdebate.client.*;
import io.jvmdebate.concurrency.*;
import io.jvmdebate.concurrency.StructuredConcurrencyDebateExecutor.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

/**
 * Live load smoke benchmark, NOT the held-out accuracy experiment.
 * Each request has a shared end-to-end 60 s deadline. Global inference cap defaults to one.
 */
public final class ConcurrencyBenchmark {
    public static void main(String[] args) throws Exception {
        String model = args.length > 0 ? args[0] : "llama3.2:1b";
        int cap = args.length > 1 ? Integer.parseInt(args[1]) : 1;
        int reps = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        int frames = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        if (reps < 1) throw new IllegalArgumentException("repetitions");
        Path root = Path.of("results/v4/concurrency", UUID.randomUUID().toString());
        Files.createDirectories(root);
        Path csv = root.resolve("concurrency.csv");
        var limiter = new InferenceLimiter(cap);
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
             var pressure = new JvmPressureMonitor(.90, Duration.ofMillis(200), Duration.ofSeconds(1), false);
             var out = Files.newBufferedWriter(csv)) {
            var client = new StreamingOllamaClient(http, URI.create("http://127.0.0.1:11434/api/generate"),
                    limiter, pressure, Duration.ofMillis(100), 1.25);
            var agents = new OllamaDebateAgents(client, model, 2048, 128, 42, frames);
            Files.writeString(root.resolve("config.txt"), "model="+model+"\ninferenceCap="+cap+"\nrepetitions="+reps+"\nexpectedFrames="+frames+"\ncontext=2048\noutputBudget=128\nseed=42\njava="+System.getProperty("java.version")+"\n");
            // Explicit warmup, outside the measurements.
            agents.propose("Explain a JVM in one sentence.", Deadline.after(Duration.ofSeconds(120)));
            out.write("rep,mode,requests,inference_cap,request_index,latency_ms,deadline_met,has_answer,stop,batch_pinned_events,batch_pinned_ms\n");
            for (int rep=1; rep<=reps; rep++) {
                for (int load : new int[]{10,25,50}) {
                    // Alternate ordering on even repetitions to reduce ordering bias.
                    ThreadMode[] order = rep % 2 == 1 ? ThreadMode.values()
                            : new ThreadMode[]{ThreadMode.PLATFORM, ThreadMode.VIRTUAL};
                    for (ThreadMode mode : order) {
                        Path jfr = root.resolve("r"+rep+"-"+mode+"-"+load+".jfr");
                        List<Result> results = run(agents, mode, load, jfr);
                        long pins = 0;
                        double pinMs = 0;
                        try (var file = new RecordingFile(jfr)) {
                            while (file.hasMoreEvents()) {
                                var e = file.readEvent();
                                if (e.getEventType().getName().equals("jdk.VirtualThreadPinned")) {
                                    pins++; pinMs += e.getDuration().toNanos()/1e6;
                                }
                            }
                        }
                        for (int i=0;i<results.size();i++) {
                            var r = results.get(i);
                            out.write(rep+","+mode+","+load+","+cap+","+i+","+r.elapsedMs()+","+r.deadlineMet()
                                    +","+!r.answer().isBlank()+","+r.reason()+","+pins+","+pinMs+"\n");
                        }
                        out.flush();
                        System.out.printf("%s %d: %d results; %d pin events%n", mode, load, results.size(), pins);
                    }
                }
            }
        }
        System.out.println("Saved " + csv);
    }

    private static List<Result> run(DebateAgents agents, ThreadMode mode, int load, Path jfr) throws Exception {
        var engine = new StructuredConcurrencyDebateExecutor(agents, AnswerValidator.structural(),
                new Config(mode, Policy.FIRST_VALID, 2, Duration.ofSeconds(5)));
        try (var recording = new Recording();
             var pool = mode == ThreadMode.VIRTUAL ? Executors.newVirtualThreadPerTaskExecutor()
                    : Executors.newFixedThreadPool(load)) {
            recording.enable("jdk.VirtualThreadPinned").withThreshold(Duration.ofMillis(1)).withStackTrace();
            recording.enable("jdk.GCPhasePause").withThreshold(Duration.ZERO);
            recording.enable("jdk.CPULoad").withPeriod(Duration.ofSeconds(1));
            recording.setMaxSize(32L*1024*1024);
            CountDownLatch ready = new CountDownLatch(load);
            CountDownLatch gate = new CountDownLatch(1);
            List<Future<Result>> tasks = new ArrayList<>();
            recording.start();
            try {
                for (int i=0;i<load;i++) {
                    int index = i;
                    tasks.add(pool.submit(() -> {
                        ready.countDown(); gate.await();
                        return engine.execute("Explain in two sentences the difference between "+switch(index%3) {
                            case 0 -> "a process and a thread";
                            case 1 -> "JDK and JVM";
                            default -> "a heap and a stack";
                        }+".", Duration.ofSeconds(60));
                    }));
                }
                if (!ready.await(10, TimeUnit.SECONDS)) throw new TimeoutException("Workers not ready");
                gate.countDown();
                List<Result> results = new ArrayList<>();
                for (Future<Result> task : tasks) results.add(task.get(70, TimeUnit.SECONDS));
                return results;
            } finally {
                gate.countDown();
                tasks.forEach(t -> t.cancel(true));
                recording.stop();
                recording.dump(jfr);
            }
        }
    }
}
