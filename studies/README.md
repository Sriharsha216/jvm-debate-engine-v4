# Experiment inventory

The studies use different tasks and outcomes. Do not add their denominators together. The [paper draft](../docs/research/JVM_V4_1_Research_Note.pdf) interprets them. The [offline audit](../docs/research/verification.txt) records the recomputed results.

## Three live claim runs

| Directory | Proposer | Both reviewers | Accepted on 18 known claims | Saved runner |
| --- | --- | --- | --- | --- |
| claims-live (A) | Qwen2.5 0.5B | SmolLM2 135M | 9 | runner.jar in A |
| claims-repeat (B) | Qwen2.5 0.5B | SmolLM2 135M | 9 | runner.jar in B |
| claims-swapped (C) | SmolLM2 135M | Qwen2.5 0.5B | 4 | dist/jvm-debate-engine-v4.jar |

Open paired.csv for a row per question. A blank vote key means that no Boolean vote was cast. The raw text and call status in traces.jsonl distinguish UNKNOWN from a failure. Blank after_gate means abstention. Each run contains 18 statements about nine registered facts and two out-of-scope controls, with three calls each. All controls were withheld. The three runs used the same 20 prompts. The 180 calls are repeated measurements. They provide no independent test of factual generalization.

Run A used a directly assembled development JAR. Run B used the Maven release build before minor UI and help-text edits. Run C used the shipped JAR. Each environment.json identifies exact artifacts, model digests, seed and limits. A and B produced the same per-role decisions. C is an exploratory check prompted by the concentration of TRUE votes. In notebook-smoke, heap.json is one separate local live execution of the embedded notebook with JFR metrics. It is excluded from the study totals.

## Earlier evidence in archive

| File | What to inspect |
| --- | --- |
| JVM_V4_Thread_Evidence.zip | Earlier Java harness, JFR role check, worker probes, Linux 340-request results and study notebook |
| study-2cc03eeaa5-complete.zip | Matched Colab 340-request thread run |
| JVM_V4_Low_Load_Study.zip | Low-load source, notebook and original Linux run |
| JVM_V4_Replication_Evidence.zip | Both low-load inputs for 128 requests, the seven replay contexts and 14 Linux synthesis calls. The original Linux input overlaps the previous archive. |
| format-97d878397c-complete.zip | Matching 14-call Colab replay, raw responses and per-case scores |
| JVM_V4_Evidence_Prototype.zip | Early Java verifier and design notes preserved for provenance |

The archived packages are frozen. Use the current notebook in colab for V4.1. The older notebooks use the respective study binaries. The scoring script in scripts/v4/score_replay.py matches the original recorded SHA-256.

## Reproduce the checks

From the project root, use Python 3.10+ and Java 25. The first command checks the stored results using temporary output directories. It needs no Ollama installation. The next commands create new directories and require both local models in a running Ollama instance. The harness records the installed model digests. Compare them with the archived runs before comparing results.

```sh
python scripts/v4/audit_evidence.py
python scripts/v4/claims.py --out results/v4/forward
python scripts/v4/claims.py --primary smollm2:135m --reviewer qwen2.5:0.5b --out results/v4/reversed
```

For a synthetic test, use `python scripts/v4/claims.py --demo --out results/v4/fixtures`. Do not include its answers in model results. Use a fresh directory for each new study. A run must have COMPLETE in status.txt before analysis. Keep all raw traces when reporting a result.
