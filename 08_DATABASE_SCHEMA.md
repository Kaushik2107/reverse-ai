# Data model
Implement Flyway migrations and domain models. All IDs UUID, timestamps UTC, tenant_id enforced in query/service and DB constraints (RLS in production where applicable). Use FK pairs (tenant_id, id) for cross-resource relationships, unique indexes and retention. 
| Table | Essential fields |
|---|---|
| tenants, users, memberships | identity, role, enabled, consent policy |
| projects | tenant, name, target mode, configured repo/live targets, retention |
| scope_grants | project, proof reference, allowed hosts/paths/ref/mode, expiry, owner, limits, approval, state |
| snapshots | project, canonical target, commit SHA/deployment revision, manifest hash, size, status |
| file_manifest | snapshot, path, content hash, size, parse status, language |
| chunks | file, symbol, line bounds, hash, text/reference, parser version |
| chunk_embeddings | chunk hash namespace, model/version, vector dimension, vector, created |
| graph_nodes, graph_edges | snapshot, typed keys, from/to, provenance, resolution |
| scans | project, snapshot, workflow ID, status, config fingerprint, requested/capped budget, progress, timestamps |
| tasks, task_dependencies | scan, wave, capability, role, state, fingerprint, attempt, deadline, dependency IDs |
| hypotheses | scan, subject, oracle quality, evidence refs, confidence basis, state |
| test_plans | task, adapter id/version, structured args, plan hash, oracle, scope grant |
| test_runs | plan, attempt, sandbox ID, result, timings, tool version, error, trace ID |
| artifacts | tenant, scan, object key, sha256, MIME, bytes, retention, redaction |
| observations | test run, evidence IDs, kind, expected/actual, raw source pointer, digest |
| findings | scan, category, rule, fingerprint, status, severity, title, confidence basis, verification method and cause |
| finding_evidence | finding, observation/artifact/chunk ref, role, provenance |
| coverage_items | scan, type, subject, applicable status, executed, result, reason, metric denominator source |
| scan_events/outbox | scan, sequence, event type, safe JSON payload, created, delivery state |
| usage_ledger | scan/task, resource type, reserved and consumed quantities, currency/model metadata |
| audit_events | tenant, actor, action, subject, decision, policy version, trace ID |
| regression_artifacts | finding, executable artifact ref, language/framework, replay requirement |
| cleanup_jobs | snapshot/sandbox/artefact refs, retention/legal hold policy, attempts |
Use explicit state transitions; optimistic version column or conditional updates for concurrent mutations. Unique (scan_id, task fingerprint) and (plan_id, attempt) support idempotency. Append observations/events; findings can be versioned with history. Use JSONB only for bounded typed payloads and adapter extras, not arbitrary secrets. 
Index scan state, task state/deadline, event scan+sequence, graph endpoints, manifests snapshot+path, chunk FTS and vector per embedding dimension/version. Store code and embeddings tenant-scoped; deleting source must remove derived graph/chunks/vectors and artifacts subject to retention. Private keys and auth tokens are secret references only.
