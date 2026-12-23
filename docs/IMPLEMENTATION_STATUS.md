# Implementation status

No application milestone is complete. Blueprint imported from the supplied ZIP into an empty GitHub checkout without overwriting repository files.

## Milestone ledger

| Milestone | Status | Tasks and acceptance evidence |
|---|---|---|
| M0 | IN_PROGRESS | Java 23 authorized; Maven installed and wrapper verified; backend and frontend build, migration, auth/tenancy and HTTP readiness pass. Complete API contract validation, bootstrap identity and clean-checkout/CI verification remain. |
| M1 | IN_PROGRESS | Isolated ingestion library tests pass; not wired to a scan API. Full M1 gate NOT PASSED; no static findings, Temporal workflow, SSE or scan UI yet. Integration deferred until remaining M0 gates pass. |
| M2–M7 | NOT_STARTED | Follow numbered roadmap after preceding gates. |

## Implementation sequence

1. M0: use owner-authorized Java 23 and project-local Maven distribution/wrapper; verify published checksums and compatible stable versions from official release sources. Record versions in ADR. Create domain and control-api Maven modules, Spring Security identity/tenant context, PostgreSQL Flyway tenant/project/scope schema with composite foreign keys, health/readiness endpoints, and integration tests. Add strict TypeScript Next.js client, lockfile, local Compose, CI and setup documentation. Gates: Maven verify, frontend typecheck/build, fresh DB migration, two-tenant authorization checks and real readiness.
2. M1 ingestion: authorize only synthetic fixture targets initially; read exact Git commit objects without checkout hooks or running project code. Bound file count/size/path handling; hash manifest; JavaParser symbols/chunks and explicit parse failures. Test malicious paths, symlinks, unsupported files, exact provenance and no execution.
3. M1 execution: Temporal activities for ingestion/index/planning/static adapter/evidence/report; bounded typed capabilities, cancellation, idempotency and restart recovery. Real source analyzer in restricted worker; seeded variants and clean controls; independently validate static rule/location. Persist observations, evidence, tasks and transactional outbox; filesystem artifacts scoped by tenant. Never describe static evidence as runtime verification.
4. M1 API/UI: versioned OpenAPI, authenticated projects/scope/scans/findings/export, cursor SSE, actual state and capability gaps. Real browser fixture scan, cancellation, permission denial and export consistency gates.
5. M2: scoped pgvector/FTS retrieval and graph, incremental content indexing, local BGE-M3, Spring AI Gemini/Groq quota router, structured DAG agents. Consent, provider outage, paid-model denial, retrieval relevance and leakage tests; request credentials only for real provider test.
6. M3: isolated trusted fixture runtime, reset, declared API oracles, twice-reproduced defect and replayed regression.
7. M4: controlled browser/accessibility/dependency adapters and scope-enforced passive live mode.
8. M5: bounded concurrency/resilience experiments, actual coverage/mutation and measured performance.
9. M6: language adapters, change-impact indexing and measured 1k/10k/50k fixtures.
10. M7: independently reviewed hardened execution, quotas, retention, storage, recovery and measured enterprise scale.

## Initial environment evidence (superseded where noted below)

- `git clone https://github.com/Kaushik2107/reverse-ai.git .`: initial sandbox exit 1 (.git permission); approved retry exit 0, repository empty.
- `Expand-Archive ... -DestinationPath D:/reverse-ai`: exit 0; blueprint preserved at root.
- `where.exe mvn`: exit 1; Maven not on PATH.
- Direct `C:/Program Files/Java/jdk-23/bin/java.exe -version`: exit 0, Java 23.0.2. Installed Java directories: jdk-23 and jre-1.8, no Java 21 there.
- `node --version`: exit 0, v24.3.0.
- `docker version --format '{{.Server.Version}}'`: failed to connect to Docker Desktop Linux engine; named pipe absent. No runtime dependency readiness verified.
- No build, migration, unit/integration/E2E/security gate or benchmark has run. No application behavior is claimed.

## Initial blockers (resolved by current turn)

Provision/verify project-local JDK 21 and Maven, obtain compatible dependency locks from official sources, and start the Docker Desktop Linux engine (or provide reachable PostgreSQL/Temporal). Missing model keys do not block M0/M1. No paid-model fallback is authorized. No remote source scanning, target builds or deployment performed.


