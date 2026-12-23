# Development foundation

This is an incomplete M0 foundation, not a scanning application. Java 23 is explicitly authorized. Maven 3.10.3 is installed under ignored `.tools`; `scripts/maven.ps1` sets the installed JDK path. No global PATH changes were made.

Private `.env` contains a generated database password. Never commit it or print it. PowerShell processes must explicitly load required environment variables; Spring does not automatically load `.env`.

Start infrastructure: `docker compose --profile dev-lite up -d`. The initial verification used a standalone `reverse-ai-dev-db` container on port 5432; stop that container before starting Compose. Never delete its volumes without reviewing data retention. Compose currently provides PostgreSQL only; Temporal is pending M1.

Run backend tests against a **dedicated disposable test database** using DB_URL, DB_USER and DB_PASSWORD, then `./scripts/maven.ps1 verify`. FoundationTest resets its synthetic tables. Never point tests at a retained or production database. Integration tests deliberately fail when PostgreSQL is absent.

Build: `./scripts/maven.ps1 package`. Run `java -jar control-api/target/control-api-0.1.0-SNAPSHOT.jar` with DB_PASSWORD exported. Health: `/api/v1/health/live` and `/api/v1/health/ready`. Backend binds loopback by default. Authentication uses BCrypt database identities and HTTP Basic for local use; no public registration or default credentials. CSRF stays enabled. TLS and production identity integration remain pending. Project creation is an initial contract subset and is not yet idempotent or a complete scan target contract.

Frontend: `cd frontend`, `npm ci`, `npm run typecheck`, `npm run build`, `npm run dev`. Server-only API_BASE_URL defaults to the loopback backend. The page reports actual readiness and explicitly unavailable scanning features.

Migration recovery: never edit applied V1 or enable Flyway clean. Back up retained databases before upgrades; deploy forward correction migrations or restore a tested backup. Fresh migration tested only on disposable synthetic database.
