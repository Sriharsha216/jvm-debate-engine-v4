# JVM Debate Engine V4 — Phase 1 source bundle

**Status: implementation candidate, not compiled/tested in the authoring workspace.**
The V3 repository was unavailable for inspection (empty workspace and Git TLS failure); the local toolchain has only a Java 21 runtime and no Maven or Java 25 compiler. This is an isolated Maven module for verification before merging into a new branch of V3. No V3 files or empirical results were edited.

## Planned repository layout

```
jvm-debate-engine-v4/
  pom.xml
  README.md
  LICENSE
  src/main/java/io/jvmdebate/
    agent/         # Phase 1: DebateAgents, AnswerValidator, OllamaDebateAgents
    concurrency/   # Phase 1: Deadline, StructuredConcurrencyDebateExecutor
    client/        # Phase 1: StreamingOllamaClient, InferenceLimiter
    telemetry/     # Phase 1: JvmPressureMonitor, ConcurrencyBenchmark
    controller/    # later: LearnedRouter, RouterFeatures, RouterDecision
    predictor/     # later: VarianceAwarePredictor, AtomicPredictorCheckpoint
    api/           # later: migrate V3 REST server + adapter
    benchmark/     # later: multi-model runner and result schemas
    evaluation/    # retain V3 answer normalizers and evaluation
  src/test/java/io/jvmdebate/...
  datasets/
  results/v3/      # preserve original raw data and provenance
  results/v4/      # new measurements only
  dashboard/
  scripts/         # later: reproduction and stats
  Dockerfile       # later
```

Existing V3 source packages are not renamed blindly. Move classes only after checking their callers. During merge keep V3's existing dependencies/plugins and add the compiler preview, Surefire preview, and Java 25 enforcer configuration from this pom; merge any existing argLine rather than replacing it. Prefer executing Java with `--enable-preview` directly. Do not set the release to 21 or use the old `joinUntil` API.

## Phase acceptance (Windows PowerShell)

Open the extracted directory in PowerShell:

```powershell
java -version
mvn -version
mvn clean test
```

Expect 15 test methods (6 concurrency + 9 streaming), no Ollama required. Do not treat this count as a passed result. If build fails, share the full error. No Git push until tests pass and the integration diff is reviewed.

## Optional live smoke/load comparison

Ollama must be running on localhost. Use a local model already pulled; leave normal RAM and pagefile protection enabled. The cap is 1 across all requests and roles. The load runner uses an outer platform fixed pool of load size vs virtual-thread-per-request; the inner scope creates either platform or virtual threads per critic (not pooled platform critic threads).

```powershell
ollama list
mvn -q package dependency:copy-dependencies
if ($LASTEXITCODE -eq 0) {
    java --enable-preview -cp "target/classes;target/dependency/*" io.jvmdebate.telemetry.ConcurrencyBenchmark llama3.2:1b 1 1 0
}
```

Arguments are model, inference cap, repetitions, expected nonempty response frames (0 disables prediction). Run once with cap 1, later repeat with a pilot-calibrated estimate for the forecast. The 10/25/50 request groups can take several minutes. They are deliberately concurrent **requests**, not 50 simultaneous Ollama generations. Run the larger groups only after verifying memory and smaller tests. The warmup is not scored. Results go into a new UUID directory under results/v4/concurrency; no V3 overwrite. Batch pin counts/durations repeat on each request row: aggregate once per (rep,mode,requests). A zero count is meaningful only for the configured JFR threshold and recording window. This is a live smoke/stress comparison, not an accuracy or definitive throughput study. JFR overhead and frozen randomized scientific experiments belong to Modules 5/6.

## Integration boundary and guarantees

- Inject one shared StreamingOllamaClient, HttpClient, and InferenceLimiter into all request handlers. Do not create a new limiter per request. The adapter runs the real Ollama generate endpoint. Use cap 1 on the 8GB laptop by default; concurrent critics then race for admission, not actual parallel model compute. Cancellation of an HTTP exchange is best-effort on the remote runner; the client cannot prove Ollama immediately reclaimed compute or RAM.
- The proposer remains a dependency of critic tasks, synthesis remains dependent on accepted critiques. Parallelize the critics only. The joiner cancels slow tasks when the first structurally valid response or quorum is reached. Matching candidate keys count votes from distinct specialties; same-model agents are correlated. The included structural validator only rejects blank text and normalizes whitespace. Inject a stronger evaluator (e.g. V3 answer normalizer for benchmark format); do not feed ground-truth labels to the live policy. No self-reported confidence is treated as calibrated probability.
- Each request has a monotonic deadline derived from a duration or Instant; the critic phase reserves synthesis time. Streaming polls every 25 ms including stalled headers/body, closes/cancels the HTTP subscription on abort and preserves only completed stop output. If synthesis aborts, return accepted proposer; if proposer aborts, return no answer. StructuredTaskScope.close waits for children; hard real-time guarantees are not possible with uncooperative code, OS scheduling or GC pauses. The tests assume cooperative agents, as the streaming adapter is designed to be.
- Forecast estimates remaining response frames from a configurable expected frame count and measured rate (including stalls) after 4 nonempty frames; frames are not model tokens. Use independent pilot data to calibrate estimates by model/role/task. Exact Ollama token metrics are only known on a completed final frame. Aborted token counts are unknown (-1); no zeros invented.
- The JVM pressure monitor uses MemoryMXBean and optionally JFR GC pauses (delivery is asynchronous). The live load runner uses heap monitoring and offline JFR recording only, so it does not incur continuous RecordingStream overhead; the caller may enable live JFR for streaming decisions via the constructor. Cgroup, host and Ollama-process memory telemetry remain Module 3.
- The V3 data included 510 basic notebook-log records and 670 detailed recovery checkpoints, plus earlier full records. It cannot be assumed to have matched entropy, exact dynamic features, or counterfactual agent labels for every run. Audit data availability before training, and use question-disjoint calibration/evaluation with prospective V4 logging. V3 artifacts are immutable evidence, not new V4 results.

## Next development gate

1. Run tests on JDK 25.
2. Review V3 pom and package integration; add one experimental endpoint without changing V3 behavior.
3. Verify live cancellation (Ollama server logs/CPU and local JFR), then concurrent batches.
4. Commit phase 1 only after evidence. Modules 3–6 are not implemented or claimed in this bundle.
