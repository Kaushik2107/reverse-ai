"""Generate the initial supported API contract; no unsupported routes are advertised."""
import json
from pathlib import Path

root = Path(__file__).resolve().parent.parent
uuid = {"type": "string", "format": "uuid"}
error = {"description": "Safe error envelope", "content": {"application/json": {"schema": {"$ref": "#/components/schemas/Error"}}}}
paths = {}

def operation(path, method, description, status="200", schema=None, body=None, parameters=(), public=False):
    response = {"description": "Successful response"}
    if schema is not None:
        response["content"] = {"application/json": {"schema": schema}}
    result = {"description": description, "responses": {status: response, "default": error}}
    params = [{"in": "path", "name": name, "required": True, "schema": uuid} for name in ("project", "id", "plan", "finding", "scan", "artifact", "grant", "job") if "{" + name + "}" in path]
    params += list(parameters)
    if method == "post":
        params.append({"in": "header", "name": "X-CSRF-TOKEN", "required": True, "schema": {"type": "string"}, "description": "Obtain from /session; preserve its JSESSIONID cookie"})
    if params:
        result["parameters"] = params
    if body:
        result["requestBody"] = {"required": True, "content": {"application/json": {"schema": body}}}
    if public:
        result["security"] = []
    paths.setdefault(path, {})[method] = result

def obj(properties, required=()):
    return {"type": "object", "additionalProperties": False, "properties": properties, "required": list(required)}

def ref(name):
    return {"$ref": "#/components/schemas/" + name}

def query(name, schema):
    return {"in": "query", "name": name, "schema": schema}

key = {"in": "header", "name": "Idempotency-Key", "required": True, "schema": {"type": "string", "pattern": "^[A-Za-z0-9._-]{1,120}$"}}
generic = {"type": "object"}
operation("/health/live", "get", "Process liveness", schema=obj({"status": {"type": "string"}}, ("status",)), public=True)
operation("/health/ready", "get", "Migrated PostgreSQL readiness; not model readiness", schema=generic, public=True)
operation("/session", "get", "Authenticated identity and CSRF token; no credentials returned", schema=generic)
operation("/projects", "get", "Bounded tenant-scoped projects; use final UUID as next cursor", schema={"type": "array", "items": ref("Project")}, parameters=[query("limit", {"type": "integer", "minimum": 1, "maximum": 100}), query("cursor", uuid)])
operation("/projects", "post", "Admin creates a fixture project with local-only default consent", "201", ref("Project"), obj({"name": {"type": "string", "minLength": 1, "maxLength": 120}, "modelDataConsent": {"type": "string", "enum": ["LOCAL_ONLY", "EXTERNAL_ALLOWED"]}}, ("name",)), [key])
operation("/projects/{project}", "get", "Tenant-scoped project detail; unauthorized resource hidden as 404", schema=ref("Project"))
operation("/projects/{project}/scope-grants", "post", "Admin authorizes only a synthetic fixture under the operator-approved root; no arbitrary URL or host path", "201", generic, obj({"fixture": {"type": "string", "pattern": "^[A-Za-z0-9_-]{1,100}$"}, "commit": {"type": "string", "pattern": "^[0-9a-f]{40}$"}, "executionProfile": {"type": "string", "enum": ["STATIC_ONLY", "TRUSTED_FIXTURE", "TRUSTED_WEB", "TRUSTED_QA"]}}, ("fixture", "commit")))
operation("/projects/{project}/scans", "post", "Persist idempotent static or explicitly approved bundled trusted-fixture scan; Temporal required", "202", ref("Scan"), obj({"scopeGrantId": uuid, "profile": {"type": "string", "enum": ["STATIC_ONLY", "TRUSTED_FIXTURE", "TRUSTED_WEB", "TRUSTED_QA"]}}, ("scopeGrantId",)), [key])
operation("/projects/{project}/scans", "get", "Tenant/project-scoped newest-first scan history; final UUID is next cursor", schema={"type":"array","items":ref("Scan")}, parameters=[query("limit",{"type":"integer","minimum":1,"maximum":100}),query("cursor",uuid)])
operation("/projects/{project}/scope-grants/{grant}/revoke", "post", "Admin revokes this grant and durably requests cancellation of its active scans", schema=generic)
operation("/operations", "get", "Admin reads own-tenant limits, dispatch/retention state and explicit blocked hardened-execution gate", schema=generic)
operation("/audit", "get", "Admin reads bounded application audit metadata for their tenant; not a tamper-proof external log", schema={"type":"array","items":generic}, parameters=[query("after",{"type":"integer","format":"int64","minimum":0}),query("limit",{"type":"integer","minimum":1,"maximum":100})])
operation("/scans/{scan}/retention", "post", "Admin explicitly purges terminal derived scan data; active investigations rejected; physical storage/workflow history cleanup remains PENDING until verified", "202", generic)
operation("/retention/{job}", "get", "Admin reads own-tenant durable purge status; incomplete cleanup is not reported complete", schema=generic)
operation("/projects/{project}/capabilities", "get", "Truthful conditional/unavailable capability manifest", schema={"type": "array", "items": generic})
operation("/scans/{id}", "get", "Actual persisted phase and configuration fingerprint", schema=ref("Scan"))
operation("/scans/{id}/cancel", "post", "Persist cancellation and signal workflow; terminal results immutable", schema=ref("Scan"), parameters=[key])
for suffix in ("files", "findings"):
    operation("/scans/{id}/" + suffix, "get", "Bounded cursor-paginated persisted " + suffix + "; evidence is a JSON object", schema={"type": "array", "items": generic}, parameters=[query("limit", {"type": "integer", "minimum": 1, "maximum": 100}), query("cursor", uuid if suffix == "findings" else {"type": "string", "maxLength": 2048})])
