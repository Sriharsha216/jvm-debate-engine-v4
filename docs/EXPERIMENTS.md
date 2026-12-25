# Experiment guide

## Question

When does another model call improve the chance of returning the correct answer before a deadline? Count invalid replies, timeouts and abstentions in the denominator. Track them separately as failure modes. Report output length, validity, timing and correctness together.

## What each policy does

| Policy | Behavior |
| --- | --- |
| SINGLE | Request one proposal. Keep conflicting answers visible, with a warning, for baseline measurement. |
| SEQUENTIAL | Request a blind solution and then a critique. Synthesize if needed. |
| VERIFIED | Fork the blind solver and critic under a common deadline using Java 25 structured concurrency. The name describes the review procedure. Evidence quality depends on the input. |
| GUIDED | Run the same review roles with an explicit one-field JSON schema on numeric and choice tasks. Validate the raw object, then convert it to a final line for the V3 grader. For TEXT the synthesizer must return two distinct punctuated sentences in fields first and second, under 35 whitespace-separated words in total. A missing or rejected synthesis causes abstention. |
| ADAPTIVE | Use evidence, predicted latency, resource limits and heuristic utility to decide whether to review or synthesize. |
| LEARNED | Replace the heuristic review gain with a fitted estimate of the change in timely correctness. Other gates remain active. |
| V3_SINGLE_AGENT, V3_FIXED_DEBATE, V3_STATIC_THRESHOLD, V3_ADAPTIVE_DEBATE | Invoke the original V3 implementation in live CLI benchmarks. These require a local llama3.2:1b primary and the default token setting of 1024. |

The two solvers see the same question. The blind solver cannot see the proposal. The critic can. Both review roles use the configured reviewer model. Synthesis uses the primary model. Same-model roles share training biases. Independent prompting does not establish statistical independence.

The default strategy is ADAPTIVE. With a cold history the forecast for each review starts at 25 seconds. On an arithmetic match or tight deadline the system may run only the proposer. Choose VERIFIED or GUIDED to request both reviews under available budgets.

## Claim verification in 4.1

Use CLAIM for one short English proposition and VERIFIED for three roles. Each receives a JSON schema with TRUE, FALSE and UNKNOWN. The critic sees the proposal. Two matching Boolean votes are required. A valid UNKNOWN contributes no Boolean vote. With a majority the engine checks the proposition using exact aliases in the local catalog. Conflicts or unknown propositions cause abstention. The SINGLE policy exposes the proposal even when evidence conflicts. The adaptive policies may skip reviews and withhold an answer when a quorum is missing. Numeric and choice checks use the separate rules below.

The trace stores the original role texts, vote keys, raw majority and evidence findings. In CLAIM mode FALSE_CONSENSUS requires three matching incorrect Boolean votes. A two-to-one error is a contradicted majority. For other formats the older two-solver definition applies. For TEXT the checker splits on simple punctuation and matches registered sentences. Any recognized contradiction blocks publication outside SINGLE. An unknown sentence prevents verification but may remain visible. This limited grammar can miss negation, paraphrases and context. Check original sources before using an answer.

See [the evidence note](research/JVM_V4_1_Research_Note.pdf) and [experiment inventory](../studies/README.md). The original bench command uses the existing graded datasets. Run the separate claims.py harness to test statements.

## Control logic

