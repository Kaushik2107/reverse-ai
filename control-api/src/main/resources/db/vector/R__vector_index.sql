CREATE EXTENSION IF NOT EXISTS vector;
CREATE TABLE IF NOT EXISTS chunk_vectors (
 tenant_id uuid NOT NULL,
 chunk_id uuid NOT NULL,
 model_digest varchar(120) NOT NULL,
 embedding vector(1024) NOT NULL,
 PRIMARY KEY(tenant_id,chunk_id,model_digest),
 FOREIGN KEY(tenant_id,chunk_id) REFERENCES code_chunks(tenant_id,id)
);
