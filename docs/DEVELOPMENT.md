# Development setup

Java 23.0.2 is owner-authorized (ADR 0002). Maven 3.10.3 is available through the checksum-pinned wrapper or project-local ignored `.tools` installation. No global PATH change is required.

## Start infrastructure

Create a private `.env` from `.env.example`, set a strong DB_PASSWORD, and never commit it. Run `./scripts/start-infra.ps1`. The script initializes permissions only on the dedicated Temporal volume and starts the digest-pinned PostgreSQL/pgvector and Temporal Compose services. Database port 5432, Temporal gRPC 7233 and Temporal dev UI 8233 bind loopback. Resource ceilings: PostgreSQL 512 MiB/1 CPU and Temporal 512 MiB/1 CPU. This is a local development server, not enterprise Temporal deployment.

The owner's Docker reinstall created a fresh engine. Historical containers and scan IDs are not assumed to exist. Do not start another database on the same ports or restore older volumes over active data.

Create disposable test databases once: `docker compose exec -T postgres createdb -U reverse_ai reverse_ai_test` and `docker compose exec -T postgres createdb -U reverse_ai reverse_ai_e2e`.

## Backend and operator

Export DB_PASSWORD from private .env and set JAVA_HOME to the installed JDK. Spring does not automatically load .env. Build using `./mvnw.cmd verify` (or scripts/maven.ps1 on this machine). Tests require DB_URL=jdbc:postgresql://localhost:5432/reverse_ai_test; they refuse another database and reset only synthetic tables there. Never aim tests at retained customer data.

Run the built JAR with `-Dapp.temporal.enabled=true -Dapp.fixture-root=<absolute approved fixture root>`. The approved root is an operator trust boundary; do not point it at arbitrary user source directories. Fixtures are child folders with their own .git object directory. Target code is never checked out, built or executed by the scanner.

For initial operator creation only, put APP_BOOTSTRAP_USERNAME and a random APP_BOOTSTRAP_PASSWORD (16–72 UTF-8 bytes) in private .env, export them, and pass `-Dapp.bootstrap.enabled=true`. Bootstrap is transactional and only creates an identity when no users exist; it never overwrites existing identities. Disable bootstrap after provisioning. Passwords are BCrypt hashed. HTTP Basic is for loopback development; TLS/enterprise identity remain pending.

Health endpoints: /api/v1/health/live and /api/v1/health/ready. Authenticate GET /api/v1/session to obtain the CSRF header/token and session cookie. Preserve the cookie for mutations and send Idempotency-Key on project/scan creation or cancellation. ADMIN creates projects/grants/scans; READER can view only its own tenant.

## Real static scan UI

In frontend run `npm ci --ignore-scripts`, `npm run typecheck`, `npm run build`, `npm run start`. The server-only API_BASE_URL defaults to http://127.0.0.1:8080. Sign in, create a project, select its approved fixture name and exact 40-character commit SHA, then start the scan. Credentials remain only in the browser tab's memory and are cleared on sign-out. No mock findings exist.

The current adapter is java.static.literal.v1: integral literal zero divisor and negative literal array dimension. Findings include exact commit/path/line/content digest and STATIC verification. Reachability/business impact/runtime verification are unknown. Unsupported source and parse failures are recorded. Exports disclose their first-100-file/finding cap. SSE is finite cursor replay with reconnect; the current UI uses polling. There is no direct arbitrary Git URL or live endpoint fetching.

## Acceptance

Backend: `./scripts/maven.ps1 verify` with disposable DB settings. Tests use a real PostgreSQL database and actual Temporal test-service workflow/activity implementation, with synthetic Git objects. They cover seeded/clean controls, CSRF, idempotency/conflict, tenant/scope denial, cancellation and Temporal replay. Actual worker downtime/pending-start recovery was additionally exercised against the container service.

Browser: `npx playwright install chromium`, then `npx playwright test` in frontend, with private APP_BOOTSTRAP_USERNAME/PASSWORD and FIXTURE_COMMIT exported. The test expects an approved booking fixture with Arithmetic.java containing an integral literal zero divisor. Ground truth exists only in the evaluator. Artifacts and browser reports are ignored. The browser flow uses the real backend, database and Temporal service.

V1–V20 migrations are append-only. Back up retained databases before upgrades; recover by forward correction migrations or tested backup restore. Never enable Flyway clean or delete volumes casually. `docker compose down` stops infrastructure and retains named volumes.

