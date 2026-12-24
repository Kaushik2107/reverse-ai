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

V1–V3 migrations are append-only. Back up retained databases before upgrades; recover by forward correction migrations or tested backup restore. Never enable Flyway clean or delete volumes casually. `docker compose down` stops infrastructure and retains named volumes.

M2–M5 are not yet delivered. See IMPLEMENTATION_STATUS.md for exact evidence, gates and limitations.