## Current verified slices

- Java 23.0.2; Maven 3.10.3 installed in ignored .tools and SHA-512 checked against Apache. Official only-script Maven wrapper 3.3.4 generated; Maven distribution SHA-256 pinned; `mvnw.cmd --version` exit 0. No global PATH change.
- Docker engine 29.4.3 reachable with approved sandbox access. PostgreSQL 17.7 image pinned by digest. Local container reverse-ai-dev-db is running on loopback port 5432 with 384 MiB / 1 CPU cap. Private ignored .env password generated; no AI keys requested or stored.
- Maven modules domain/control-api/intelligence; Spring Boot 3.5.16; PostgreSQL Flyway V1; BCrypt identities, CSRF and ADMIN/READER policy; tenant-scoped list/detail/create; readiness and liveness; Next.js/TypeScript foundation page obtains actual backend readiness. No sample scan data.
- `./scripts/maven.ps1 --batch-mode clean verify` with workspace Maven cache and DB_URL=jdbc:postgresql://localhost:5432/reverse_ai_test: exit 0 before final additional source-negative test; database integration test suite: 4 tests, 0 failures/errors/skips. Test guard refuses any database other than reverse_ai_test. Final expanded suite result recorded below.
- Real packaged backend HTTP GET /api/v1/health/live and /api/v1/health/ready each returned {"status":"UP"}. Smoke-test backend was then stopped to release the Windows JAR file lock.
- `npm install --ignore-scripts`, `npm run typecheck`, `npm run build`: exit 0; production Next.js build succeeds. npm audit reported zero vulnerabilities. Final clean npm ci verification recorded below.
- `docker compose --profile dev-lite config --quiet`: exit 0. Compose currently supplies PostgreSQL only; no Temporal readiness claimed. Standalone test container occupies port 5432; stop it before switching to Compose. Volumes retained.
- M1 library reads exact Git commit objects with JGit 7.8.1 and JavaParser 3.29.0; validates quotas, pins manifests/hashes, extracts type/callable path/line provenance, labels unsupported/failed source. No checkout, source execution, network cloning, production endpoint or model calls. Initial ingestion suite passed 1 test; added malformed UTF-8/parser and byte quota coverage in final suite.

## Remaining gates and limitations

M0 remains IN_PROGRESS: implement operator identity bootstrap and CSRF acquisition flow, verify full initial OpenAPI response schema contract and idempotent project creation, improve safe error envelope/pagination, and run clean-checkout/CI verification. CI configuration is committed as code only; no GitHub Actions run is claimed. Frontend is a truthful readiness page; no browser E2E or accessibility gate has run.

M1 remains IN_PROGRESS and is NOT a complete scan: integrate grant-authorized ingestion, persistent chunks and provenance, real static analyzer plus clean/seeded benchmark, Temporal bounded activities, outbox/SSE, cancellation/restart/idempotency/cleanup, finding verification/export and real scan UI. No deterministic static defect has been detected yet. Local-source library caller must enforce authorized directory selection; it is not publicly exposed. Parser explicitly supports Java 21 syntax on Java 23 runtime. Large-repository benchmarks have not run.

M2+ not started; Gemini primary, Groq secondary, local BGE-M3 and Spring AI direction preserved. No paid fallback. No request for model keys is needed now.

Evidence: ignored .tools/build.log, control-api/target/surefire-reports/, intelligence/target/surefire-reports/, frontend build output. See docs/DEVELOPMENT.md for setup and disposable-database precautions. No release or complete-platform claim.

## Final verification result for this slice

- Maven `verify`: exit 0; 6 tests total (4 real PostgreSQL API/security/migration tests and 2 pinned-source AST/failure tests), zero failures/errors/skips. Java 23.0.2, Windows 11, PostgreSQL 17.7.
- Frontend clean `npm ci --ignore-scripts`, `npm run typecheck`, `npm run build`: all exit 0; audit zero vulnerabilities.
- Earlier failures were corrected: PowerShell Maven property quoting, missing PostgreSQL process, explicit Node TypeScript types, Windows running-JAR lock, and JGit 8 Java 25 requirement. No failed gate counted as passed.
