# Implementation status

Resumed at the owner's request after Docker was reinstalled on D:. Java 23 is authorized by ADR 0002. The platform is incomplete; no final release claim is made.

| Milestone | Status | Evidence and remaining gate |
|---|---|---|
| M0 foundation | VERIFIED | Maven/Next builds, migrations, auth/CSRF/tenancy, loopback PostgreSQL/Temporal. GitHub CI execution remains unverified. |
| M1 static slice | IN_PROGRESS | Real pinned Git AST analysis, seeded/clean controls, scope/cancellation/replay/restart recovery, persisted provenance and real browser export passed. Latest report/API reconciliation regression in progress. |
| M2 intelligence | IN_PROGRESS | Real consented Gemini planning and Temporal DAG execution passed. FTS/graph, native pgvector, bounded retrieval, quotas and policy tests pass. BGE-M3 runtime download and measured hybrid retrieval gate pending. |
| M3 runtime | NOT_STARTED | Isolated synthetic fixture, deterministic REST assertions, two reproductions and clean control required after M2. |
| M4 web/live | NOT_STARTED | Browser/axe/schema/dependency and enforceable passive scope gates remain. |
| M5 concurrency/resilience | NOT_STARTED | Measured concurrency, load, fault recovery, JaCoCo/PIT and traces remain. |
| M6 languages/scale | NOT_STARTED | Additional languages, incremental indexing and 1k/10k/50k benchmarks remain. |
| M7 enterprise | NOT_STARTED | Hardened isolation, independent review, retention, fair quotas and recovery remain. |

## Current resumed-session evidence

- Docker Desktop 4.103.0 / engine 29.10.2 is running. Active disk verified at D:\Docker\WSL\disk\docker_data.vhdx; C: has approximately 91 GiB free. Owner reports uninstall/reinstall; previous Docker service data is absent from this fresh engine. No old volumes were deleted by this resumed work.
- Recreated project-local pinned PostgreSQL/pgvector and Temporal containers; both running, PostgreSQL healthy. Disposable reverse_ai_test and reverse_ai_e2e databases created. Main port is 5432; the earlier separate port-5433 vector database is historical.
- Full Maven verify exited 0 at 2026-12-24 23:02 local time, all reactor modules successful. Reports: domain/target/surefire-reports, ai-gateway/target/surefire-reports, intelligence/target/surefire-reports, control-api/target/surefire-reports. Log: .tools/build.log (overwritten by subsequent regression). A subsequent run adds finding-detail/pagination tenant assertions and is tracked below when complete.
- Actual browser acceptance passed against the fresh infrastructure earlier this resumed session (1 test). Latest UI changes require rerun. Frontend typecheck and production build exited 0 after partial-scan and API pagination updates.
- Real Gemini synthetic diagnostic passed. A real explicitly consented fixture plan schema-validated and completed two actual Temporal tasks; safe metadata .tools/ai-plan-acceptance.json records scan 83edd8a6-93d3-4bd7-ae7a-0865cd92e3c6 and plan e247e8d0-809d-4d61-bbc4-48f1d46abe7f. Initial provider HTTP 503 was not counted as success. Groq remains unconfigured and unverified.
- Added bounded declaration-graph traversal (depth 2, branch 8, max 20 output nodes), immutable PARTIAL scan status for parse gaps, structured evidence, safe error codes, cursor file/finding APIs, cancellation/invalid-plan skip behavior. No host target execution.
- Ollama digest-pinned runtime download is still in progress. BGE-M3 model download/inference and actual hybrid Recall@5/MRR have NOT yet passed. Missing embeddings produce unavailable/degraded results, never fake vectors.

## Reproduction and limits

Use docs/DEVELOPMENT.md. Source-only support is Java literal zero-divisor/negative-array rules with STATIC observations; runtime reachability is unknown. Graph covers declarations only. The current agent DAG is a bounded single typed plan with two read-only capabilities; no unrestricted adaptive agent or arbitrary command execution exists. External context requires explicit project consent, configured confirmed-free provider and reserved quotas. Credentials stay in ignored .env and never enter target/model containers.

Next required gate: finish local model installation with scripts/setup-embeddings.ps1, run scripts/test-retrieval.ps1 against synthetic ground truth, validate vector isolation and snapshot changes, reconcile M1/M2 evidence, then proceed in roadmap order. No M3-M7 gate has been passed. Meaningful source commit/push remains pending final checkpoint verification; staged and unstaged work is preserved.

## Latest checkpoint verification

- scripts/maven.ps1 verify: exit 0, 36 invocations, zero failures/errors/skips (2026-12-24 23:03 local). Includes real PostgreSQL tests and Temporal test-service activity/workflow execution; inherited foundation checks repeat in subclasses.
- Frontend npm run typecheck and npm run build: exit 0.
- Actual npx playwright test: exit 0, 1 passed in 9.3s, rebuilt frontend/backend with real container PostgreSQL/Temporal. Log .tools/browser-acceptance.log.
- git diff --check: exit 0 (line-ending warnings only). Hybrid model gate still pending; later milestones remain NOT_STARTED.

## Agent deadline checkpoint

Full Maven verify exited 0 at 2026-12-24 23:11 local: 37 invocations, zero failures/errors/skips. Real previous synthetic Gemini-plan history replays with the new versioned workflow; new history asserts each task's start-to-close and schedule-to-close deadlines. Overall execution is bounded to 180 seconds. Success persistence rechecks cancellation, terminal state, local deadline and scope expiry under a plan-row lock. LocalRetrievalAcceptanceIT compiles but has not executed: it deliberately requires real BGE-M3 and is invoked explicitly after setup.

Verified checkpoint 32c0b1c was pushed to origin/main. Later deadline and real-model acceptance additions remain local until their next verified checkpoint. One packaging attempt failed because the running backend held the JAR on Windows; stopping that backend resolved it and the full rerun passed. No failed packaging run was counted as successful.

## Remote CI finding

GitHub Actions run 51635672200 for checkpoint 32c0b1c: frontend SUCCESS; backend FAILED before checkout/tests during container creation. Actual authenticated job log: Docker parsed -U as its own flag because the service health command used single quotes. Changed workflow options to a double-quoted health command with explicit timeout. A new remote run is required; the failed run is not a backend test pass.
