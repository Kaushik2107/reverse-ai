CREATE TABLE model_provider_state (
 provider varchar(20) PRIMARY KEY CHECK(provider IN ('gemini','groq')),
 unavailable_until timestamptz NOT NULL,
 error_code varchar(40) NOT NULL
);
