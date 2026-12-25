# ReVerse AI | Codex engineering blueprint

See [development setup](docs/DEVELOPMENT.md) and [verified progress and remaining gates](docs/IMPLEMENTATION_STATUS.md). Java 23 is selected by the owner. Initial static, local hybrid retrieval, bundled trusted-runtime, owned web-QA, owned concurrency/load/recovery and static JS/TS/Python/incremental-index slices are verified. Synthetic source indexing was measured through 50k files. M7 local dispatch, deadlines, history, revocation, audit, artifact storage and evidence purge passed local acceptance. Fresh cloud AI acceptance is blocked by provider/quota availability. The [enterprise release prerequisites](docs/M7_RELEASE_PLAN.md) remain unmet; this is a functional local platform with explicitly bounded support.

**Autonomous software reverse engineering, testing and verified defect investigation**  
Owner: Kaushik Parmar · Blueprint v1.0 · 24 December 2026

This is a build specification, not the implemented application. The architecture targets large repositories, web applications and microservices; actual support and scale must be demonstrated with benchmarks.

## Start here
1. Create or open an empty development repository for ReVerse AI. Extract this folder into its root (or copy the contents into the root). The root AGENTS.md must remain visible to Codex.
2. Open the repository in Codex. Paste the complete contents of 00_MASTER_PROMPT.md (or the short kickoff instruction below).
3. Give Codex workspace access, Git, a Java 21 JDK, Maven wrapper/build tools, supported Node LTS and Docker/Compose if using the local runtime. Provide API keys **through environment variables or your secret manager only**, never commit them or paste them into prompts.
4. Ask Codex to complete milestone M0/M1 first, run the gates, and report the evidence before proceeding. Continue one milestone at a time.
5. Test only applications you own or are explicitly authorized to test. Begin with the bundled synthetic fixture apps that Codex must build.

### Short kickoff prompt
> Read AGENTS.md, 00_MASTER_PROMPT.md and all numbered specifications in this repository, including the authoritative diagram. Implement ReVerse AI incrementally in this workspace. Begin with M0 and M1, create a progress ledger and execute the acceptance tests. Do not fabricate results, skip failed gates or enable unsafe execution. Explain actual commands, output and blockers. Continue the next milestone only after the current gate passes.

## Document map
- 00_MASTER_PROMPT.md — implementation contract and success criteria.
- AGENTS.md — persistent repository instructions.
- 01_PRODUCT_REQUIREMENTS.md — scope, modes, features, limitations.
- 02_SYSTEM_ARCHITECTURE.md — services, execution/data flows, scaling.
- 03_ARCHITECTURE_DIAGRAM.png — authoritative block diagram; editable Mermaid, SVG and alternative DOT sources in this folder.
- 04_ARCHITECTURE_DIAGRAM.mmd — editable Mermaid source.
- 05_TECHNOLOGY_STACK.md — purpose and selection of dependencies.
- 06_AGENT_ARCHITECTURE.md — dynamic planning, tasks, verification.
- 07_RAG_ARCHITECTURE.md — indexing, retrieval, graph and evaluation.
- 08_DATABASE_SCHEMA.md — persistence contracts and tenancy.
- 09_API_CONTRACTS.md — resources, status, error and event contracts.
- 10_TESTING_ENGINE.md — deterministic adapters, test strategies, finding validation.
- 11_SECURITY_AND_SANDBOX.md — mandatory gates and threat model.
- 12_FRONTEND_SPECIFICATION.md — UI, flows, accessibility.
- 13_IMPLEMENTATION_ROADMAP.md — milestones, dependency order.
- 14_ACCEPTANCE_CRITERIA.md — definition of done.
- 15_BENCHMARK_SPECIFICATION.md — reproducible seeded and clean applications.
- 16_DEPLOYMENT_GUIDE.md — local-first and hardened production profile.
- 17_ENVIRONMENT_TEMPLATE.env — configuration template; copy to .env; never commit actual secrets.
- diagrams/ORIGINAL_CONCEPT.png — earlier visual concept, for inspiration only; numbered specs and authoritative diagram supersede any conflicts.

### What to provide for future analysis
The ReVerse AI development repository is permanent. Each target repository is an immutable commit snapshot in an isolated temporary workspace, not pushed to the development repository. Private repo access uses revocable read-only credentials. A live app target requires verified ownership or explicit authorization and an approved testing scope. Optional test credentials, sandbox fixtures and API specs improve coverage. Do not submit real customer records or production secrets.

The initial profile prioritizes Java/Spring Boot source analysis and REST testing against a controlled fixture. JavaScript, Python, browser workflows, chaos testing and further language plugins follow gated milestones. No configuration claims universal bug detection.
