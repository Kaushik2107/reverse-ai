# Milestone roadmap (gated, not calendar promise)
Build in this order; one milestone can be multiple commits. Run gates in 14_ACCEPTANCE_CRITERIA.md. Time depends on dependency access, safety profile, hardware and model budget.
| Milestone | Deliverable | Gate |
|---|---|---|
| M0 foundation | Maven reactor, Spring Boot API, Next.js, Postgres/Flyway, auth, basic domain, Compose dev profile, CI, docs | clean build, migrations, auth, readiness, env example, no secrets |
| M1 genuine static vertical slice | authorized fixture/repo pinned commit, deterministic discovery Java AST, Temporal workflow, capability/typed static adapter, findings evidence, SSE/UI, cleanup | real seeded static defect found with provenance, clean fixture negative, no fake data, cancellation/recovery |
| M2 intelligence | pgvector+FTS, graph adjacency, consent-aware model routing, structured supervisor/investigation/verification tasks and adaptive budgets | retrieval quality and provenance tests, provider-disabled truthful static path, real provider evaluation separately, policy enforced |
| M3 controlled runtime | trusted synthetic Spring Boot fixture with isolated build/runtime, REST Assured, declared oracle/API/state tests, verification and regression replay | actual runtime defect reproduced twice; fixture reset and policy denial; no host execution |
| M4 web and extended QA | owned test web app Playwright & axe, schema adapter, dependency/static security tools, scope broker passive live mode | verified UI issue, measured accessibility evidence; unauthorized live denied, all requests scoped |
| M5 concurrency and resilience | controlled fixture concurrent invariant, load/latency thresholds, failure recovery with Toxiproxy, JaCoCo/PIT, traces | actual measured invariant/latency/coverage and reproducible evidence; no production load |
| M6 language/scale | JS/TS and Python adapters, incremental re-index and impact analysis, large manifests/stress, bounded graph | language fixture gates, deletion/rename/update and resume, benchmark precision/recall + RSS |
| M7 enterprise | hardened sandbox, external storage, security review, per-tenant quotas, outbox, optional Neo4j/Redis/Kafka, worker autoscale, CI/report integration | isolation tests and independent review, load and recovery tests, retention deletion, measured comparison |
 
## Recommended repo tree
apps/backend (or Maven control-api module), frontend/; core/domain, workflow, intelligence, worker modules; adapters/java, api, browser, static, performance; infrastructure/compose and deployment; migrations; benchmarks/fixtures (separate apps), benchmarks/ground-truth (not mounted into scanner), benchmarks/eval; docs/ADR and IMPLEMENTATION_STATUS.md; scripts/; .env.example; AGENTS.md; README. Choose valid concrete Maven module paths and document. Avoid empty speculative microservices.
## Priorities
Full vision is ambitious. First deliver real end-to-end static scan then genuine RAG, then controlled runtime and adaptive testing, then broaden. Implement only adapter capabilities whose prerequisites are satisfied. Keep separate capability support manifest. No unsupported language falsely labeled implemented. Each milestone needs actual test results, not generated status text.
