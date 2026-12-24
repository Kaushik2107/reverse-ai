ALTER TABLE scope_grants DROP CONSTRAINT scope_grants_execution_profile_check;
ALTER TABLE scope_grants ADD CONSTRAINT scope_grants_execution_profile_check CHECK(execution_profile IN ('STATIC_ONLY','TRUSTED_FIXTURE','TRUSTED_WEB'));
ALTER TABLE runtime_attempts DROP CONSTRAINT runtime_attempts_attempt_check;
ALTER TABLE runtime_attempts ADD CONSTRAINT runtime_attempts_attempt_check CHECK(attempt IN ('REPRODUCE_1','REPRODUCE_2','CLEAN_CONTROL','WEB_1','WEB_2','WEB_CONTROL','SCHEMA_1','SCHEMA_2','SCHEMA_CONTROL','DEPENDENCIES'));
CREATE TABLE evidence_artifacts (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 mime varchar(40) NOT NULL CHECK(mime IN ('image/png','application/json')),
 content_hash varchar(64) NOT NULL,
 data bytea NOT NULL CHECK(octet_length(data)<=1048576),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,scan_id,content_hash)
);
