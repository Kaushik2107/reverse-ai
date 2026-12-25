ALTER TABLE tenants ADD COLUMN max_active_scans integer NOT NULL DEFAULT 2 CHECK(max_active_scans BETWEEN 1 AND 2);
ALTER TABLE scans ADD COLUMN deadline_at timestamptz NOT NULL DEFAULT (now()+interval '15 minutes');
CREATE TABLE tenant_dispatch_state (
 tenant_id uuid PRIMARY KEY REFERENCES tenants(id),
 last_dispatch_at timestamptz NOT NULL DEFAULT 'epoch'
);
CREATE TABLE scan_dispatch_outbox (
 tenant_id uuid NOT NULL,
 scan_id uuid PRIMARY KEY,
 state varchar(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','DISPATCHING','SENT')),
 attempts integer NOT NULL DEFAULT 0 CHECK(attempts>=0),
 lease_until timestamptz,
 next_attempt_at timestamptz NOT NULL DEFAULT now(),
 delivered_at timestamptz,
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id)
);
CREATE INDEX dispatch_due ON scan_dispatch_outbox(next_attempt_at,scan_id) WHERE state<>'SENT';
CREATE TABLE security_audit (
 sequence bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 tenant_id uuid NOT NULL REFERENCES tenants(id),
 actor_hash varchar(64) NOT NULL,
 action varchar(40) NOT NULL,
 resource_id uuid NOT NULL,
 metadata jsonb NOT NULL DEFAULT '{}',
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_tenant_cursor ON security_audit(tenant_id,sequence);
INSERT INTO scan_dispatch_outbox(tenant_id,scan_id) SELECT tenant_id,id FROM scans WHERE status IN ('QUEUED','CANCEL_REQUESTED');
-- Recovery: retain the outbox and stable Temporal workflow IDs. Expired DISPATCHING leases
-- may be retried safely; already-started workflows are acknowledgements, never new executions.
-- Pause admission/dispatch before rollback; do not delete pending intents or audit records.
