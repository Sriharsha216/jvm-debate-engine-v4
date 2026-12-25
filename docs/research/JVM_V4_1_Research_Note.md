# When should a JVM debate engine withhold an answer?

Sri Harsha Nunna · Independent research · 25 December 2026

## Abstract

An answer can arrive on time and still be wrong. We examine whether a small, source-linked verifier can intercept errors after a three-role debate on Java 25. Across two runs with the same model assignment, the majority answered 17 of 18 registered propositions per run. It was wrong eight times. The verifier withheld those eight answers and retained nine correct answers. Swapping the models left only four supported answers. The exercise tests whether the implementation obeys its evidence rules. The registered claims overlap the answer key, so the results cannot establish accuracy on unseen questions.

## 1   Research question and prior work

Du et al. [1] studied how repeated exchanges between language models affect factuality and reasoning. Min et al. [2] evaluated long-form factual precision by checking smaller factual units against a knowledge source. These studies motivate a narrower question. Given fixed model replies and a limited source catalog, which answers should the system release?

We record the difference between a scheduled review, a valid reply and a supported conclusion. Our implementation uses a single review stage and a deterministic comparison. It neither reproduces the published studies nor assigns a FActScore to its outputs.

## 2   Decision procedure

The proposer answers first. A second solver works without seeing that reply. A critic receives the proposal. The two review tasks use Java 25 structured concurrency [3] and share a deadline. A separate permit limits model access. With one permit, the requests can wait concurrently while the model serves one call at a time.

For a claim, each role returns TRUE, FALSE or UNKNOWN. Two matching Boolean votes form a majority. UNKNOWN contributes no vote. The verifier then checks the proposition and the majority label against its catalog. Without a quorum, a catalog entry or a match, the system withholds the answer. A reviewer can inspect the votes and the reason.

> Example · The claim “A heap requires unique keys” fails for a binary min-heap. The array [1, 3, 2, 3] has two equal keys and meets the parent–child ordering requirement [4]. The engine checks this counterexample locally. The JVM memory heap is a different concept.

---

# Model roles and selective answers

## 3   Experimental design

We used Qwen2.5 0.5B and SmolLM2 135M via Ollama 0.6.8 on Linux CPU, with Java 25, a 512 MiB Java heap cap, one inference permit, seed 42, a 320-token output budget and a 60-second request deadline. Each run covered the same 20 prompts. Eighteen were registered statements about nine facts, one true and one false form per fact. Two were outside the catalog. Prompts omitted the source links and reference labels.

Qwen proposed and SmolLM2 handled both reviews in runs A and B. We reversed the assignment in exploratory run C after seeing the original votes. The runs used three builds with the same claim logic. Each recorded 60 calls. All 60 requests across runs finished within the deadline, including abstentions. Median request times were 2.812 s, 3.065 s and 3.293 s, respectively, rounded to milliseconds.

## 4   Paired outcomes on 18 known statements

| Decision per run | Correct | Wrong | Withheld | Coverage |
| --- | --- | --- | --- | --- |
| A or B · majority | 9 | 8 | 1 | 94.4% |
| A or B · checked | 9 | 0 | 9 | 50.0% |
| C · majority | 4 | 1 | 13 | 27.8% |
| C · checked | 4 | 0 | 14 | 22.2% |

Coverage counts emitted answers divided by 18. The two rows for each configuration reuse the same votes. We computed both decisions on each trace. The two out-of-catalog prompts were withheld in all three runs and excluded from the table.

Every Boolean majority was TRUE. In each of A and B, the proposer alone yielded two correct answers, two errors and 14 abstentions. The blind reviewer alone got 10 right and eight wrong. No live run contained a unanimous wrong Boolean vote. A synthetic test covers that failure mode. A contradicted two-vote majority is a separate event.

> The filter removed errors without adding correct answers. An always-TRUE baseline would also get nine of these 18 statements right. A direct catalog lookup already has all 18 labels by design. These results give no reason to prefer three model calls for a question that can be answered by lookup alone.

---

# Timing, concurrency and output quality

## 5   Earlier experiments with the V4 prototype

The archived experiments use earlier programs and different tasks. We report them separately so that a completed synthesis is never counted as a verified answer. The 1,300 historical V3 records also remain separate.

In a high-load harness, each environment ran two repetitions at 10, 25 and 50 simultaneous requests per thread mode with one inference permit. Java Flight Recorder and the runtime thread flag agreed that the independent and critic tasks in both role checks used virtual threads [5]. The following counts measure timely nonempty answers, including fallback proposals.

