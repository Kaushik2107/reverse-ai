CREATE TABLE tenants (
 id uuid PRIMARY KEY,
 name varchar(120) NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE users (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL REFERENCES tenants(id),
 username varchar(120) NOT NULL UNIQUE,
 password_hash varchar(255) NOT NULL,
 role varchar(20) NOT NULL CHECK (role IN ('ADMIN','READER')),
 enabled boolean NOT NULL DEFAULT true,
 UNIQUE (tenant_id,id)
);
CREATE TABLE projects (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL REFERENCES tenants(id),
 name varchar(120) NOT NULL,
 mode varchar(20) NOT NULL CHECK (mode IN ('REPOSITORY','LIVE','BOTH')),
 model_data_consent varchar(20) NOT NULL CHECK (model_data_consent IN ('LOCAL_ONLY','EXTERNAL_ALLOWED')),
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE (tenant_id,id)
);
CREATE INDEX projects_tenant_created ON projects(tenant_id,created_at,id);
CREATE TABLE scope_grants (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 project_id uuid NOT NULL,
 proof_reference varchar(500) NOT NULL,
 state varchar(20) NOT NULL CHECK (state IN ('REQUESTED','APPROVED','REVOKED')),
 expires_at timestamptz NOT NULL,
 FOREIGN KEY (tenant_id,project_id) REFERENCES projects(tenant_id,id),
 UNIQUE (tenant_id,id)
);
