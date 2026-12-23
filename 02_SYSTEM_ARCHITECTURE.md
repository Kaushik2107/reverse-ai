# System architecture
The authoritative diagram is 03_ARCHITECTURE_DIAGRAM.png. The editable visual source is diagrams/architecture.svg; 04_ARCHITECTURE_DIAGRAM.mmd and diagrams/architecture.dot are equivalent graph specifications.

## Planes and dependencies
- Control: HTTP API + auth/scope policy; scan lifecycle, Temporal workflow, typed dependency DAG, budget ledger and scheduler. Temporal manages durability/retries; scheduling logic lives within its workflow, not a competing scheduler. PostgreSQL contains domain projections and task results, not a second independent queue.
- Intelligence: clone pinned commit without running it; parser and dependency extraction; graph repository, chunker, embedding provider, full-text index and reranker; behavior model; AI gateway; planners/agents use scoped retrieval. Deterministic discovery does not need LLM.
- Execution: registry returns adapter capability/version/prerequisites; sandbox broker validates policy and resource limits; workers execute structured typed invocations and artifact capture. The runner never receives the control plane's DB credentials.
- Evidence: PostgreSQL records immutable scan metadata, candidate/verified findings and coverage. Blob store for redacted logs, reports, test source, screenshots. Local filesystem adapter for basic profile, S3-compatible for production. Audit append-only events and transactional outbox for SSE.
- Web UI: consumes API and events, displays only persisted evidence; no direct database/LLM access.

## End-to-end flow
1. API authenticates tenant, validates authorization, canonical target and budgets; creates scan with idempotency key and start outbox event. Start workflow with scan ID; recover via outbox/reconciliation.
2. Ingestion activity obtains pinned immutable commit, checks size/paths, extracts files and hashes, inventory and language metadata. For live mode skip source clone and use scoped approved discovery. No hooks, execution, unsafe submodules or secret exposure.
3. Index incremental chunks and typed graph; record index generation/source snapshot, parser quality and missing references. Publish discovery summary and capabilities.
4. Planner produces structured DAG of bounded tasks and hypotheses, referencing evidence. Validate acyclic dependencies, known adapter IDs, scope and budget. Schedule only ready tasks and cap concurrency.
5. Investigation tasks retrieve narrow context, choose permitted typed test plans; policy validates before execution. Workers run deterministic adapters in proper execution profile; normalize results with platform/tool versions, timestamps and provenance.
6. Evidence sink writes idempotently. Verification independently reproduces suitable candidates from fresh reset state; if oracle uncertain, mark observed/inconclusive. Analysis connects source context and traces to possible root cause, generates regression artifact where appropriate.
7. Update coverage ledger and remaining budget; if high-value gaps remain, plan another bounded wave, otherwise finalize. Reconciliation handles retry, crash, cancellation and cleanup. Persist skipped reasons and exports.
8. Notify UI via SSE and expose finding evidence. Store only retention-approved artifacts; destroy temp workspaces and revoke leases.

## Deployment
Maven root modules: domain (contracts and policy), control-api (HTTP and auth), intelligence (parser/index/RAG/graph), workflow (Temporal workflow registration), worker (adapters and agent activities), fixture-app (separate test scope). frontend/ Next.js. infra/ compose profiles, migrations/ Flyway, benchmarks/ fixture runner and ground truth, docs/. Ports configurable. Initially one backend and one worker process plus Temporal and PostgreSQL; split components only after profiling.

## Large-repository design
Content-address chunks by normalized content + parser version; namespace references by tenant, repository, snapshot and file. Detect changed/deleted/renamed paths using manifests and Git diffs; compute reverse-dependency impact closure. Use batched parsing, streaming IO, file/token/size ceilings, incremental embedding cache per tenant and model version, resumable checkpoints and partitioned query filters. Never repeatedly send full codebase to LLM. Work allocation keyed by module/endpoint and hypothesis fingerprints. Use retrieval budgets, bounded task fan-out, CPU/memory limits, backpressure, per-tenant fair scheduling, retry backoff and circuit breakers. 
No quadratic full graph hydration; paginated neighborhood queries with depth/node budgets. Record graph completeness and unresolved symbols. Compare indexing throughput and RSS across 1k/10k/50k-file synthetic repositories; increase scale after measurements. Avoid marketing performance claims until benchmarked.

## Failure cases
Authentication invalid, source unreachable, clone quota reached, parser partial, embedding unavailable, build blocked, tool unavailable, sandbox refused, model malformed output, timeout or worker death: persist typed error and partial evidence; retry only transient steps; never silently convert skipped to passed. All tasks have attempts/leases; use idempotency key scan + task + plan hash. Output artifact writes content addressed. Control tasks never repeat state-changing live actions on retry. 