| Site | Virtual threads | Platform threads | Timely syntheses |
| --- | --- | --- | --- |
| Local Linux | 122 / 170 | 116 / 170 | 0 / 340 |
| Colab | 96 / 170 | 95 / 170 | 0 / 340 |

The 680 requests produced no timely synthesis. High contention for one backend slot limited the opportunity for multiple calls to finish. The workloads share queues, and each load had few repetitions. The data do not establish a throughput advantage for either thread mode.

## 6   Low-load and synthesis-only checks

In a separate 128-request study, a compact profile shortened role prompts and added a structured critique. At each site the original profile produced zero timely syntheses in 32 requests. The table shows timely syntheses for the compact profile, pooling the two thread modes. The question mix changed with load.

| Compact profile | Load 1 | Load 2 | Load 5 | Total |
| --- | --- | --- | --- | --- |
| Local Linux | 4 / 4 | 8 / 8 | 5 / 20 | 17 / 32 |
| Colab | 4 / 4 | 8 / 8 | 3 / 20 | 15 / 32 |

The replay isolated seven distinct synthesis contexts from three questions. Both sites produced the same 14 response texts. Per site, the plain prompt returned two sentences in 3/7 cases. Revised instructions with two JSON fields did so in 6/7. Under the stricter requirement of two distinct sentences and fewer than 35 words, the respective counts were 0/7 and 1/7. The prompt and schema changed together.

The heap error in context C04 appeared in both methods at each site. A rule developed after inspecting C04 flagged all four instances. The other 24 responses remained unverified. This is a regression test for a known failure and cannot estimate recall on new errors.

---

# Evidence boundaries and reproducibility

## 7   What the verifier can establish

The binary min-heap check uses a witness [4]. The virtual-thread check reads the daemon flag from a newly created, unstarted virtual thread [5]. The JVM stack and heap statements follow sections 2.5.2 and 2.5.3 of the Java Virtual Machine Specification [6]. The five collection and map checks compare local null-handling behavior with their Java API contracts [7–11].

The software recognizes a fixed list of English statements and selected variants. It does not retrieve new evidence at inference time. The free-text path uses simple sentence boundaries and may miss qualifications, negation or paraphrase. Unrecognized free text may still be displayed with an explicit warning. A verified claim and an unverified free-text answer have different meanings.

## 8   Limitations and next experiment

The two reviewers share one model, and the critic sees the proposal. The votes are correlated. Repeated prompts, a single seed, post hoc rule design and a balanced catalog preclude general accuracy claims. For a confirmatory comparison, freeze the rules and policies first. Obtain independent labels for fresh questions and include unsupported cases. Compare direct lookup, one model and full review on matched hardware. Report wrong answers, coverage, deadline misses and latency together.

The release contains raw traces, model digests and scoring code under studies. Running scripts/v4/audit_evidence.py with Python 3.10+ and JDK 25 recomputes the tables from stored records without downloading models. Source links support definitions. All performance counts here come from the project records.

## References

1. [Y. Du et al. Improving Factuality and Reasoning in Language Models through Multiagent Debate. ICML, 2024, pp. 11733–11763.](https://proceedings.mlr.press/v235/du24e.html)
2. [S. Min et al. FActScore: Fine-grained Atomic Evaluation of Factual Precision in Long Form Text Generation. EMNLP, 2023.](https://aclanthology.org/2023.emnlp-main.741/)
3. [Oracle. Java SE 25 API, StructuredTaskScope (preview).](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/concurrent/StructuredTaskScope.html)
4. [Python Software Foundation. heapq — Heap queue algorithm.](https://docs.python.org/3/library/heapq.html)
5. [Oracle. Java SE 25 API, Thread.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Thread.html)
6. [Oracle. The Java Virtual Machine Specification, Java SE 25, sections 2.5.2–2.5.3.](https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html)
7. [Oracle. Java SE 25 API, HashSet.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/HashSet.html)
8. [Oracle. Java SE 25 API, ArrayList.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/ArrayList.html)
9. [Oracle. Java SE 25 API, ArrayDeque.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/ArrayDeque.html)
10. [Oracle. Java SE 25 API, PriorityQueue.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/PriorityQueue.html)
11. [Oracle. Java SE 25 API, HashMap.](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/HashMap.html)
