# Acceptance criteria / definition of done
Record test command, exit status, artifact path, run ID, environment and commit. Failure or skipped checks cannot count as passed. The numbers below are proposed release gates; report actual measurements and revise thresholds with documented justification, never misrepresent them.
| Gate | Required evidence |
|---|---|
| Build M0 | clean checkout Maven verify, frontend typecheck/build, fresh migration and dev profile readiness |
| Auth/tenancy | two synthetic tenants; cross-tenant API/DB/RAG/artifact access denied; role/scope expiry honored |
| Discovery M1 | pinned exact commit and manifest hashes, AST symbol/path/line match, unsupported files explicitly recorded, no hooks run |
| Static M1 | real analyzer output normalized into finding; seeded defect traceable, clean control does not report that seeded defect |
| Durability | repeat idempotent start and task activity without duplicate artifact/finding; worker restart resumes; cancellation stops tasks and cleans workspace |
| RAG M2 | relevant expected code span in top 5 on defined validation queries (target ≥80% on initial labeled set), exact source references, zero cross-tenant results, deleted file not retrieved in new snapshot |
| AI M2 | actual configured provider request on sanitized fixture, schema validated; provider-offline yields degraded status; injected instructions cannot authorize disallowed tool |
| Runtime M3 | synthetic documented bug fails deterministic assertion, reproduced on clean fixture twice, stored evidence and replayable regression; clean control passes |
| Execution security | default untrusted build blocked; no arbitrary commands or raw LLM shell; resource/deadline and cancellation enforced; credentials never exposed |
| Live M4 | unverified/expired scopes rejected; egress outside approval denied, including redirect/DNS changes; passive authorized fixture observations logged |
| UI M4 | real browser defect and axe output linked to state; frontend is backed by actual API and E2E tests, accessible keyboard flow |
| Advanced M5 | controlled concurrency invariant tested; performance/chaos run only in approved fixture; actual JaCoCo data when instrumented; tool failure distinct from defect |
| Scale M6 | 1k/10k/50k file synthetic manifest runs with wall time, RSS, throughput and DB size; compare incremental against full reindex and show invalidation correctness |
| Hardened M7 | documented execution isolation tested by security review; no fallback to host; tenant fair quotas, retention deletion, artifact privilege checks, restart/recovery |
| Report | contains actual finding provenance, status, metrics and skipped/inconclusive gaps; exported content matches API |
## Regression suite
Unit tests for validators, graph, canonical target, scheduler/topological sort and budget; integration PostgreSQL/Temporal with Testcontainers where supported; contract tests; E2E frontend; fixture benchmark; security negative tests. Run local fast suite frequently, heavier controlled suite on demand/CI. Test double data only with explicit test profile. 
## Release claims
Only claim verified categories and language versions supported by measured runs. No "detects all bugs", enterprise performance or certification claim without data. If acceptance cannot run due to missing credentials/hardware, record exact blockers and instructions.
