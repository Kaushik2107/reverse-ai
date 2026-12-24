CREATE TABLE agent_plans (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 provider varchar(20) NOT NULL,
 model varchar(120) NOT NULL,
 plan jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,id)
);