- Wall budgets are measured with the monotonic clock. The engine reserves 5% of a deadline for cleanup, bounded between 100 and 1,000 ms. The review sub-scope leaves up to 2,000 ms for later work. The HTTP client has its own cleanup allowance. Cancellation is cooperative, so the final trace can still be late.
- The Java client reads newline-delimited JSON and cancels the subscription on timeout or critical pressure. An interrupted or truncated stream never supplies a candidate. Only complete, valid values are selectable. Token reservations cover maximum output. Input, hidden reasoning and provider overhead can differ. Missing counts remain unknown.
- A shared fair semaphore bounds simultaneous live requests per engine. One slot serializes backend access even if the virtual threads overlap. Two slots allow concurrency. A backend may still serialize calls. The demo simulates role delays without using Ollama.
- The estimator tracks a separate exponentially weighted latency mean and variance per policy, role, model name and answer type. It starts at 15,000 ms and variance 25,000,000 ms², with smoothing 0.3. The upper estimate is the mean plus two standard deviations. For one slot, the review estimates add. With two or more slots the maximum is used.
- Review utility subtracts 0.25 times predicted deadline fraction, 0.15 times reserved token fraction and 0.08 times starting JVM heap fraction from predicted gain. The ADAPTIVE gain starts at 0.35 for a parseable response or 0.8 otherwise. A long question and a short answer each add 0.05. The heuristic parameters need independent calibration. The LEARNED estimator uses six inputs described in Router.java. A positive utility is necessary for adaptive review.
- Available memory estimates account for the cgroup limit if visible. Below 2 GiB of headroom or at 75% JVM heap use, optional calls stop. Below 1 GiB or at 90% heap use, the engine blocks new work and signals active streams. Ollama RSS is best effort on Linux. Unknown readings may be reported as -1. A memory sample cannot guarantee that the next allocation will fit.

## Evidence and answer validity

