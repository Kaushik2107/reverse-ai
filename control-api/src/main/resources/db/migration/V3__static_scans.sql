ALTER TABLE scope_grants ADD COLUMN fixture varchar(120);
ALTER TABLE scope_grants ADD COLUMN commit_sha char(40);
CREATE TABLE scans (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 project_id uuid NOT NULL,
 scope_grant_id uuid NOT NULL,
 idempotency_key varchar(120) NOT NULL,
 status varchar(30) NOT NULL,
 manifest_hash varchar(64),
 error_code varchar(80),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(tenant_id,project_id) REFERENCES projects(tenant_id,id),
 FOREIGN KEY(tenant_id,scope_grant_id) REFERENCES scope_grants(tenant_id,id),
 UNIQUE(tenant_id,id),
 UNIQUE(tenant_id,project_id,idempotency_key)
);
CREATE TABLE scan_files (
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 path varchar(2048) NOT NULL,
 evidence jsonb NOT NULL,
 PRIMARY KEY(tenant_id,scan_id,path),
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id)
);
CREATE TABLE findings (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 fingerprint varchar(64) NOT NULL,
 evidence jsonb NOT NULL,
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,scan_id,fingerprint)
);
CREATE TABLE scan_events (
 sequence bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 status varchar(30) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,scan_id,status)
);
CREATE INDEX scans_tenant_created ON scans(tenant_id,created_at,id);
CREATE INDEX findings_scan ON findings(tenant_id,scan_id);
