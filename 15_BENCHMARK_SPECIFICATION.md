# Benchmark plan
Build synthetic applications with separate clean and defect variants. Ground truth is hidden from runtime scanner and LLM; evaluator can read it only after scan. Keep fixtures small and reproducible; assign stable IDs and checkout hashes. Do not put obvious comments, branch labels or test annotations that leak seeded answers in scanner-visible sources. 
| Fixture | Example independently seeded categories |
|---|---|
| Spring Boot REST API | validation, exception handling, response mismatch, logic, database invariants |
| Movie booking microservices | seat invariant, retry consistency, cancellation workflow, controlled failure recovery |
| React/Next.js web | broken navigation, form validation, accessibility, state inconsistency |
| Python service | incorrect boundary behavior, implementation faults, API contract |
| Distributed fixture | timeout handling, dependency outage recovery, bounded concurrency/performance |
Target initial M1 3–5 static defect variants plus clean controls. Expand toward 70 labeled bugs across categories, only once adapters exist. Never claim all 70 until actually built and benchmarked.
## Protocol
1. Prepare clean baseline and paired single/combined seeded defect variants with independent developer-readable expected outcome and oracle, plus distractors. Ensure valid builds; ground truth separate.
2. Freeze model versions, prompts, tool versions, scan configuration, budget, random seeds, snapshot fingerprints. Execute on authorized synthetic environment with same resource limits.
3. Compare scanner confirmed findings to ground truth using evaluator normalized category/symbol/workflow and human adjudication where necessary; count unique matches only. Report unseeded findings separately and independently verify.
4. Compare deterministic baseline with AI-assisted same budget; ablate no graph / no RAG / hybrid / adaptive scheduling; hold out fixtures to avoid tuning to answers.
5. Repeat stochastic runs ≥3 when feasible; report distribution, cost and time, not only best run.
## Metrics
Precision = matched verified true defects / all adjudicated verified predictions; recall = matched seeded defects / all applicable seeded defects; report applicable and all-seed recall separately; F1; candidate-to-verified ratio; false positives per clean run; reproducibility; coverage per explicit denominator; latency p50/p95; ingestion throughput; peak RSS/CPU, DB/artifact bytes, LLM tokens and actual/estimated cost; blocked/not tested counts.
Define zero denominators as N/A. Keep clean negative controls, no fixture-specific detection logic. 
## Scalability harness
Generate benign many-module code with meaningful symbol links and manifests at 1k, 10k and 50k files; test full vs 1% change and rename/delete, stale data and dependency closure. Use hardware limits, record OS/CPU/RAM and parallelism. No performance thresholds asserted until baseline. Run cancellation, retry and partial provider outage. Store benchmark JSON/CSV and summary with commands to reproduce.
