ALTER TABLE scan_deletions ADD COLUMN project_id uuid;
ALTER TABLE scan_deletions ADD COLUMN request_key_hash varchar(64);
ALTER TABLE scan_deletions ADD CONSTRAINT deletion_project_scope FOREIGN KEY(tenant_id,project_id) REFERENCES projects(tenant_id,id);
CREATE UNIQUE INDEX deletion_request_receipt ON scan_deletions(tenant_id,project_id,request_key_hash) WHERE request_key_hash IS NOT NULL;
-- Content-free receipts prevent a delayed retry of an old admission key from executing again
-- after evidence purge. Existing pre-receipt development tombstones remain explicitly nullable.
