ALTER TABLE projects ADD COLUMN idempotency_key varchar(120);
CREATE UNIQUE INDEX projects_idempotency ON projects(tenant_id,idempotency_key) WHERE idempotency_key IS NOT NULL;
