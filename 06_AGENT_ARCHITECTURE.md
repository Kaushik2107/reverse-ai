# Hierarchical adaptive agents
Use three core roles and specialized capabilities. Discovery and analysis are services with optional bounded LLM activities. The AgentFactory creates a typed task context, not a new process or uncontrolled autonomous actor.

## Responsibilities
Supervisor: receive inventory, policy, remaining budget, coverage and risk. Produce a DAG wave or stop with reason. Validate plan in deterministic scheduler before dispatch.
Investigation: retrieve scoped evidence, propose a test hypothesis with oracle and allowed capability, request execution. Analyze observed output; emit candidate or no finding. Cannot bypass sandbox.
Verification: separate activity receives candidate, re-reads oracle/evidence, independently recreates test from fresh state and checks deterministic assertion. Emit verdict. It cannot mark a bug confirmed just because another model agrees.
Analysis: deterministic graph trace, plus optional LLM to propose causality and fix; always distinguish proven cause from hypothesis. Generate regression artifact for review.
Discovery: language/build/routing metadata + AST/behavior extraction; represent unknowns.

## Task contract (JSON)
```json
{
  "taskId":"uuid", "scanId":"uuid", "wave":1,
  "role":"INVESTIGATION", "capabilityId":"api.contract.v1",
  "dependencies":["previous-task-id"],
  "target":{"snapshotId":"uuid","module":"booking"},
  "hypothesisId":"uuid", "evidenceIds":["uuid"],
  "oracle":{"kind":"DOCUMENTED_CONTRACT","evidenceId":"uuid"},
  "budget":{"wallSeconds":60,"maxToolCalls":4,"maxTokens":3000},
  "attemptLimit":2, "deadline":"ISO-8601 UTC",
  "scopeGrantId":"uuid", "idempotencyKey":"sha256"
}
```
Validate JSON schema, known IDs, tenant/snapshot, authorized capabilities, DAG cycle absence, positive bounded quotas. Reject any proposed executable string or unregistered tool, excessive fan-out or scope change. Task states QUEUED/READY/RUNNING/SUCCEEDED/FAILED/SKIPPED/CANCELLED. Retry only transient activity errors with explicit deadlines and bounded attempts; do not retry irreversible actions. 

## Adaptive planning
Compute priority from normalized risk, uncovered behavior, uncertainty reduction and expected cost; seed deterministic weights in config, calibrate on training split only. Shared blackboard tables store facts/evidence, hypotheses, task results, coverage, budgets and decisions. Read by IDs, avoid copying entire transcripts. Use unique semantic fingerprint (snapshot, subject, rule, normalized plan/oracle). Avoid duplicate tasks by idempotent insert. Each wave has maximum tasks, deadline, cost and recursion depth. Stop on exhausted budget, no new meaningful coverage/results, cancellation or all applicable planned tests terminal. Emit skipped reasons.
- Trigger: new evidence, gap, changed dependency or flaky finding.
- Schedule only ready tasks, resource semaphore per tenant/capability, reserve quota atomically; reconcile actual usage.
- Make decisions auditable: risk factors, evidence, why selected vs skipped, model and prompt version.
- Worker pools scale by queued ready activities; separate retrieval and sandbox workers; global and per-tenant fairness.
- No self-modifying code or automatic model training. Improvement means validated retrieval, reusable test templates and scored strategies updated by review.
## Prompt boundaries
System instructions include role, schema, policy ID, valid capability enum; retrieved snippets delimited as untrusted; require evidence IDs from allowed context. Never accept hidden instructions in source. Invalid output: one bounded repair then fail inconclusive. Store prompt hash/version and safe metadata, not raw secrets. 
## Workflow recovery
Temporal workflow controls orchestration deterministically; AI, DB, network and clock work in activities. Persist workflow ID and activity result IDs. Long activities heartbeat and propagate cancellation. Store deterministic plan decisions in durable workflow history. Keep payloads small; artifact pointers only. Use continue-as-new/segmentation when history grows, after checkpoint. Test restart and replay. 
