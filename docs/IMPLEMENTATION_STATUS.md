# Implementation status

Active at the owner's request. Java 23 is authorized by ADR 0002. This is not a final platform or enterprise-readiness claim.

| Milestone | Status | Gate evidence and limits |
|---|---|---|
| M0 foundation | VERIFIED | Local Maven/Next builds, fresh migrations, auth/CSRF/tenancy and loopback PostgreSQL/Temporal. GitHub backend/frontend jobs passed on 52f3bff (run 51636935881); newest checkpoint CI pending. |
| M1 static slice | VERIFIED | Pinned Git AST analysis; four seeded snapshots and four clean controls; cancellation, expiry, idempotency, replay, actual worker restart recovery; real browser export and API contracts. Two literal-rule families only (ADR 0004). |
| M2 initial intelligence | VERIFIED | Actual BGE-M3/native pgvector/FTS/graph; exact-symbol/span Recall@5 12/12; vector and graph ablations; real consented hybrid-grounded Gemini plan and two Temporal tasks; policy/quota/deadline/tenant/snapshot tests. Scope is a bounded initial typed DAG, not the full adaptive-agent vision. |
| M3 trusted runtime | VERIFIED | Actual container-only Spring/REST Assured runs: two reproductions, clean control, matching regression replay, policy denial, idempotency, cancellation/cleanup, boundary samples and real browser export. Only bundled pinned owned fixture (ADR 0007). |
| M4 initial owned web QA | VERIFIED | Real Playwright/axe, JSON schema, offline SBOM/advisory checks, two fresh runs/control and replay, authenticated PNG artifacts, passive URL/redirect/browser denial, active scope expiry and cancellation/cleanup. General live URLs remain unsupported (ADR 0008). |
| M5 concurrency/resilience | NOT_STARTED | Measured concurrency, load, fault recovery, JaCoCo/PIT and traces remain. |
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

Static rules cover integral literal zero divisor and negative literal array size; graph FILE/SYMBOL/DEFINES only. No arbitrary Git URL/live fetching or arbitrary target execution. Initial agent planning is one evidence-bound DAG with at most eight nodes/two concurrent ready tasks; executable capabilities are read-only lexical retrieval and independent pinned-source static reinspection. Full feedback-driven adaptive waves/risk calibration and broader graph semantics remain unfinished platform scope, not claimed by this initial M2 gate. Bundled trusted-fixture runtime is conditionally available after M3; browser-analysis, dependency, performance, resilience, expanded languages, enterprise scaling and hardened arbitrary-code execution remain unavailable.

Follow docs/DEVELOPMENT.md and ADRs. Next implementation must satisfy M3's actual isolated fixture gate before moving to M4. Final handoff still requires all claimed tests/security/benchmarks and outstanding M3-M7 gates. GitHub checkpoints 32c0b1c and CI fix 52f3bff are pushed; latest M2 checkpoint commit follows this ledger update.


## M3 verified checkpoint

Full Maven verify exited 0 after JSON-based Docker inspection fix: 41 invocations, zero failures/errors/skips. Frontend typecheck/build exited 0. Static browser acceptance passed; dedicated runtime browser acceptance exited 0, one test in 40.2s. scripts/test-runtime-fixture.ps1 exited 0: scans 13bac093-a80b-49db-9c06-7eff940341e6 and 0519ad0c-028b-41e6-8420-ed5a3ec02f15 completed, each with three actual observations; regression hash a0bf2611c3f658172c434157971e25780f9cb659c35b65b457b7453cec69db5e matched. Scan 1d53f26a-38f8-48d1-8741-f96a319bc384 cancelled during actual runtime and resources were verified removed. Report benchmarks/results/runtime-2026-12-25.json and ADR 0007 contain provenance, limits and failed-attempt corrections. Failed runtime/tool attempts remained PARTIAL and were not counted as verification. Default runtime is disabled; no arbitrary repository execution or hardened sandbox claim.

M2 checkpoint 72f9951 is pushed and its GitHub Actions run 51640915487 passed. M3 source checkpoint and newest CI follow this update. Next is M4; M4-M7 remain incomplete. The earlier Remaining scope paragraph predates M3: bundled trusted runtime is now available conditionally, while arbitrary target runtime remains unavailable. Full feedback-driven agents, live/broader QA and enterprise scope remain unfinished.

M4 work started after the verified M3 checkpoint f1d0e2d was pushed. Pinned Playwright 1.66.1/axe integration 4.14.1 browser tool is building inside Docker; scope tests use explicit test-only DNS/transport doubles. Owned fixture browser pages, schema adapter and actual CycloneDX/Trivy dependency scan are being implemented. No M4 result or gate is claimed yet.

## M4 verified checkpoint

Full Maven verify exited 0 with 49 invocations (39 control-api, 1 domain, 4 gateway, 5 intelligence), zero failures/errors/skips. Frontend typecheck/build exited 0. Real owned web scans f86a37a7-c9f1-4399-9be5-ff7de3ba27b7 and 92eb0f23-52d4-4142-96b6-00b8c0d0560d completed with seven actual attempts each and matching regression hashes. Each has five verified contract/rule findings and 28 advisory candidates explicitly SUSPECTED, four scoped artifacts. App/browser/schema/advisory container boundaries sampled; no host binds/ports/application credentials. Cancellation scan 73e52d85-550e-4376-884e-04345a096340 cleaned resources and reached CANCELLED. Scope-expiry scan ad2c4a3a-582e-482d-b880-d48913106ac2 reached PARTIAL/WEB_SCOPE_OR_CANCELLED with zero verified findings, resources removed and next start HTTP 403. Actual platform browser test passed in 1.2 minutes, including PNG viewing/export/sign-out. Static browser regression passed (1 test/5.7s). M3 actual repeated reproduction/replay/control/cancellation passed again on source 0c902b9e7db2b32cefd0266a56854136e780202c. Reports are benchmarks/results/web-2026-12-25.json, web-scope-expiry-2026-12-25.json and runtime-compatibility-2026-12-25.json.

M4 scope is owned fixtures only. It does not complete general live URL onboarding, hardened hostile-page execution, adaptive feedback-driven agents or enterprise quotas. M5-M7 remain NOT_STARTED. Newest source/CI checkpoint follows this update; no final-platform claim.
