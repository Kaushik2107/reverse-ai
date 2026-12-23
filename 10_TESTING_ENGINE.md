# Testing engine
The LLM plans experiments; deterministic adapters execute them. Use typed capability manifests with ID, version, input schema, supported languages/modes, prerequisites, sandbox class, permitted effects, resources, output schema, parser and cleanup. Never accept raw shell command from model. Adapters build arguments from validated enums and bounded parameters. Pin tool versions/image digests; store exact version and plan hash in evidence.
## Capabilities by milestone
| ID family | Tool/strategy | Output/oracle |
|---|---|---|
| repo.inventory | Git, AST/manifests | observed files/metadata; no defects from guesses |
| java.static | SpotBugs or supported Semgrep rules on source/compiled classes only in allowed runtime | validated rule + source evidence |
| repo.dependencies | manifests/Trivy | exact package/version and advisory provenance, reachability separate |
| api.contract | REST Assured/Schemathesis | allowed fixture endpoints, expected schema/status, business oracle |
| java.property | jqwik/JUnit | declared invariant and minimized failing inputs |
| java.coverage | JaCoCo | measured lines/branches, instrumented run only |
| ui.workflow | Playwright | user-visible states, navigation and test fixture contracts |
| ui.accessibility | axe-core | rule evidence/screenshot/DOM ref |
| regression | replay persisted controlled test | matching observed failure or recovery with exact preconditions |
| java.mutation | PIT | killed/survived applicable mutations, not classified as real defects |
| concurrency | bounded concurrent fixture execution | invariant under approved synthetic parallel requests; repeatability |
| performance | k6 approved sandbox | measured latency/throughput vs configured target, not arbitrary threshold |
| resilience | Testcontainers/Toxiproxy controlled fixture | documented recovery/invariants under permitted controlled fault |
| security.passive | scoped static/config analysis, opt-in passive browser proxy | tool findings tagged suspected until validated; no arbitrary active probing |
## Planning and test oracles
Discover existing tests/docs/API schemas/constraints and state graph. Generate candidates based on missing scenarios, boundaries, invalid transitions within synthetic sandbox, change impact and common invariants. Risk priorities are estimates. Oracle precedence: documented contract, explicit user accepted business rule, known invariant, observed consistency/differential, inferred hypothesis. Inferred behavior alone cannot prove defect. 
Plan stores prerequisites, setup, allowed target, steps as typed operations, assertion, cleanup, seed, budgets and oracle references. Prefer safe deterministic assertions. Model-generated runnable test source is untrusted artifact; validate and execute only in proper sandbox. 
## Verification procedure
1. Normalize findings, deduplicate by commit/scope + rule + relevant symbol/endpoint + evidence fingerprint.
2. Record observation/expected, evidence IDs, oracle quality. Preserve actual output separate from AI summary.
3. For runtime findings reproduce from clean fixture at least twice when possible; record attempts and outcome. Classify flaky/inconclusive when inconsistent. Deterministic static findings verify rule and source evidence; no runtime claim.
4. Minimize reproducer only within bounded authorized fixture; save seed/tool versions/config and assertions. Regenerate regression in supported framework and actually replay, or mark unavailable.
5. Severity depends on demonstrated impact and scope, not model confidence. Root cause is a hypothesis until linked by evidence or controlled fix validation. No automatic source patch.
## Coverage
Calculate instrumented code coverage only with actual collector and defined scope; discovered methods/endpoints/UI states coverage is separate (tested/known applicable). For behavioral coverage count explicit model transitions executed, not all possible transitions. Record unsupported, blocked, skipped, not run, passed, failed, inconclusive. No blended percentage. 
## Negative cases
Missing build, missing credentials, offline provider, timeout, tool crash, nonzero exit, empty artifact, flaky reproduction, policy refusal all yield typed outcomes; distinguish tool failure from target defect. 