Numeric and choice baselines require the last nonblank line in the form `FINAL: 42` or `FINAL: B`. A bare answer is invalid under the inherited grader. GUIDED asks for a JSON number or a single uppercase option letter. The raw JSON is in the call detail. An out-of-range letter can be syntactically valid and still score as wrong. The guided condition changes decoding and the prompt, so analyze it separately. See [Ollama structured outputs](https://docs.ollama.com/capabilities/structured-outputs).

For simple numeric expressions, the engine checks parentheses, unary signs and the four basic operations with exact decimal arithmetic. Nonterminating divisions, arbitrary code, powers and word problems do not receive calculator evidence. A named reference may be supplied for a manual numeric or choice query. Exact arithmetic takes priority. A manual reference is trusted as entered. The software cannot authenticate the source. Neither the reference nor its label is sent to the models. Dataset answers are used after inference for scoring only.

| Field | Interpretation |
| --- | --- |
| SUPPORTED_AGREEMENT | The proposal and blind answer agree with available evidence. |
| UNVERIFIED_AGREEMENT | The proposal and blind answer agree with each other, without an outside check. |
| FALSE_CONSENSUS | The two solvers agree with each other and conflict with the calculator or supplied reference. |
| DISAGREEMENT / INCOMPLETE | Different valid keys, or fewer than two valid solver keys. |
| ABSTAIN_CONFLICT | Review did not resolve the conflict. The final answer is withheld. |
| falseConsensus in runs.csv | Post-run label using the dataset answer when two valid solver keys agree and are wrong. The engine never sees this label during inference. |

The critic does not count as a blind vote. Free text comparison folds case and whitespace only. There is no general factual search, semantic entailment check, intent inference or deception detector.

## Reproduce small checks

Run from the project root. Use fresh output directories. The model files must be installed for live experiments.

```sh
./run.sh ask --question "12 + 15" --type NUMERIC --policy VERIFIED --slots 2 --verifier smollm2:135m --tokens 512 --deadline 120000 --jfr recordings/example.jfr
./run.sh metrics --jfr recordings/example.jfr
./run.sh bench --data datasets/format-check.json --policies VERIFIED,GUIDED --deadline 30000 --tokens 240 --out results/v4/format
python scripts/v4/analyze.py results/v4/format
```

Each recording needs a new filename. The JFR metrics count completed model calls independently from valid answers. Quantiles there describe completed call durations. The analysis script uses trial wall times. A recording can include environment details, so review it before sharing.

To exercise the original four strategies alongside V4 on a single shared question, use this command. Leave the V4 thread override unset by invoking Java directly. For a longer study, decide the question split, deadline, repetitions and policies before collecting any test results.

```sh
ollama pull llama3.2:1b
java --enable-preview -Xmx512m -jar dist/jvm-debate-engine-v4.jar bench --model llama3.2:1b --limit 1 --deadline 30000 --tokens 1024 --policies SINGLE,V3_SINGLE_AGENT,V3_STATIC_THRESHOLD,V3_ADAPTIVE_DEBATE,V3_FIXED_DEBATE,SEQUENTIAL,VERIFIED,ADAPTIVE --out results/v4/llama
python scripts/v4/analyze.py results/v4/llama
```

The V3 client retains its original prompts and internal limits. Match the model digest, machine, slots, cache conditions, Ollama version, thread counts, deadlines and data. Record any differences in the report. A shared CLI setting alone does not equalize every provider parameter.

## Fit a routing model

The bundled practice weights demonstrate the workflow using weak, formatting-sensitive labels. Use them only for a functional check. The gain estimate is bounded to the interval from −1 to 1. It is not a confidence probability. Retrain after changing model versions, deadlines, decoding or hardware.

```sh
./run.sh bench --data datasets/routing-practice.json --tokens 240 --deadline 30000 --policies SINGLE,VERIFIED --out results/v4/training
python scripts/v4/train_router.py results/v4/training results/v4/my-router.json
./run.sh bench --data datasets/v4-smoke.json --tokens 240 --deadline 30000 --policies SINGLE,LEARNED --router results/v4/my-router.json --out results/v4/heldout
./run.sh serve --router examples/practice-router.json --tokens 240 --deadline 30000
```

For a prospective study, use **datasets/calibration.json** for training and **datasets/test.json** for evaluation. The training script requires live pairs on at least 12 distinct questions with completed single proposals. It fits ridge regression to the verified-minus-single difference in timely correctness. It refuses to overwrite a weights file. LEARNED checks model names, and the benchmark rejects overlap by question ID or stripped prompt hash. These checks cannot catch paraphrases. Inspect digests manually across training and testing. The V3 test set has already been used for V3. Reserve a fresh set for confirmatory claims.

## Recover an interrupted experiment

```sh
./run.sh bench --data datasets/test.json --model qwen2.5:0.5b --policies SINGLE,SEQUENTIAL,VERIFIED,ADAPTIVE --reps 2 --batch 8 --out results/v4/study
python scripts/v4/analyze.py results/v4/study
```

A full plan above has 1,200 trials. Each invocation adds at most eight. Repeat the same command to continue or remove the batch cap to finish. This plan is an example and has not been run as a full study.

- **plan.json** freezes the dataset hash, model tags and digests, run mode, policy order, seed, repetitions, deadline, token budget, slots, requested thread count, router fingerprint and selected runtime fields.
- **rows/** contains one atomically committed JSON per trial with the trace and policy state. The engine checks the ordered prefix and plan fingerprint on resume. Use a local filesystem with file locking and atomic rename. A single row in progress may run again. Backend caches, physical memory and kernels cannot be restored from a Java checkpoint.
- **runs.csv** and **summary.json** are regenerated at the end of a batch. If interrupted, the rows are authoritative. **analysis.json** contains counts, p95, stop reasons and exploratory paired estimates. The first policy is the reference. Paired deltas match question ID and repetition. The analysis resamples whole question IDs 5,000 times when there are at least ten distinct matched questions. Very small or incomplete samples do not support a broad conclusion.
- V4 uses strict monotonic deadlines. Offline tolerance checks based on integer milliseconds are sensitivity checks. Do not substitute them for recorded on-time flags.

## Local interface

The browser server listens on loopback only. GET /api/catalog returns source-linked facts. The HTTP service admits up to min(8, 2 × slots) active debates. It returns HTTP 429 with Retry-After of 2 seconds when full. This is an admission bound, separate from inference permits. GET /api/health and GET /api/status report service and model information. POST /api/ask and POST /api/benchmark accept JSON objects with fields question, type, policy, model, verifier, deadlineMs, tokens, seed, reference and source. Omitted values inherit launch settings. The benchmark endpoint compares three strategies for one input. Use the CLI for checkpointed studies.

```sh
curl -H 'Content-Type: application/json' -d '{"question":"12 + 15","type":"NUMERIC","policy":"GUIDED"}' http://127.0.0.1:8080/api/ask
```

For the separate Phase 1 platform-thread versus virtual-thread load harness, run the following only when ready for a sustained local workload. It schedules 10, 25 and 50 concurrent requests per mode. The two numeric settings after the model specify the inference cap and repetitions. The final zero disables a frame-count forecast.

```sh
java --enable-preview -Xmx512m -Djvmdebate.threads=2 -cp dist/jvm-debate-engine-v4.jar io.jvmdebate.telemetry.ConcurrencyBenchmark qwen2.5:0.5b 1 1 0
```
