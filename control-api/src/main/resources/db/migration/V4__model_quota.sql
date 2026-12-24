CREATE TABLE model_quota (
 provider varchar(20) NOT NULL CHECK(provider IN ('gemini','groq')),
 bucket_kind varchar(10) NOT NULL CHECK(bucket_kind IN ('minute','day')),
 bucket_start timestamptz NOT NULL,
 requests bigint NOT NULL CHECK(requests>=0),
 tokens bigint NOT NULL CHECK(tokens>=0),
 PRIMARY KEY(provider,bucket_kind,bucket_start)
);
