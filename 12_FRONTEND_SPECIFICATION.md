# Frontend specification
Build an original, professional developer-tool interface; restrained neutral palette, clear status colors, accessible focus, responsive desktop/mobile. No filler labels, fictitious findings or hardcoded charts. Empty and unavailable states are essential.
## Pages
1. Projects: searchable list, target mode, last scan, capability status, new project form. 
2. New scan wizard: Repo/Live/Both, URL/ref or fixture, authorization proof and scope, safe capabilities, budgets, consent; preview unsupported and prerequisites; validate server-side. If grant not approved, disable execution and explain.
3. Scan detail: workflow phase, actual task counts and elapsed time; live event log, task history, remaining quota, cancel, skipped reasons; terminal status and partial failure banner. No exact progress percentage unless denominator is defined.
4. Findings: filters for status/severity/category, provenance, method; evidence-backed details and actual vs expected, code path/lines, source snippet and tool output, reproduction/seed and verification outcome; download regression/test artifact; no fake fix button.
5. Architecture explorer: React Flow graph with type filters and neighborhood expansion, inferred vs observed style, unresolved edges, node detail and source evidence; must remain responsive on large graph via pagination.
6. Coverage: separate code, API, UI and behavioral metrics with measured denominators, blocked/skipped list, risk-prioritized next topics. No made-up blended score.
7. History and report: compare two snapshots, retained findings and fixed/reopened only if evidence supports comparison; JSON/Markdown export.
8. Settings: runtime profile, LLM provider readiness (never expose key), scope grants/consent, storage and scan budget; access role restrictions.
## Implementation
Use typed API client based on checked OpenAPI spec. Handle loading, empty, offline/reconnect, permission denial, partial result, cancellation, server errors. SSE reconnect with cursor and fetch final state; fallback polling. Escape untrusted logs and Markdown; do not render arbitrary target HTML. Use stable keys and virtualization for large tables. Keyboard navigation, descriptive labels, semantic headings, contrast. Graph accessible alternative list. 
## E2E
Playwright test create fixture project, grant, start scan, see actual completion and finding evidence, export, cancel scan, denied scope, provider-offline and mobile/keyboard flows. Fixture data must come through real backend and engine, not frontend constants.