operation("/findings/{finding}", "get", "Exact tenant-scoped finding with immutable source provenance", schema=generic)
operation("/scans/{id}/events", "get", "Finite SSE cursor replay; reconnect using Last-Event-ID", parameters=[{"in": "header", "name": "Last-Event-ID", "schema": {"type": "integer", "minimum": 0}}])
paths["/scans/{id}/events"]["get"]["responses"]["200"]["content"] = {"text/event-stream": {"schema": {"type": "string"}}}
operation("/scans/{id}/export", "get", "JSON or Markdown snapshot report; export cap disclosed", schema=generic, parameters=[query("format", {"type": "string", "enum": ["json", "markdown"]})])
paths["/scans/{id}/export"]["get"]["responses"]["200"]["content"]["text/markdown"] = {"schema": {"type": "string"}}
operation("/scans/{scan}/artifacts/{artifact}", "get", "Authenticated tenant/scan-scoped immutable PNG or JSON artifact; content hash checked, no sniffing", schema={"type":"string","format":"binary"})
operation("/scans/{id}/runtime-regression", "get", "Scoped immutable structured regression plan; replay requires a new approved isolated fixture scan", schema=generic)
operation("/scans/{id}/coverage", "get", "Separate file, durable index/cache/impact and runtime attempt denominators; JaCoCo counters exist only for actual instrumented named-class attempts", schema=generic)
operation("/scans/{id}/retrieve", "get", "Tenant/snapshot-scoped bounded lexical or local hybrid retrieval with exact provenance", schema=generic, parameters=[query("query", {"type": "string", "maxLength": 2000}), query("topK", {"type": "integer", "minimum": 1, "maximum": 20}), query("maxCharacters", {"type": "integer", "minimum": 100, "maximum": 12000}), query("hybrid", {"type": "boolean"}), query("mode", {"type": "string", "enum": ["LEXICAL", "VECTOR", "HYBRID"]}), query("graph", {"type": "boolean"})])
operation("/scans/{id}/vectors", "post", "Admin indexes bounded chunks using local BGE-M3 only", schema=generic, parameters=[query("limit", {"type": "integer", "minimum": 1, "maximum": 100})])
operation("/scans/{id}/graph", "get", "Declaration-only graph; unresolved call relations are not invented", schema=generic, parameters=[query("limit", {"type": "integer", "minimum": 1, "maximum": 200})])
operation("/scans/{id}/agent-plan", "post", "Admin requests strict evidence-scoped plan; explicit project cloud consent required", schema=generic, body=obj({"query": {"type": "string", "minLength": 1, "maxLength": 1000}, "retrievalMode": {"type": "string", "enum": ["LEXICAL", "HYBRID"]}}, ("query",)))
operation("/scans/{id}/agent-plan/{plan}", "get", "Persisted plan and actual task observations", schema=generic)
operation("/scans/{id}/agent-plan/{plan}/execute", "post", "Queue one immutable allowlisted DAG execution; stable Temporal workflow ID", "202", generic, parameters=[key])
operation("/scans/{id}/agent-plan/{plan}/cancel", "post", "Persist cancellation; undispatched tasks are explicitly skipped", schema=generic, parameters=[key])
operation("/models/status", "get", "Readiness metadata without keys", schema=generic)
operation("/models/diagnostic", "post", "Admin requests quota-reserved synthetic JSON-only connectivity test; no source supplied", schema=generic)

schemas = {
    "Error": obj({"code": {"type": "string"}, "message": {"type": "string"}, "traceId": {"type": "string"}, "details": generic}, ("code", "message", "traceId", "details")),
    "Project": obj({"id": uuid, "name": {"type": "string"}, "mode": {"type": "string"}, "modelDataConsent": {"type": "string"}, "createdAt": {"type": "string", "format": "date-time"}}, ("id", "name", "mode", "modelDataConsent", "createdAt")),
    "Scan": {"type": "object", "required": ["id", "status"], "properties": {"id": uuid, "status": {"type": "string"}, "manifest_hash": {"type": "string", "nullable": True}, "configuration_fingerprint": {"type": "string", "nullable": True}, "configuration": {"type": "string"}, "created_at": {"type": "string", "format": "date-time"}}}
}
paths["/scans/{scan}/artifacts/{artifact}"]["get"]["responses"]["200"]["content"] = {"image/png": {"schema": {"type": "string", "format": "binary"}}, "application/json": {"schema": generic}}

spec = {"openapi": "3.0.3", "info": {"title": "ReVerse AI supported local API", "version": "0.2.0", "description": "Only implemented local fixture/static and gated intelligence routes. No general live/runtime/enterprise support is advertised."}, "servers": [{"url": "http://127.0.0.1:8080/api/v1"}], "security": [{"basicAuth": []}], "paths": paths, "components": {"schemas": schemas, "securitySchemes": {"basicAuth": {"type": "http", "scheme": "basic"}}}}
(root / "docs/openapi.json").write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8")