M0–M6 have verified scoped implementations; the later sections describe their optional setup. M7 local lifecycle controls and external release gates are tracked in IMPLEMENTATION_STATUS.md. General customer-code execution and enterprise deployment remain blocked by the prerequisites described there.

## Local embeddings and retrieval gate

Run `./scripts/setup-embeddings.ps1` to download the digest-pinned Ollama runtime and BGE-M3 weights into the project-owned Docker volume. A temporary download container receives no source or credentials. The serving container runs without root, with a read-only filesystem, two CPUs/3 GiB ceiling and an internal-only network; its API binds host loopback 11434. This is a trusted local embedding service, not hardened arbitrary-code execution.

Vector schema is enabled by the default Flyway locations; static/lexical analysis works without an installed model. Missing embedding prerequisites fail explicitly. After model setup, run `./scripts/test-retrieval.ps1` against a running backend, prepared synthetic retrieval fixture and private operator environment. It records Recall@5, MRR, per-query ranks, p50/p95 latency and exact model digest in ignored .tools/retrieval-evaluation.json; target initial Recall@5 is 0.80. This is a small synthetic validation set, not an enterprise benchmark.

For real-vector isolation, idempotency, content reuse and deletion checks, with the disposable test database configured run `./scripts/maven.ps1 test '-Dtest=LocalRetrievalAcceptanceIT#realVectorsRemainTenantAndSnapshotScoped' '-Dsurefire.failIfNoSpecifiedTests=false'`. This explicit integration test requires actual BGE-M3 and never substitutes a fake embedding model. A successful compile alone does not pass this gate.

`./scripts/run-backend.ps1 -Database reverse_ai_e2e -Bootstrap` loads private environment values and starts the local app. Bootstrap only for first identity creation; omit it subsequently. Stop the running backend before Maven packaging on Windows to release the JAR lock.

The current embedding API uses the fixed-route gateway described in ADR 0006 because Docker 29 did not publish ports for an internal-only model network. The model container itself still has no external network. Gateway routes allow only tags/embed, cap body size and reject downloads/chat. Run scripts/test-embedding-boundary.ps1 for repeatable configuration and HTTP boundary checks. These checks do not constitute the M7 independent sandbox review.

Retrieval API supports mode=LEXICAL, VECTOR or HYBRID and graph=true/false for measured ablations. Legacy hybrid=true remains supported. AI planning accepts explicit retrievalMode=LEXICAL or HYBRID; HYBRID requires a complete active-model index. Plan grounding metadata stores prompt/context hashes, exact source commit, actual retrieval mode and model coverage. `scripts/test-ai-plan.ps1 -RetrievalMode HYBRID` exercises real local hybrid grounding followed by the configured free external provider under project consent.

## Trusted runtime fixture (M3)

`./scripts/build-runtime-fixture.ps1` copies only the bundled owned fixture into var/approved/runtime_booking, pins its Git commit and builds it inside Docker. It refuses an unrelated existing fixture directory. No target Maven command runs on the host. The ignored .tools/runtime-images.json contains the built image ID and exact commit. The private .env is outside the Docker build context.

Start `./scripts/run-backend.ps1 -Database reverse_ai_e2e -RuntimeFixtures` (add -Bootstrap only for first identity provisioning). Runtime defaults disabled. In the UI create/select a project, use fixture runtime_booking and its manifest commit, and explicitly check the trusted runtime authorization box. Other fixtures and STATIC_ONLY grants cannot obtain runtime execution. Each runtime scan records actual observations and cleans its containers before completion. No customer/third-party runtime is supported by this profile.

Run `./scripts/test-runtime-fixture.ps1` for real two-reproduction/clean-control scans, replay, policy denial, container boundary checks, running cancellation and cleanup. Artifact: .tools/runtime-acceptance.json. The source oracle is fixtures/runtime/src/main/resources/booking-contract.json; seed labels are not supplied to the scanner as answers. GET /scans/{id}/runtime-regression returns the scoped immutable structured plan. Replay requires a new approved grant/scan for the same image/commit; missing or changed prerequisites block execution.

For real browser acceptance export private operator values plus RUNTIME_FIXTURE_COMMIT from the built manifest and run `npx playwright test --config playwright.runtime.config.ts` in frontend. This separate config runs only the explicit runtime acceptance; ordinary static UI tests remain independent. Neither test invokes a target application on the host.

Cleanup can remain pending if Docker is unavailable; Temporal retries it. Do not claim a run successful while it is CLEANING. Do not prune unrelated volumes, run arbitrary commands or mount host files to bypass a blocked runtime.

## Extended owned web QA (M4)

