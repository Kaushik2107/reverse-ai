# Product requirements
## Target problem and value
Software teams cannot always manually inspect every module, test sequence, error path, regression or inter-service interaction. ReVerse AI automatically builds a model of authorized software, selects useful experiments, checks observed outcomes and turns reproducible defects into regression tests. Existing tools cover individual pieces; the proposed differentiation is adaptive, evidence-driven investigation from reverse-engineered behavior.

## Entry modes
| Mode | Input | What is possible | Limits |
|---|---|---|---|
| REPOSITORY | Approved Git URL/ref or local trusted fixture | Static, dependencies, AST, inference, code retrieval; runtime only when safely runnable | Missing env, private dependencies, external services, requirements |
| LIVE | Authorized URL + scope grant | Passive discovery, accessibility/compatibility on authorized pages; active tests only in approved non-production scope | No internal code/DB visibility; auth and business requirements may be unavailable |
| BOTH | Repo, deployed URL, matching deployment identifier | Cross-reference behavior and source when revision attested | Do not claim source causality without verified deployment match |
User should provide minimal input; project discovery identifies requirements, requests missing environment only when necessary, transparently skips unavailable capabilities. Optional auth profiles use synthetic test accounts and secret references.

## Features
1. Create project with target type, repository ref, authorization/scope, scan budget, consent policy, and allowed capabilities.
2. Immutable snapshot discovery: language/build/framework/service inventory, dependencies, manifests and known test suites.
3. Reverse engineering: typed symbol/dependency graph; API and UI state transitions; documented vs inferred business rules; unknown edges explicit.
4. Hybrid RAG over source, docs, graph, historical results and redacted logs. Cite commit, path/lines, evidence ID; no cross-tenant retrieval.
5. Supervisor dispatches compatible tests using risk, uncertainty, coverage and cost; expands bounded DAG using results.
6. Tool execution: static analysis, dependency checks, REST/API, browser/accessibility, unit/integration, business state model, regression, concurrency/performance/resilience in isolated approved environments.
7. Independent verification: reproduce candidate, minimize reproducible scenario, distinguish observation vs expected rule, deduplicate.
8. Report: verified defects vs candidates, evidence, severity, confidence basis, fix suggestion, test artifact, measured coverage, skipped/blocked reasons. No automatic patch or push.
9. Re-scan exact new commit, reuse only valid index partitions, invalidate impacted tests, compare findings and coverage.
10. UI for scans, findings, evidence, architecture graph, coverage, capability/permission settings, budget, history, export and cancellation.

## Non-functional requirements
Tenant isolation; authentication; auditability; bounded cost/time; graceful cancellation; durable recovery; reproducible inputs; no unsandboxed execution; source privacy; incremental ingestion; transparent metrics. Accessibility and responsive UI. Default local process should fit a developer laptop through small concurrency, storage quotas and optional profiles. No guarantees of universal detection or arbitrary runtime support.

## Finding statuses
CANDIDATE = tool/AI hypothesis without validated oracle; OBSERVED = recorded behavior but unclear correctness; VERIFIED = deterministic evidence and valid oracle reproduced; DISMISSED = disproven/duplicate with reason; INCONCLUSIVE = blocked, flaky or insufficient evidence. Static analyzer results can be verified as a rule-based static defect only if location and rule evidence validate; label verification method STATIC rather than RUNTIME.

## User stories
Developer: scan a branch before merging; inspect findings and replay regression. QA: see uncovered workflow branches and reproduce defect. Maintainer: understand undocumented service map without treating inferred behavior as guaranteed. Admin: restrict scopes, resource budgets and data sharing, audit execution. 
