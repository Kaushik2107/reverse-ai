# Deployment and developer setup
This is a required implementation guide, not commands claimed to work today. Codex must generate and verify the actual build scripts and Compose files at each milestone.
## Prerequisites
Git; Java 21; compatible Maven wrapper; supported Node LTS/npm; Docker/Compose for trusted dev infrastructure; sufficient SSD space. On Windows use WSL2/Docker when appropriate and place project/data on larger drive; keep worker concurrency low to avoid laptop resource pressure. Use .env locally and secret manager in hosted production.
## Profiles
- dev-lite: backend, frontend, Postgres with pgvector capability, Temporal dev server/worker and filesystem artifact adapter. Optional model configured; no Redis/Kafka/Neo4j/Grafana by default. Prefer local controlled fixtures. Static scan when LLM disabled. 
- dev-runtime: dev-lite + trusted fixture sandbox and selected adapter images launched on demand. Cannot run arbitrary untrusted repos. Explicit opt-in and resource ceilings.
- enterprise: hardened execution broker/workers on separate network/hosts, durable Temporal and managed DB, object storage, identity, TLS, network rules, observability, secrets and backups. Optional Neo4j/Redis/Kafka only after justified benchmark. 
## Expected documented commands (implement and verify)
- copy 17_ENVIRONMENT_TEMPLATE.env to .env.example in generated project; create private .env.
- `docker compose --profile dev-lite up -d` starts validated dependencies (actual service list must match compose).
- `./mvnw verify` compiles/tests backend modules; Windows wrapper equivalent.
- `npm ci && npm run build` in frontend; document dev start and backend/worker startup.
- scripts/start-dev and scripts/scan-fixture may automate startup and real M1 smoke run. Provide clean reset and stop scripts; never delete user volumes without approval.
- `docker compose down` stops services; explain optional volume cleanup separately.
Verify health endpoints, migrations, model readiness and fixture scan before declaring usable. List actual ports, memory controls, known unsupported tools and startup requirements. If Docker unavailable, provide instructions and BLOCKED runtime mode, not fake scan. 
## Production checklist
Tenant auth and RBAC, TLS, network allowlist/deny egress, hardened isolation acceptance/security review, revocable scoped secrets, consent for provider, backup/restore, quotas, audit and traces, artifact retention/deletion, version-pinned images, worker graceful drain, rolling upgrade including Temporal workflow compatibility, CI and dependency scanning. Configure SLOs from measurements and review failure modes. 
