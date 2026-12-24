# Implementation status

Active at the owner's request. Java 23 is authorized by ADR 0002. This is not a final platform or enterprise-readiness claim.

| Milestone | Status | Gate evidence and limits |
|---|---|---|
| M0 foundation | VERIFIED | Local Maven/Next builds, fresh migrations, auth/CSRF/tenancy and loopback PostgreSQL/Temporal. GitHub backend/frontend jobs passed on 52f3bff (run 51636935881); newest checkpoint CI pending. |
| M1 static slice | VERIFIED | Pinned Git AST analysis; four seeded snapshots and four clean controls; cancellation, expiry, idempotency, replay, actual worker restart recovery; real browser export and API contracts. Two literal-rule families only (ADR 0004). |
| M2 initial intelligence | VERIFIED | Actual BGE-M3/native pgvector/FTS/graph; exact-symbol/span Recall@5 12/12; vector and graph ablations; real consented hybrid-grounded Gemini plan and two Temporal tasks; policy/quota/deadline/tenant/snapshot tests. Scope is a bounded initial typed DAG, not the full adaptive-agent vision. |
| M3 trusted runtime | VERIFIED | Actual container-only Spring/REST Assured runs: two reproductions, clean control, matching regression replay, policy denial, idempotency, cancellation/cleanup, boundary samples and real browser export. Only bundled pinned owned fixture (ADR 0007). |
| M4 initial owned web QA | VERIFIED | Real Playwright/axe, JSON schema, offline SBOM/advisory checks, two fresh runs/control and replay, authenticated PNG artifacts, passive URL/redirect/browser denial, active scope expiry and cancellation/cleanup. General live URLs remain unsupported (ADR 0008). |
| M5 owned concurrency/resilience | VERIFIED | Real private Docker/Temporal concurrency/load/fault recovery, JaCoCo/PIT/client traces, repeat/replay, cancellation/expiry, artifact hashes and actual UI/download-integrity acceptance. Backend/frontend and earlier M3/M4 compatibility passed. Named owned fixture/classes only; no production load or hardened-runtime claim (ADR 0009). |
| M6 languages/scale | NOT_STARTED | Additional languages, incremental indexing and 1k/10k/50k benchmarks remain. |
| M7 enterprise | NOT_STARTED | Hardened isolation, independent review, retention, fair quotas and recovery remain. |

## Latest verified checkpoint

- Full scripts/maven.ps1 verify: exit 0 at 2026-12-24 23:36 local. 39 invocations (domain 1, gateway 4, intelligence 5, control 29), zero failures/errors/skips. PostgreSQL integration and Temporal test service use actual production activities/workflows; inherited foundation methods repeat in subclasses. Log .tools/build.log; module target/surefire-reports.
- Frontend typecheck/build: exit 0. Actual Playwright scan/export test: exit 0, 1 passed in 8.9s against real backend/container PostgreSQL/Temporal. Log .tools/browser-acceptance.log. No target code executes on host.
- Explicit real-model LocalRetrievalAcceptanceIT: exit 0, 1 passed in 14.19s. Actual BGE-M3 checks vector indexing/idempotency, partial coverage, vector-only/graph-off mode, tenant denial, content reuse and snapshot deletion. No embedding test double.
- scripts/test-retrieval.ps1: exit 0. 24 chunks; 12 semantic queries plus decoys. Exact method and line-span Recall@5/MRR: lexical 0/0; vector-only 1/1; hybrid without graph 1/1; hybrid with graph 1/1. Hybrid+graph p50/p95 505/799 ms. Small synthetic set, no general superiority/enterprise latency claim. Graph augments declarations and does not rerank. Report benchmarks/results/retrieval-2026-12-24.json.
- scripts/test-static-benchmark.ps1: exit 0. Four true positives, zero false positives/negatives across four seeds and four clean controls. Report benchmarks/results/static-2026-12-24.json. JLS static semantics only; runtime reachability unknown. First run failed an evaluator rule-ID mismatch; labels corrected to the existing analyzer contract and complete reruns passed, no detector tuning.
- scripts/test-embedding-boundary.ps1: exit 0. Non-root/read-only/no-host-bind/no-app-credential/resource/network configuration checks; actual downloads/chat 404, wrong method 405, oversized body 413. Report benchmarks/results/embedding-boundary-2026-12-24.json. This is not an independent sandbox security review.
- scripts/test-ai-plan.ps1 -RetrievalMode HYBRID: exit 0. Real Gemini plan 31f87dbf-395e-403f-85e0-30289dc6106b, scan f3ff57ec-98dd-41a1-95b0-6ca7dd8d1920, schema validated and COMPLETED, two actual Temporal tasks. Grounding records exact source commit, active digest, coverage and prompt/context hashes. Earlier failed request was not counted as passed. Safe metadata .tools/ai-plan-acceptance.json. Groq is unconfigured and unverified.
- Versioned task deadlines and 180-second overall bound tested. Actual previous synthetic history replays. A deliberately slow test-only activity times out and cannot turn the workflow successful. Task persistence rechecks terminal/cancel/deadline/scope state under a plan lock.

