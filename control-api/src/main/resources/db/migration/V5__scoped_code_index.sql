CREATE TABLE code_chunks (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 path varchar(2048) NOT NULL,
 symbol text NOT NULL,
 start_line integer NOT NULL CHECK(start_line>0),
 end_line integer NOT NULL CHECK(end_line>=start_line),
 content_hash varchar(64) NOT NULL,
 content text NOT NULL,
 truncated boolean NOT NULL,
 lexical tsvector GENERATED ALWAYS AS (to_tsvector('simple',symbol||' '||content)) STORED,
 FOREIGN KEY(tenant_id,scan_id,path) REFERENCES scan_files(tenant_id,scan_id,path),
 UNIQUE(tenant_id,id),
 UNIQUE(tenant_id,scan_id,path,symbol,start_line)
);
CREATE INDEX code_chunks_scope ON code_chunks(tenant_id,scan_id);
CREATE INDEX code_chunks_lexical ON code_chunks USING gin(lexical);
CREATE TABLE code_graph_nodes (
 id uuid PRIMARY KEY,
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 kind varchar(20) NOT NULL CHECK(kind IN ('FILE','SYMBOL')),
 label text NOT NULL,
 path varchar(2048) NOT NULL,
 start_line integer,
 FOREIGN KEY(tenant_id,scan_id) REFERENCES scans(tenant_id,id),
 UNIQUE(tenant_id,scan_id,id)
);
CREATE TABLE code_graph_edges (
 tenant_id uuid NOT NULL,
 scan_id uuid NOT NULL,
 source_id uuid NOT NULL,
 target_id uuid NOT NULL,
 kind varchar(20) NOT NULL CHECK(kind='DEFINES'),
 PRIMARY KEY(tenant_id,scan_id,source_id,target_id,kind),
 FOREIGN KEY(tenant_id,scan_id,source_id) REFERENCES code_graph_nodes(tenant_id,scan_id,id),
 FOREIGN KEY(tenant_id,scan_id,target_id) REFERENCES code_graph_nodes(tenant_id,scan_id,id)
);