Build `docker build --tag reverse-ai/browser-probe:local fixtures/browser-probe`, then `./scripts/build-runtime-fixture.ps1 -Web`. The operator manifest freezes all app/tool IDs and database-bearing advisory image. This takes real browser/database downloads; no fake offline result exists. All target builds and browser/script execution occur inside Docker. Trivy scans the generated SBOM offline and never mounts the Docker socket.

Start the backend with -RuntimeFixtures. Select runtime_booking and the manifest commit; explicitly choose extended owned-fixture QA in the UI. The TRUSTED_WEB grant authorizes only the bundled pinned browser/schema/advisory/passive steps. General live URLs are rejected, and a narrower grant cannot escalate. Artifacts require authenticated tenant/scan access; View browser evidence displays the actual captured fixture state.

`./scripts/test-web-fixture.ps1` runs real two-reproduction/clean-control scans twice with regression replay, artifact checks, advisory-status checks and running cancellation/cleanup. `./scripts/test-web-scope-expiry.ps1` modifies only the explicitly guarded disposable reverse_ai_e2e synthetic grant while its fixture runs, verifies cleanup/PARTIAL/no confirmed finding and HTTP 403 for a new start. It refuses any other database. Do not point these acceptance scripts at customer data.

Browser: export private operator values and RUNTIME_FIXTURE_COMMIT from the manifest; run `npx playwright test --config playwright.runtime.config.ts web-scan.spec.ts`. Ordinary static UI tests use the default config. `benchmarks/eval/summarize_web.py` derives a compact public synthetic report from actual ignored .tools/web-acceptance.json, without copying full advisory descriptions. No production accuracy, complete accessibility, exploitability or hardened-isolation claim follows from these fixture gates.

## Owned concurrency/load/recovery fixture (M5)

`./scripts/build-qa-fixture.ps1` pins `var/approved/qa_booking` and builds the separate owned target entirely inside Docker, including JUnit and PIT. Do not run this standalone fixture's Maven build on the host. `.tools/qa-images.json` records its source/image/proxy identities. The private `.env` is outside its build context.

`./scripts/test-qa-fixture.ps1` measures two fresh isolated experiments independently of platform orchestration. Its ignored `.tools/qa-acceptance.json` contains actual XML/JSON/traces, not public/customer artifacts. Explicit parser acceptance: `./scripts/maven.ps1 -pl control-api -am test '-Dtest=AdvancedMeasurementsParserTest,QaMeasurementsAcceptanceIT' '-Dqa.report=D:/reverse-ai/.tools/qa-acceptance.json' '-Dsurefire.failIfNoSpecifiedTests=false'`.

Start the backend with `-RuntimeFixtures`, use fixture `qa_booking` and the exact QA manifest commit, and select only the concurrency/load/recovery authorization checkbox. Default remains static only. A static/runtime/web grant cannot escalate to `TRUSTED_QA`. General URLs and production load remain unsupported. The UI's Load measured QA evidence button reads actual scoped counters and provides the raw JSON artifact download. Passing experiments are not bug findings.

`./scripts/test-qa-scan.ps1` checks real Temporal dispatch, repeat/replay, narrower-profile denial, unknown URL rejection, artifact hashes, running cancellation and cleanup against the synthetic e2e database. `./scripts/test-web-scope-expiry.ps1 -Profile TRUSTED_QA` verifies active QA grant expiry; it refuses any database except disposable `reverse_ai_e2e`. For UI acceptance, export the private operator environment and `QA_FIXTURE_COMMIT`, then run `npx playwright test --config playwright.runtime.config.ts qa-scan.spec.ts`. Downloads preserve the stored bytes and verify their hash before saving. JaCoCo/PIT scope is the named ledger class only; spans are explicit QA client spans, not complete system tracing. See ADR 0009 and the ledger for current gate status.

## Static language and incremental index profile (M6)

Build the owned parser tool with `./scripts/build-source-parsers.ps1`; it records the actual immutable image ID in ignored `.tools/parser-image.json`. The image uses pinned Babel/CPython and tests itself during its Docker build. No target scripts or source are executed. Run `./scripts/prepare-language-fixture.ps1` to prepare two exact owned language commits, then start `./scripts/run-backend.ps1 -Database reverse_ai_e2e -RuntimeFixtures -Languages`. Language tools are opt-in; absent prerequisites are reported as unavailable, with no hidden host parser fallback.

