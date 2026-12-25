# M7 release plan and external gate

The owner confirmed that no hardened worker or independent security review is available. The current Docker Desktop registers runc/NVIDIA runtimes, not gVisor. A restricted non-root Docker fixture is not a substitute for hardened arbitrary-code isolation. Arbitrary customer builds, generated code and generic live application testing must remain disabled. Do not label the enterprise release VERIFIED until its actual external gates pass.

The local controls below are implemented. Actual acceptance status is recorded in [the implementation ledger](IMPLEMENTATION_STATUS.md); this list is not an enterprise release certification:

1. Tenant-fair durable dispatch with an atomic scan-start outbox, bounded admission, persisted leases and stable Temporal workflow IDs. Test lost acknowledgement, duplicate delivery, competing tenants and service outage recovery against PostgreSQL/Temporal.
2. Enforced admission-to-execution deadlines, grant revocation, authenticated audit records and clear blocked capabilities. Deadline/cancellation must stop work and retain cleanup/recovery state; no fabricated successful terminal state.
3. Terminal-scan retention with tenant/RBAC/CSRF checks and active-investigation protection; remove files/chunks/vectors/graph/cache/observations/artifacts while keeping a content-free deletion audit. Storage deletion must be durable and checked before claiming completion.
4. A tested artifact storage adapter outside the relational DB, preserving tenant namespaces, byte limits, integrity, crash recovery and deletion semantics. Keep the lightweight local default; external managed object storage requires real credentials/acceptance before claiming integration.
5. Reproducible guarded synthetic backup/restore and recovery drills, actual resource/quota checks, final backend/integration/E2E/security regressions, verified GitHub CI and reproducible evidence. Never delete unrelated databases, containers, volumes or user source.

External release prerequisites still required:

- A separate authorized Linux execution host/VM with tested gVisor or Firecracker, isolated from control-plane credentials and data; deny-default egress, ephemeral per-run storage, read-only pinned images, non-root identity, PID/CPU/memory/disk/time ceilings and brokered dependencies.
- Independent review of the actual deployed worker/kernel/runtime/image/network configuration and attempted isolation failures. The implementation author and an automated regression suite cannot issue an independent certification of their own work.
- Deployment-specific TLS/identity/secret management, separate least-privilege application/migration DB roles, managed artifact storage and backup/restore acceptance. A localhost Basic-auth development profile is not a production identity deployment.

For a first deployment, provision a disposable Linux VM dedicated to execution, install a supported container runtime and the chosen hardened isolation runtime from their official instructions, then arrange an independent review before connecting private customer workloads. Record host/runtime/kernel/image versions, network policy, test evidence, reviewers, scope and unresolved risks. Merely installing a runtime or adding a Docker flag does not pass the gate. These steps remain an external prerequisite, not something the current application silently enables.
