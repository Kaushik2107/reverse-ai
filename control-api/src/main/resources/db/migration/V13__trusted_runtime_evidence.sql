ALTER TABLE scope_grants ADD COLUMN execution_profile varchar(32) NOT NULL DEFAULT 'STATIC_ONLY'
 CHECK(execution_profile IN ('STATIC_ONLY','TRUSTED_FIXTURE'));
CREATE TABLE runtime_attempts (
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 attempt varchar(16) NOT NULL CHECK(attempt IN ('REPRODUCE_1','REPRODUCE_2','CLEAN_CONTROL')),
 observation jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,scan_id,attempt),
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id)
);
CREATE TABLE runtime_regressions (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 plan jsonb NOT NULL,
 plan_hash varchar(64) NOT NULL,
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,scan_id)
);
