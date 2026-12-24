CREATE TABLE source_analysis_cache (
 tenant_id uuid NOT NULL,
 project_id uuid NOT NULL,
 object_id char(40) NOT NULL,
 extension varchar(20) NOT NULL,
 parser_version varchar(160) NOT NULL,
 evidence jsonb NOT NULL,
 updated_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,project_id,object_id,extension,parser_version),
 FOREIGN KEY(tenant_id,project_id) REFERENCES projects(tenant_id,id)
);
CREATE TABLE scan_index_state (
 tenant_id uuid NOT NULL,
 scan_id uuid PRIMARY KEY,
 base_scan_id uuid,
 analyzed_files integer NOT NULL DEFAULT 0,
 reused_files integer NOT NULL DEFAULT 0,
 persisted_files integer NOT NULL DEFAULT 0,
 total_files integer NOT NULL DEFAULT 0,
 completed boolean NOT NULL DEFAULT false,
 metrics jsonb NOT NULL DEFAULT '{}',
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 FOREIGN KEY(tenant_id,base_scan_id) REFERENCES scans(tenant_id,id)
);
ALTER TABLE code_graph_edges DROP CONSTRAINT code_graph_edges_kind_check;
ALTER TABLE code_graph_edges ADD CONSTRAINT code_graph_edges_kind_check CHECK(kind IN ('DEFINES','DEPENDS_ON'));
CREATE INDEX source_cache_project_updated ON source_analysis_cache(tenant_id,project_id,updated_at DESC);
-- Recovery: disable admission and finish/cancel indexing. Existing snapshot evidence is immutable.
-- Do not drop cache/state or narrow edge constraints while retained snapshots depend on them.
