# API contracts
Base /api/v1; JSON UTF-8; OpenAPI contract committed and checked against integration tests. Auth via Spring Security; derive tenant from session/token, never trust caller-supplied tenant. Idempotency-Key for create/start/cancel. Pagination cursor and bounded limit. UTC timestamps and safe error responses.

| Method / resource | Purpose |
|---|---|
| POST /projects | create project and normalized target descriptors |
| GET /projects, GET /projects/{id} | list/detail |
| POST /projects/{id}/scope-grants | request authorization; verify and approve via trusted process |
| GET /projects/{id}/capabilities | available/conditional/blocked and reason |
| POST /projects/{id}/scans | create authorized budgeted scan |
| GET /scans/{id} | state, phase, actual metrics, gaps, budgets |
| POST /scans/{id}/cancel | request cancellation (idempotent) |
| GET /scans/{id}/events | SSE replay via Last-Event-ID |
| GET /scans/{id}/tasks | list by type/state, bounded pagination |
| GET /scans/{id}/findings | filter status/severity/category |
| GET /findings/{id} | evidence and reproduction; redacted source refs |
| GET /scans/{id}/coverage | independent metric denominators + gaps |
| GET /scans/{id}/graph | paginated neighborhood query, limits |
| GET /scans/{id}/artifacts/{artifactId} | scoped verified artifact retrieval |
| GET /scans/{id}/export?format=json | report; later Markdown/SARIF |
| DELETE /projects/{id} | retention-aware deletion workflow |
| GET /health/live, /health/ready | infrastructure health; no private data |

Example create project:
```json
{"name":"Booking fixture","mode":"REPOSITORY","repository":{"url":"https://github.com/example/authorized-fixture","ref":"main"},"modelDataConsent":"LOCAL_ONLY"}
```
Live input includes normalized HTTPS URL, nonproduction status and separate verified scope grant. Both mode includes deployment identifier if known.
Example start scan:
```json
{"scopeGrantId":"uuid","profile":"STATIC_ONLY","budget":{"maxWallSeconds":900,"maxTasks":100,"maxTokens":20000,"maxConcurrentWorkers":2},"capabilities":["java.static.v1","repo.inventory.v1"]}
```
Server clips budgets to grant and tenant maxima; reject incompatible profile, expired grant and unauthorized host. Return HTTP 202 {scanId,status:"QUEUED",links:{...}}. 
Scan states: QUEUED → DISCOVERING → INDEXING → PLANNING → EXECUTING → VERIFYING → REPORTING → COMPLETED; use PARTIAL for meaningful incomplete run, FAILED for cannot proceed, CANCEL_REQUESTED → CANCELLED. Repeated planning waves can alternate EXECUTING/VERIFYING/PLANNING. Terminal results immutable; retries create new attempt or scan. State transitions validated.
Events: id = increasing sequence per scan, event = scan.phase/task.updated/finding.updated/coverage.updated/scan.terminal; data = {scanId,seq,time,status,summary,resourceId}; no raw secrets. UI reconnect and replay; fallback poll. Avoid fake progress percentage: report discovered, completed, blocked and dynamic totals.
Finding response example fields: {id,category,severity,status,verificationMethod,title,expected,actual,oracleType,evidence:[{id,type,path,startLine,endLine,commit,artifactId}],reproduction,rootCauseHypothesis,regressionArtifactId,limitations}. Null when unknown, never invent.
Errors: 400 validation, 401 auth, 403 scope/role, 404 hidden unauthorized resource, 409 invalid state/conflict, 422 unsupported, 429 quota, 503 dependency. Body {code,message,traceId,details:safe}. Test cross-tenant denial on every resource, replay and cancellation.