## Environment and boundaries

Docker Desktop 4.103.0 / engine 29.10.2; owner reinstalled Docker on D:. Active disk D:\Docker\WSL\disk\docker_data.vhdx. C: approximately 91 GiB free on resumption. Fresh engine lacked old project service data; project services and synthetic databases recreated. No old disk copies or volumes deleted by this resumed work. PostgreSQL/pgvector uses loopback 5432; Temporal 7233/8233. Main/test/e2e databases are separate; tests refuse any database except reverse_ai_test.

Ollama 0.40.25; local BGE-M3 567m digest 7907646426070047a77226ac3e684fbbe8410524f7b4a74d02837e43f2146bab, 1024 dimensions. Model container has only an internal network; a fixed-route gateway publishes loopback API (ADR 0006). Actual inference observed about 1.42 GiB model memory at one instant; no peak resource benchmark claimed. Docker 29 ignored port publication for the internal-only container; gateway resolved this without adding an external network to the model. Initial gateway startup failed on a readonly temp path and was corrected/retested.

Private .env stays ignored. User source is masked with known limitations, external context requires explicit project consent, and only explicitly configured confirmed-free providers can be used within reserved quotas. No automatic paid model. Spring AI errors retain only whitelisted status codes; response bodies/keys are never logged. Spring AI's leading numeric HTTP error format now has a regression check. Gemini transient failures remain real failures, not simulated successes.

## Remaining scope

Static rules cover integral literal zero divisor and negative literal array size; graph FILE/SYMBOL/DEFINES only. No arbitrary Git URL/live fetching or arbitrary target execution. Initial agent planning is one evidence-bound DAG with at most eight nodes/two concurrent ready tasks; executable capabilities are read-only lexical retrieval and independent pinned-source static reinspection. Full feedback-driven adaptive waves/risk calibration and broader graph semantics remain unfinished platform scope, not claimed by this initial M2 gate. Bundled trusted runtime/web QA are conditionally available after M3/M4; M5 adds the separate owned measurement fixture subject to the current gate status above. Expanded languages, enterprise scale and hardened arbitrary-code execution remain unfinished.

Follow docs/DEVELOPMENT.md and ADRs. Final platform handoff still requires the outstanding M6/M7, adaptive-agent and hardened-runtime scope, plus final claimed tests/security/benchmarks. Checkpoints below preserve the history of earlier gates; the milestone table and newest checkpoint describe current status.


## M3 verified checkpoint

Full Maven verify exited 0 after JSON-based Docker inspection fix: 41 invocations, zero failures/errors/skips. Frontend typecheck/build exited 0. Static browser acceptance passed; dedicated runtime browser acceptance exited 0, one test in 40.2s. scripts/test-runtime-fixture.ps1 exited 0: scans 13bac093-a80b-49db-9c06-7eff940341e6 and 0519ad0c-028b-41e6-8420-ed5a3ec02f15 completed, each with three actual observations; regression hash a0bf2611c3f658172c434157971e25780f9cb659c35b65b457b7453cec69db5e matched. Scan 1d53f26a-38f8-48d1-8741-f96a319bc384 cancelled during actual runtime and resources were verified removed. Report benchmarks/results/runtime-2026-12-25.json and ADR 0007 contain provenance, limits and failed-attempt corrections. Failed runtime/tool attempts remained PARTIAL and were not counted as verification. Default runtime is disabled; no arbitrary repository execution or hardened sandbox claim.

M2 checkpoint 72f9951 is pushed and its GitHub Actions run 51640915487 passed. M3 source checkpoint and newest CI follow this update. Next is M4; M4-M7 remain incomplete. The earlier Remaining scope paragraph predates M3: bundled trusted runtime is now available conditionally, while arbitrary target runtime remains unavailable. Full feedback-driven agents, live/broader QA and enterprise scope remain unfinished.

M4 work started after the verified M3 checkpoint f1d0e2d was pushed. Pinned Playwright 1.66.1/axe integration 4.14.1 browser tool is building inside Docker; scope tests use explicit test-only DNS/transport doubles. Owned fixture browser pages, schema adapter and actual CycloneDX/Trivy dependency scan are being implemented. No M4 result or gate is claimed yet.

