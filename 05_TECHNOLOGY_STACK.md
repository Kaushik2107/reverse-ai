# Technology stack and rationale
Do not pin guessed dependency versions. At M0 inspect compatible stable releases and record exact versions/digests in lockfiles, Maven properties and docs/ADR. This sheet chooses technologies, not current version claims.

| Layer | Decision | Why and gate |
|---|---|---|
| Language / backend | Java 21, Spring Boot, Maven wrapper | Existing expertise, modular services, typed APIs; M0 |
| Auth / persistence | Spring Security, Spring Data JPA, Flyway | Scope and tenant controls, migrations, audited records; M0 |
| Orchestration | Temporal Java SDK + bounded dynamic DAG | Durable retries, cancellation, checkpoints; M1, no second task queue |
| LLM | Spring AI provider adapters | Structured tool requests, embeddings, routing; M2 |
| Provider | Configure Groq or OpenAI-compatible endpoint for initial LLM; optional Ollama local | Cost/privacy choice; don't promise a model is free or available; M2 |
| Vector + text | PostgreSQL + pgvector + FTS | Consolidate storage; scoped hybrid retrieval; M2 |
| Graph | PostgreSQL typed adjacency initially; Neo4j optional | Avoid extra heavy process; portable graph adapter and later benchmark; M2/M7 |
| Parsing | JavaParser, then Tree-sitter adapters | AST/symbol chunks, multi-language extension; M1/M6 |
| Embeddings | Configurable local BGE-M3 or compatible tested embedding endpoint | Stable dimension, scoped caches, model version key; M2 |
| Artifacts | Filesystem in local, MinIO/S3-compatible production | Store redacted evidence; M1/M7 |
| Redis | Optional cache, ephemeral leases only | No duplicate Temporal task state; later optimization |
| Kafka | Optional event integration | Only when event volume supports need; no duplicate scheduling |
| Testing | JUnit, REST Assured, SpotBugs/Semgrep, JaCoCo, jqwik, PIT | Real Java tests and quality signals; milestones by feature |
| Web | Playwright, axe-core, Schemathesis | Browser, accessible paths, schema tests; M3/M4 |
| Dependency | Trivy | Tool adapter under policy; M4 |
| Performance/resilience | k6, Toxiproxy, Testcontainers | Controlled sandbox experiments only; M5 |
| Security | Static rule adapters, optional OWASP ZAP passive profile | Authorized scope, no active attack automation by default; M4 |
| Frontend | Next.js, TypeScript, Tailwind, shadcn/ui | Responsive UI, accessible components; M1 |
| Graph / visuals | React Flow, Recharts, Monaco read-only | Explore real source/coverage, not fake UI; M2+ |
| Streaming | SSE with cursor/replay | Unidirectional progress; M1 |
| Observability | OpenTelemetry, optional Prometheus/Grafana | Correlate scan and tool traces; M5/M7 |
| Runtime | Docker Compose local trusted fixtures; hardened execution via gVisor or Firecracker | Untrusted execution requires separate hardened profile; M3/M7 |
| Deployment | GitHub Actions, optional Kubernetes | Repeatable CI; enterprise workers scale independently; M7 |
| MCP | Optional typed tool bridge | Enforce same policy as native adapters; M7 |

## LLM/model routing
Parser and test executor are deterministic, not LLM tasks. Use small/fast model for classification and strong configured reasoning model for complex hypothesis. Each model has context, max output, concurrency, cost estimate and provider policy. Retry transient errors boundedly; fall back only to a configured provider with same consent and data policy. Never claim access to model names before configuration. Track estimated and actual tokens/cost; decline new tasks when budget exhausted. Private source default stays local; sanitize artifacts and obtain explicit consent before remote inference.