Use fixture `languages_demo` and its `.tools/language-fixture.json` initial/incremental commits in the UI, leaving runtime authorization checkboxes off. Load source indexing evidence shows actual analyzed/reused/persisted counts and bounded change/import-impact paths. Exports include that coverage. Tools and budgets are frozen at admission; a changed operator parser selection is rejected. Existing pre-M6 pending intents pin their source selection once at dispatch. New static workflows have a versioned durable parser cleanup step; prior history remains replay compatible.

Explicit real-parser integration test: `./scripts/maven.ps1 -pl control-api -am test '-Dtest=LanguageIndexAcceptanceIT' '-Dparser.manifest=D:/reverse-ai/.tools/parser-image.json' '-Dsurefire.failIfNoSpecifiedTests=false'` with the guarded `DB_URL=jdbc:postgresql://localhost:5432/reverse_ai_test` and private DB password loaded into the process. `IndexRecoveryTest` uses a synthetic PostgreSQL trigger to interrupt the second index batch, then proves persisted progress, cache reuse, exact resume and no duplicated chunks; it also checks frozen-policy denial.

`./scripts/test-scale.ps1` runs real 1k/10k/50k full, incremental and fresh-reindex benchmarks on the disposable test DB. It overwrites synthetic test records, never customer databases; tests enforce that database name. Generated Git objects contain benign source and never require a host checkout/build. Reports measure actual wall time, throughput, JVM heap, process high-water RSS and allocated test-DB bytes, with exact evidence/manifest equality. The five-second fixture performance objectives and the indexing benchmark measure different workloads; do not combine them into one enterprise SLO claim.

For browser acceptance, export private operator credentials plus `LANGUAGE_INITIAL_COMMIT` and `LANGUAGE_INCREMENTAL_COMMIT` from the fixture manifest, then run `npx playwright test --config playwright.runtime.config.ts language-scan.spec.ts`. To run all owned runtime UI tests, also set `RUNTIME_FIXTURE_COMMIT` and `QA_FIXTURE_COMMIT`, and omit the test filename. Default Playwright config runs the ordinary static UI test using `FIXTURE_COMMIT`.

## Local operations, storage and retention (M7)

Load scan history retrieves persisted scans for the selected project. Operations/release-gate and audit views require a tenant administrator. The default local policy permits two active admissions and one hundred retained scans per tenant; reaching a limit returns 429. Explicitly purge terminal evidence to free retained slots. Fixed worker/global limits also apply; models cannot raise them. A deadline or revoked grant requests cancellation and cleanup rather than fabricated success.

Artifacts default to DATABASE mode. To opt into the tested local filesystem adapter, configure private `APP_ARTIFACTS_MODE=FILESYSTEM` and `APP_ARTIFACTS_ROOT=D:/reverse-ai/var/artifacts` before starting the backend. Keep that absolute root identity stable. The application journals writes, rejects link/junction traversal and checks bytes against their stored hashes. Do not point this directory at target repositories or a shared/unreviewed volume. A changed/missing historical root produces pending/error state; restore it before retrying cleanup. No external S3/provider integration is claimed.

Purge derived scan evidence is an explicit administrative action after a scan becomes terminal. It removes derived database/cache/artifact references and schedules filesystem/closed-workflow-history deletion; active investigations block the request. Refresh purge status until COMPLETED. PENDING plus an error code means cleanup is unfinished. The original source repository is outside the purge operation. Logical deletion does not remove existing backup copies or establish secure physical erasure. Delayed retries of a purged admission key return 410 instead of starting another scan.

`./scripts/test-database-recovery.ps1` requires the disposable `reverse_ai_test` database, creates a unique owned restore database, runs real pg_dump/pg_restore, compares counts/probe, preserves an ignored synthetic dump in var/backups, and drops only that new restore DB. It is not a command to run against customer data or an off-host DR certification. Back up filesystem artifact bytes and their root identity/journal consistently as a separate deployment concern.

The actual browser lifecycle test is `npx playwright test --config playwright.runtime.config.ts lifecycle.spec.ts` with the same private operator environment and `FIXTURE_COMMIT` as the static UI test. It uses genuine API responses, including a delayed read to verify logout isolation, and checks real history/revocation/audit/purge completion. `HttpBoundaryAcceptanceIT` explicitly checks a real unknown-length streamed HTTP body against the running local API; it is not included in offline/default tests.

Before any enterprise deployment, satisfy [the release plan](M7_RELEASE_PLAN.md). This machine has no independently reviewed hardened worker. Arbitrary target builds/code and general active live testing stay disabled. The development Basic-auth/localhost, local filesystem and application-audit profiles are not substitutes for reviewed production identity, managed object storage, tamper-proof audit or isolation.
