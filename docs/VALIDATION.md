# Release validation · 4.1.0

The [Java 25 build](build-v41.txt) passed 71 tests, including 12 new tests covering the catalog, role threads, contradictory votes, out-of-scope input, strict formats and timeout handling. The [evidence audit](research/verification.txt) recomputes results from archived traces. See the [inventory](../studies/README.md) for scope.

Chromium rendered the local demo at 1340 px and 375 px. Checks covered the supported claim list, external source link, JSON export, comparison, arithmetic and mobile overflow. A synthetic burst of five requests with one inference slot admitted two and returned HTTP 429 to three. The UI test used local demo fixtures. The burst tested admission only.

The standalone notebook ran locally with cached checksum-matched downloads and the embedded JAR. Tests covered a live two-model claim with JFR extraction, plus a synthetic claim suite and checkpointed benchmark. The local test substituted a temporary path for the Colab directory and omitted the Colab browser download call. Hosted Colab, Drive synchronization, hosted Actions and native Windows launchers have not been exercised on this release here.

## Preserved 4.0 validation history

**Build** · Java 25 preview, Temurin 25.0.5.1, Maven 3.9.11 and Linux x86-64. Local inference ran on CPU through Ollama with Qwen 2.5 0.5B, SmolLM2 360M and Llama 3.2 1B. The machine and concurrent load varied across sessions. The timing data describe these checks only.

## What passed

- A clean Maven build ran 59 tests with zero failures, errors or skips. The breakdown is in [build-summary.txt](build-summary.txt). This includes V3 regression tests, streaming and cancellation, virtual reviewers, scheduler limits, reference isolation, exact arithmetic, structured reply rejection, telemetry compatibility and checkpoint recovery.
- A clean extraction exposed a timing race in a Phase 1 cancellation test. A losing critic could be interrupted while leaving the barrier before reaching its sleep. The test now counts interruption in both waiting states and still requires both cancellations. The focused assertion passed 250 consecutive repetitions.
- Chromium exercised the dashboard at desktop width and a 375-pixel viewport. The demo check covered false consensus, strategy comparison, role expansion, JSON download, history clearing and horizontal overflow. Actual devices can differ.
- The two-model browser check asked **12 + 15**. In the ordinary review run, all three roles returned 27. In the guided run, the independent role returned 37.69804057816701 while the other two returned 27. The exact calculator supported 27. The dashboard reported disagreement and selected the supported candidate. Both exported traces and aggregate JFR metrics are in **examples/smoke/**.
- The 40-row practice run was stopped at a batch boundary after four committed rows and resumed in a second JVM. All four SHA-256 values remained unchanged. Tests also exercise plan mismatch, mixed checkpoints and missing rows. This covers committed trial state. A provider call in progress may need to run again.
- The standalone notebook was exercised locally with its embedded JAR, local JDK and installed model weights. Both live and demo checks ran inference, JFR extraction, two analysis batches and results ZIP creation. The Colab installer, actual Colab session, Drive authorization, browser download on Android, GPU acceleration, native Windows launchers, Docker image and hosted CI have not been tested here.

![Guided two-model example with a disagreement](guided.png)

## Live records in this package

Seven completed development experiments contain 76 benchmark rows in total. Each row is one strategy on one question in one repetition. These runs include calibration data, repeated smoke questions, several code builds and V3 controls. Do not aggregate their correctness or compare their elapsed times across folders.

| Folder under examples | Rows | What happened |
| --- | ---: | --- |
| live | 6 | Earlier two-model integration test. Each of three strategies answered one of two questions correctly. The other task hit the generation limit. |
| paired | 4 | Earlier Llama comparison on one question. Neither of two V3 nor two V4 policies produced a timely correct answer. Both V3 calls timed out. |
| practice | 40 | Qwen on 20 new training items. SINGLE produced zero valid final lines. VERIFIED produced six valid finals and three correct answers. The prompt asks for the final line only and this tiny model often returned a bare letter or number. |
| routed | 4 | Two smoke items outside the practice set. LEARNED and SINGLE each answered one correctly. Both stopped on a truncated proposal for the other. This exercised loading and scoring. It does not demonstrate a useful routing decision. |
| all-strategies | 8 | Eight policies on one arithmetic question with Llama and a 30 s deadline. V3 single, static and adaptive, plus V4 VERIFIED, returned timely correct answers. The remaining four policies missed. |
| format-check | 8 | Four separate questions comparing VERIFIED with GUIDED. The guided run had four valid final answers and two correct answers. VERIFIED had no valid final answers. The prompts and generation constraints differ. |
| notebook | 6 | Local execution of the notebook benchmark with the release JAR and two models. Each strategy answered the arithmetic item correctly and missed the choice item. |

The first two runs predate the per-row plan fingerprint. They are historical snapshots for analysis. Later builds add stronger validation, updated telemetry and an opt-in guided policy. Keep example folders read-only and choose a fresh output folder for new runs. A shorter pre-release practice attempt was interrupted during development and is excluded. Separate one-question browser and CLI traces are outside the 76-row count. No synthetic test is included as model evidence.

The fitted **practice-router.json** illustrates model loading and training. Its labels reflect severe formatting failures. Both the training size and the amount of useful outcome variation are too small to rely on the fitted decisions. The full held-out V4 evaluation and a full load test remain open. No claim about improvement, robustness or publication readiness follows from these checks.

## V3 provenance

The project was built from the public GitHub archive of **Sriharsha216/jvm-debate-engine-v3** at commit **4994a23984e7b9653cfab2665e72c23fe00294dd** and the supplied **JVM_Debate_V4_Phase1.zip**. Original code for the four V3 policies and the V3 scoring functions is intact. The shared JFR reader recognizes both SUCCESS and COMPLETE events. The JFR recording name is version-neutral. The original Maven file and README are preserved in this directory.

The V3 CSV contains 1,300 rows across 150 distinct test question IDs, with 325 rows per policy, 630 original rows and 670 recovery rows. Its content and the three original dataset files are unchanged from the downloaded repository. The GitHub archive has LF line endings. Converting only the line endings to CRLF in memory reproduces all three hashes recorded by the V3 dataset manifest. **scripts/v4/verify.py** performs this check. Counting and hashing historical records do not rerun the original model experiment.

## Reading a result

Look at the raw calls before the aggregate table. COMPLETE means the model finished its stream. A valid key means the final answer was parseable. Correctness is a separate comparison against the dataset answer. Timely correctness also requires the deadline. The online consensus field uses the two solver replies and any explicitly available evidence. Only post-run scoring uses hidden dataset labels.

Keep model digests, plan files, original row files and inference settings together. Record host load, cache conditions and model server version when doing a larger study. Do not use the tiny examples to choose a winner.

## Colab fix 1

The previous notebook passed the entire Java output stream to the JSON decoder. A JVM line starting with a timestamp such as `[0.001s]` reproduced a delimiter error at column 7. The update directs JVM warnings to stderr and selects a single complete result object with the required fields. It saves the answer before reading JFR metrics. Benchmark analysis reads its own JSON file. If output is missing, ambiguous or unusable, the runtime keeps a diagnostic log outside the exported results and Drive backup. Such logs may contain the question and model output.

Run `python scripts/v4/test_colab.py` for the offline regression tests. The notebook was also checked locally with extra JVM container logging enabled. The Java executable and the inference policies are unchanged.
