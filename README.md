<div align="center">

# JVM Debate Engine

**Resource-Aware Concurrent Multi-Agent AI Orchestration**

`Version 4.0` · `Java 25` · `Local AI Inference`


![Java](https://img.shields.io/badge/Java-25-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![JVM](https://img.shields.io/badge/JVM-Virtual%20Threads-007396?style=flat-square)
![Ollama](https://img.shields.io/badge/Ollama-Local%20AI-222222?style=flat-square&logo=ollama)
![Maven](https://img.shields.io/badge/Maven-Build-C71A36?style=flat-square&logo=apachemaven)
![License](https://img.shields.io/badge/License-MIT-2EA44F?style=flat-square)
[![Build](https://github.com/Sriharsha216/jvm-debate-engine-v4/actions/workflows/verify.yml/badge.svg?branch=main)](https://github.com/Sriharsha216/jvm-debate-engine-v4/actions/workflows/verify.yml)
</div>

---

> **01 — Overview**

JVM Debate Engine is a Java-based framework for resource-aware multi-agent LLM inference under memory, token and deadline constraints.

Version 4 extends the architecture introduced in [Version 3](https://github.com/Sriharsha216/jvm-debate-engine-v3) with concurrent agent execution, learned execution policies, improved runtime resource management, deterministic experiment recovery and evidence-based verification.

The framework explores efficient multi-agent collaboration without treating agent agreement as a guarantee of correctness.

> **02 — Evolution from V3 to V4**

| Component | Version 3 | Version 4 |
| :--- | :--- | :--- |
| Agent Execution | Sequential | Concurrent and adaptive |
| Concurrency | Conventional execution | Virtual Threads and Structured Concurrency |
| Quality Estimation | Heuristic | Learned execution policy |
| Resource Monitoring | Conservative memory measurement | System and container-aware monitoring |
| Experiment Recovery | Approximate reconstruction | Persistent predictor state |
| Model Evaluation | Single language model | Multiple language models |
| Consensus | Agent agreement | Independent verification |
| Evidence Validation | Limited | Deterministic and source-linked verification |
| Dashboard | Experimental monitoring | Interactive inference workspace |

> **03 — Experimental Overview**

<div align="center">

| V3 Experimental Records | V4 Automated Tests | Evaluated Models | Runtime |
| :---: | :---: | :---: | :---: |
| **1,300** | **71** | **3** | **Java 25** |

</div>

| Configuration | Specification |
| :--- | :--- |
| Inference Engine | Ollama |
| Language Models | Llama 3.2 1B, Qwen2.5 0.5B, SmolLM2 360M |
| Execution Environments | Linux, Windows, Google Colab |
| Runtime Observability | Java Flight Recorder, JMX |
| Concurrency Model | Virtual Threads, Structured Concurrency |
| Evaluation Metrics | Accuracy, latency, deadline compliance, consensus and resource utilization |

The 1,300-record experiment belongs to Version 3 and is retained as a historical evaluation baseline. Version 4 introduces separate concurrency, verification and inference experiments.

> **04 — System Architecture**

```mermaid
flowchart TD
    A[User Question] --> B[Resource Guardrail]
    B --> C[Adaptive Controller]

    D[Latency Predictor] --> C
    E[Runtime Resources] --> C
    F[Token and Deadline Budget] --> C
    G[Learned Utility Model] --> C

    C --> H[Proposer Agent]
    C --> I[Independent Solver]

    H --> J[Critic Agent]
    H --> K[Consensus Evaluation]
    I --> K
    J --> K

    K --> L[Evidence Verification]
    M[Deterministic Checks] --> L
    N[Source-Linked Evidence] --> L

    L --> O{Execution Decision}
    O -->|Additional Inference| P[Synthesizer]
    O -->|Accept or Abstain| Q[Final Result]
    P --> Q

    Q --> R[Evaluation and JFR Telemetry]
    R --> S[Experiment Records]
```

The architecture combines concurrent inference, adaptive scheduling, runtime resource monitoring and independent evidence verification.

The execution path depends on the selected policy, available resources and remaining execution budget.

> **05 — Core Capabilities**

| Component | Function |
| :--- | :--- |
| Adaptive Controller | Determines whether additional inference should execute |
| Virtual Threads | Lightweight concurrent agent execution |
| Structured Concurrency | Coordinates related concurrent inference tasks |
| Independent Solver | Produces an answer without observing the initial proposal |
| Learned Execution Policy | Estimates the utility of additional inference |
| Latency Predictor | Estimates inference cost using historical observations |
| Resource Guardrail | Controls execution under memory pressure |
| Token Budgeting | Restricts inference according to available output budget |
| Deadline Management | Supports time-constrained execution |
| Evidence Verification | Evaluates supported claims against independent evidence |
| False Consensus Detection | Identifies agreement on incorrect answers during evaluation |
| Checkpoint Recovery | Preserves completed records and predictor state |
| JVM Telemetry | Captures runtime events through Java Flight Recorder |
| Interactive Dashboard | Displays execution traces and runtime decisions |
| REST APIs | Supports application and dashboard communication |

> **06 — Adaptive Execution Model**

The framework supports configurable execution policies ranging from single-agent inference to multi-agent verification.

The execution controller evaluates:

- Available system and container memory.
- Remaining execution time.
- Predicted inference latency.
- Available token budget.
- Estimated utility of additional inference.
- Agent disagreement and evidence availability.

Agent execution may be continued, restricted or terminated according to these conditions.

Agreement between multiple agents is not automatically considered evidence of correctness.

> **07 — Virtual Threads and Concurrency Evaluation**

Version 4 introduces Java Virtual Threads and Structured Concurrency to reduce platform-thread overhead associated with concurrent inference orchestration.

#### Live Inference Completion

| Environment | Virtual Threads | Platform Threads |
| :--- | ---: | ---: |
| Linux | 122 / 170 | 116 / 170 |
| Google Colab | 96 / 170 | 95 / 170 |
| **Combined** | **218 / 340** | **211 / 340** |

The observed completion differences are limited to the evaluated workload and inference configuration.

#### Controlled Waiting Experiment

| Concurrent Requests | Virtual Thread Configuration | Platform Thread Configuration |
| :--- | ---: | ---: |
| 10 | 18 | 58 |
| 25 | 18 | 118 |
| 50 | 18 | 218 |

The table reports observed JVM platform-thread counts in a controlled waiting workload.

Virtual Threads reduced platform-thread requirements in this experiment. This does not establish a corresponding improvement in language-model inference throughput.

> **08 — False Consensus and Evidence Verification**

Multi-agent agreement does not necessarily imply factual correctness.

Multiple agents may independently produce the same incorrect answer because of shared model limitations, training patterns or reasoning errors.

Version 4 introduces an evidence-verification layer that distinguishes agent agreement from independently supported conclusions.

```mermaid
flowchart LR
    A[Proposer] --> C[Consensus Evaluation]
    B[Independent Solver] --> C
    C --> D[Evidence Verification]
    D -->|Supported| E[Verified Result]
    D -->|Contradicted| F[Reject Candidate]
    D -->|Insufficient Evidence| G[Unverified or Abstain]
```

#### Verification Experiment

| Metric | Observed Result |
| :--- | ---: |
| Questions per experiment | 20 |
| Questions with known evidence | 18 |
| Live model calls across three runs | 180 |
| Incorrect majority answers blocked in primary configuration | 8 |
| Correct answers retained in primary configuration | 9 |
| Verified coverage in primary configuration | 9 / 18 |

The experiment demonstrates that independent evidence can prevent some incorrect consensus answers from being accepted.

Verification coverage remains limited by the availability and applicability of evidence. General-purpose factual verification is not established.

> **09 — Inference Reliability**

Version 4 evaluates compact prompts and structured responses to improve completion of multi-agent execution within constrained inference environments.

| Configuration | Completed Full Pipelines |
| :--- | ---: |
| Original configuration | 0 / 64 |
| Compact configuration | 32 / 64 |

The combined experiments include Linux and Google Colab executions.

The results indicate improved pipeline completion under the evaluated prompt configuration. They do not establish a general improvement in answer accuracy.

> **10 — Interactive Dashboard**

The inference workspace provides visibility into agent execution and runtime decisions.

| Dashboard Component | Function |
| :--- | :--- |
| Inference Workspace | Configures questions, models and execution policies |
| Execution Trace | Displays agent responses and execution outcomes |
| Resource Monitor | Displays available memory and JVM heap utilization |
| Agent Timeline | Shows completed, skipped and interrupted agent calls |
| Evidence Panel | Displays verification outcomes |
| JSON Export | Exports execution records for inspection |

The application supports synthetic demonstration and local language-model inference.

Demo mode uses fixture responses and is not a substitute for real model evaluation.

> **11 — Technology Stack**

| Layer | Technologies |
| :--- | :--- |
| Core Runtime | Java 25, JVM |
| Concurrency | Virtual Threads, StructuredTaskScope |
| AI Inference | Ollama |
| Language Models | Llama, Qwen, SmolLM |
| Runtime Observability | JMX, Java Flight Recorder |
| Build and Testing | Maven, JUnit |
| Dashboard | HTML, CSS, JavaScript |
| Data Analysis | Python |
| Communication | HTTP, REST APIs, JSON |
| Experiment Environment | Google Colab, Linux, Windows |
| Containerization | Docker |
| Version Control | Git, GitHub |

> **12 — Getting Started**

#### Prerequisites

- Java Development Kit 25
- Apache Maven
- Ollama for live inference
- Sufficient available memory for local model execution

#### Clone Repository

```bash
git clone https://github.com/Sriharsha216/jvm-debate-engine-v4.git
cd jvm-debate-engine-v4
```

#### Build and Validate

```bash
mvn clean test
```

Expected validation result:

```text
Tests run: 71, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

#### Launch Demo — Windows

```powershell
.\start-demo.cmd
```

#### Prepare Local Models

```bash
ollama pull qwen2.5:0.5b
ollama pull llama3.2:1b
ollama pull smollm2:360m
```

Ensure the Ollama service is running before launching live inference.

#### Launch Live Inference — Windows

```powershell
.\start-live.cmd
```

Open the application at:

http://127.0.0.1:8080

#### Resource Constraints

The resource guardrail may restrict execution when available memory is insufficient.

A `MEMORY_CRITICAL` result indicates that execution was rejected by the resource controller rather than successfully completed by a language model.

> **13 — Repository Organization**

| Directory | Purpose |
| :--- | :--- |
| `src/main/java/` | Core Java implementation |
| `src/test/java/` | Automated validation tests |
| `dashboard/` | Interactive inference workspace |
| `research-dashboard/` | Experimental visualization |
| `datasets/` | Evaluation datasets |
| `benchmarks/` | Benchmark configurations and utilities |
| `studies/` | Experimental studies |
| `scripts/` | Execution and analysis utilities |
| `config/` | Runtime configuration |
| `recovery/` | Experiment recovery information |
| `research-results/` | Experimental records and analysis |
| `results/` | Execution outputs |
| `colab/` | Google Colab reproducibility resources |
| `docs/` | Technical documentation |
| `examples/` | Example execution configurations |

> **14 — Experimental Verification**

- 71 automated tests passed.
- Java 25 compilation verified.
- Windows dashboard launch and automated tests validated.
- Linux execution validated.
- Google Colab replication performed.
- Multiple local language models evaluated.
- Virtual Thread execution inspected through JFR.
- Experiment checkpoint recovery validated.
- Critical-memory admission control tested.
- Evidence verification and false consensus detection evaluated.

Synthetic tests use controlled resource snapshots where necessary to ensure deterministic validation. Live execution retains actual runtime resource monitoring.

> **15 — Evaluation Limitations**

The reported results represent experimental observations rather than production performance guarantees.

- Version 3 and Version 4 experiments represent separate evaluation configurations.
- Evaluated language models are relatively small.
- Model inference capacity remains a potential concurrency bottleneck.
- Virtual Threads do not inherently accelerate model inference.
- Full pipeline completion remains sensitive to concurrent inference load.
- Evidence verification is limited to supported claims and deterministic checks.
- Agent agreement does not establish factual correctness.
- General accuracy superiority has not been established.
- High-load throughput superiority has not been established.
- Runtime measurements depend on hardware, memory availability and model configuration.

> **16 — Documentation and Reproducibility**

| Resource | Description |
| :--- | :--- |
| [Getting Started](START-HERE.md) | Initial setup and execution |
| [Experiments](docs/EXPERIMENTS.md) | Experimental procedures |
| [Validation](docs/VALIDATION.md) | Validation results and limitations |
| [Version 3](https://github.com/Sriharsha216/jvm-debate-engine-v3) | Previous implementation and evaluation baseline |
| [Research Results](research-results/) | Experimental records and analysis |
| [Google Colab](colab/) | Notebook-based execution resources |
| [Citation Metadata](CITATION.cff) | Project citation information |
| [License](LICENSE) | Licensing information |

> **17 — Project Status**

**Version 4.0 — Experimental Framework**

Version 4 extends the original adaptive orchestration framework into a concurrent, resource-aware and evidence-aware multi-agent inference system.

The framework is intended for experimental evaluation of AI orchestration, JVM concurrency, runtime resource management and inference reliability.

It is not a production-certified system.

---

<div align="center">

**JVM Debate Engine**

<sub>Artificial Intelligence · Java · Systems Engineering</sub>

</div>