## M4 verified checkpoint

Full Maven verify exited 0 with 49 invocations (39 control-api, 1 domain, 4 gateway, 5 intelligence), zero failures/errors/skips. Frontend typecheck/build exited 0. Real owned web scans f86a37a7-c9f1-4399-9be5-ff7de3ba27b7 and 92eb0f23-52d4-4142-96b6-00b8c0d0560d completed with seven actual attempts each and matching regression hashes. Each has five verified contract/rule findings and 28 advisory candidates explicitly SUSPECTED, four scoped artifacts. App/browser/schema/advisory container boundaries sampled; no host binds/ports/application credentials. Cancellation scan 73e52d85-550e-4376-884e-04345a096340 cleaned resources and reached CANCELLED. Scope-expiry scan ad2c4a3a-582e-482d-b880-d48913106ac2 reached PARTIAL/WEB_SCOPE_OR_CANCELLED with zero verified findings, resources removed and next start HTTP 403. Actual platform browser test passed in 1.2 minutes, including PNG viewing/export/sign-out. Static browser regression passed (1 test/5.7s). M3 actual repeated reproduction/replay/control/cancellation passed again on source 0c902b9e7db2b32cefd0266a56854136e780202c. Reports are benchmarks/results/web-2026-12-25.json, web-scope-expiry-2026-12-25.json and runtime-compatibility-2026-12-25.json.

M4 scope is owned fixtures only. It does not complete general live URL onboarding, hardened hostile-page execution, adaptive feedback-driven agents or enterprise quotas. M5-M7 remain NOT_STARTED. Newest source/CI checkpoint follows this update; no final-platform claim.

## M5 local preparation and current blocker

M4 checkpoint `6e78b3e` is pushed. M5 is now in progress; the preceding NOT_STARTED sentence describes the M4 handoff, not current status. Added bounded JaCoCo XML, PIT XML and k6 JSON measurement parsing with explicit unknown denominators, preserved mutation statuses, strict sample-count validation and disabled external XML resolution. This is internal preparation only: no API advertises advanced QA and no synthetic unit data is exposed as a scan result.

Validation: Java 23 `javac` compilation of the parser and its test exited 0. Cached JUnit Platform 1.12.2/Jupiter 5.12.2 launcher executed all four focused tests, exit 0, zero skipped/failed. Local evidence: `.tools/m5-parser-junit.log`; temporary launcher/classpath/classes stay ignored. An initial launcher selected a mismatched cached version and failed discovery; selecting the matching 1.12.2 resolved this. Offline Maven exited 1 before compilation because its default cache lock location outside the workspace is not writable in this sandbox; the focused run is not a replacement for full Maven verification.

Automatic approval review rejected the attempted OpenTelemetry SDK inspection download and pinned k6/Toxiproxy Docker pulls before execution because the session reached its usage limit (service indicated retry at 4:00 AM). This was a review-service failure, not an unsafe-action finding. These operations have not been retried through another mechanism. Required downloads and Docker-backed M5 acceptance remain blocked until approval service capacity is restored. No fixture code was executed on the host. M5 has not passed its gate; M6/M7 remain NOT_STARTED.

Next ordered slices and gates:

1. Inspect the actual pinned SDK/tool interfaces and image binaries after approvals recover; record versions/digests and build owned QA images only inside Docker.
2. Implement explicit opt-in QA execution scope, immutable image/source/tool provenance, migration with recovery notes, bounded activities and cleanup. Preserve static/runtime/web profile isolation and prior regression behavior.
3. Measure bounded concurrent reservations against an explicit invariant; execute pinned k6 against only the isolated owned fixture with declared load and latency objectives. Persist actual samples, thresholds and limitations.
4. Inject and remove bounded latency through the private Toxiproxy fixture network; verify timeout observation, recovery, cancellation and resource cleanup without contacting third-party targets.
5. Collect actual scoped JaCoCo counters, PIT outcomes and bounded correlated OpenTelemetry spans. Persist real artifacts with tenant scope and hashes; preserve missing evidence and surviving mutants as gaps, not verified bugs.
6. Run repeatability, clean controls, negative scope/tenant/cancellation tests, prior M3/M4 compatibility, full backend/frontend checks and actual UI acceptance. Update reproducible benchmark reports before declaring M5 VERIFIED or beginning M6.

## M5 resumed implementation

The owner requested retry; approval review recovered. Pinned k6 and Toxiproxy pulls and the OpenTelemetry SDK download exited 0. Actual installed versions are k6 2.4.0/Toxiproxy 2.13.0; SDK interfaces inspected from the 1.49.0 jar. The earlier approval usage-limit paragraph is historical and no longer a current blocker.

