CREATE INDEX scans_active_deadline ON scans(deadline_at,id) WHERE status NOT IN ('COMPLETED','PARTIAL','FAILED','CANCELLED');
CREATE INDEX dispatch_tenant_state ON scan_dispatch_outbox(tenant_id,state);
ALTER TABLE evidence_artifacts ALTER COLUMN data DROP NOT NULL;
ALTER TABLE evidence_artifacts ADD COLUMN storage_id varchar(100) NOT NULL DEFAULT 'DATABASE';
ALTER TABLE evidence_artifacts ADD COLUMN storage_key varchar(160);
ALTER TABLE evidence_artifacts ADD COLUMN external_size integer;
ALTER TABLE evidence_artifacts ADD COLUMN byte_size integer GENERATED ALWAYS AS (coalesce(octet_length(data),external_size)) STORED;
ALTER TABLE evidence_artifacts ADD CONSTRAINT artifact_storage_shape CHECK(
 (storage_id='DATABASE' AND data IS NOT NULL AND storage_key IS NULL AND external_size IS NULL)
 OR (storage_id LIKE 'FILESYSTEM:%' AND data IS NULL AND storage_key IS NOT NULL AND external_size BETWEEN 1 AND 1048576));
CREATE TABLE artifact_write_intents (
 tenant_id uuid NOT NULL REFERENCES tenants(id),
 scan_id uuid NOT NULL,
 artifact_id uuid PRIMARY KEY,
 storage_id varchar(100) NOT NULL,
 storage_key varchar(160) NOT NULL,
 state varchar(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','COMMITTED')),
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX artifact_intents_scope ON artifact_write_intents(tenant_id,scan_id);
CREATE TABLE scan_deletions (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL REFERENCES tenants(id),
 scan_id uuid NOT NULL,
 storage_ids jsonb NOT NULL,
 state varchar(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','COMPLETED')),
 attempts integer NOT NULL DEFAULT 0,
 error_code varchar(50),
 created_at timestamptz NOT NULL DEFAULT now(),
 completed_at timestamptz,
 UNIQUE(tenant_id,scan_id)
);
CREATE TABLE retention_workflows (
 job_id uuid NOT NULL REFERENCES scan_deletions(id) ON DELETE CASCADE,
 workflow_id varchar(100) NOT NULL,
 state varchar(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','COMPLETED')),
 PRIMARY KEY(job_id,workflow_id)
);
INSERT INTO scan_dispatch_outbox(tenant_id,scan_id,state,delivered_at)
 SELECT tenant_id,id,'SENT',created_at FROM scans WHERE status NOT IN ('QUEUED','CANCEL_REQUESTED') ON CONFLICT DO NOTHING;
-- Retention tombstones/write journals intentionally do not reference scans: they must survive
-- snapshot deletion and an outer metadata-transaction rollback. Only derived evidence is purged.
-- Recovery: restore the original filesystem root identity before retrying pending deletion.
-- Never label deletion complete while an external storage identity is unavailable.