Implemented a separate `qa_booking` owned fixture, Docker-only Java 23 build/JUnit/PIT, explicit TRUSTED_QA grants, pinned source/image/proxy identity, Temporal two-attempt workflow, shared bounded runtime worker, cancellation/expiry checks, cleanup, source-oracle hash validation, measured report normalization, tenant-scoped integrity-checked raw JSON artifacts, replay plan, actual coverage API and frontend measurements/download. V15 expands allowlists with recovery notes; ADR 0009 records scope and limits. Existing runtime/web fixture snapshots remain separate.

Actual evidence so far:

- `scripts/verify.ps1`: exit 0; 54 backend test invocations (44 control-api, 1 domain, 4 gateway, 5 intelligence), no failures/errors/skips; inherited foundation methods repeat. Frontend typecheck and production build exit 0. Log `.tools/m5-full-verify.log`. Final added browser-test typecheck exit 0, `.tools/m5-final-typecheck.log`.
- `scripts/test-qa-fixture.ps1`: exit 0, two fresh isolated Docker experiments. Four focused parser tests plus explicit actual-report acceptance and QA policy test: exit 0, six tests, zero skipped/failed. Log `.tools/m5-measured-acceptance.log`. Inconsistent verdict/scope reports are rejected.
- `scripts/test-qa-scan.ps1`: exit 0. Scans `8611972e-90bc-42ab-8c0b-7fdddf708adf` and `e5b41b84-2658-4f98-891f-0d093975336b` completed with two fresh QA attempts each and matching replay plans. Each experiment measured 10 accepted/10 rejected concurrent reservations and zero remaining seats; invalid quantities rejected; injected latency caused the client timeout and recovery preserved state. Four load samples observed 50/50/51/50 requests, p95 6.04/4.62/5.93/4.60 ms against the declared synthetic 1000 ms objective. Recovery 6.27–10.71 ms. Each reported 8/8 ledger lines, 6/6 branches, 10 killed/10 generated PIT mutations and 34 correlated explicit client spans. These tiny fixture results do not establish enterprise performance or broad detection quality.
- Running cancellation scan `f1a01e2b-b03c-47fd-a37c-bbf6368fc867`: CANCELLED with resources removed. Narrow profile escalation denied 403, unknown URL field denied 400, actual raw-artifact hashes matched. Non-root/read-only/no-binds/no-published-ports/no-app-credentials/internal-network/resource-bound samples are recorded.
- Active expiry using `scripts/test-web-scope-expiry.ps1 -Profile TRUSTED_QA`: exit 0. Scan `675b17e8-31fd-428f-9ee9-8740945731e7` PARTIAL with scope denial, resources removed, zero verified findings, next start 403. Database guard permits only synthetic `reverse_ai_e2e`.
- Actual static browser regression: exit 0, one test/5.9s. New actual QA browser acceptance: exit 0, one test/55.2s, both measurement tables, actual evidence/export downloads and logout cleanup. Logs `.tools/m5-static-browser.log`, `.tools/m5-qa-browser.log`. Public bounded summary derives from actual reports: `benchmarks/results/qa-2026-12-25.json`.

## M5 verified checkpoint

All scoped M5 gates above passed. M3 compatibility exited 0: fresh repeated reproduction/control scans `3ffe5d62-3ac5-41d0-849d-838b2154d274` and `1f43057f-ed59-418a-9968-bb96b8f4c6fe`, regression replay and running cancellation/cleanup. M4 compatibility exited 0: scans `fa26f9e5-efe5-4201-919d-ef3a5a555ca6` and `b07e9888-7940-4a90-9fd8-b6668acc4523`, actual seven-step browser/axe/schema/offline-advisory/passive checks, replay and cancellation scan `16ba0877-e11b-43bc-a81f-0c50d16f788d` cleaned. The public QA report includes these compatibility IDs and immutable provenance.

Review found the initial UI download reformatted JSON and therefore changed its bytes relative to the displayed stored-artifact hash. Corrected to download the original bytes and verify SHA-256 before saving. Final frontend typecheck/build exited 0; actual QA browser acceptance passed again, one test/49.8s, including an independent downloaded-byte/hash assertion. Log `.tools/m5-qa-browser.log`. The earlier 55.2s UI run predates this integrity fix and is not the final gate. No backend code changed after full Maven verification. Source secret-pattern/ignored-path checks passed; private configuration/raw runtime outputs remain ignored.

M5 is VERIFIED only for the explicit owned-fixture gate in ADR 0009. M6/M7 and broader adaptive feedback, general target onboarding, full distributed tracing and hardened arbitrary-code execution remain unfinished. This is not the final enterprise platform.
