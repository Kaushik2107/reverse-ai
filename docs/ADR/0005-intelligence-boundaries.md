# ADR 0005: local retrieval and consent-scoped Spring AI planning

Spring AI 1.1.8 is pinned and its concrete adapter builders were inspected before use. Gemini and Groq use their explicit OpenAI-compatible endpoints. Models, credentials, confirmed free-tier selection and account quotas are operator configuration; no implicit model or paid fallback exists. HTTP failures expose only whitelisted status codes, never provider bodies. A real Gemini synthetic connectivity call and schema-validated three-task plan completed successfully. Groq remains unconfigured and unverified.

Source embedding is loopback-only BGE-M3 through Ollama's /api/embed. The service requires the bge-m3:567m tag, records the local model digest, validates exactly 1024 finite nonzero dimensions, and refuses redirects/oversized payloads. Vector migration is opt-in; the static/lexical path does not pretend embeddings exist. Exact scoped vector search plus lexical ranking are fused with reciprocal rank fusion; no unfiltered ANN candidates are returned. Same-tenant content-hash/model-digest reuse avoids embedding unchanged chunks. New snapshots have distinct references; old source is not silently retrieved for a new scan.

Declaration graph nodes/edges are deterministic FILE/SYMBOL/DEFINES only. No resolved CALLS or inferred architecture accuracy is claimed. Each query is bounded by topK and characters with exact commit/scan identity. Literal/comment masking is a limited privacy measure, not a guarantee that arbitrary source contains no secrets. External source context requires explicit EXTERNAL_ALLOWED project consent.

AI plans are strict typed JSON, evidence-bound and acyclic. Two capabilities are currently executable: lexical retrieval and independent pinned-source literal-rule reinspection. Temporal runs ready tasks at most two at a time, with bounded activity retry/timeouts and idempotent results. No model-supplied executable, URL, filename or shell string is invoked. A plan is not a finding; runtime verification is never inferred from model agreement.

Real hybrid retrieval quality, BGE availability and full adaptive multi-wave/coverage evaluation remain gated work. The initial dynamic DAG is one bounded plan, not unbounded autonomous spawning.

Sources: https://docs.spring.io/spring-ai/reference/1.1/api/chat/google-genai-chat.html ; https://ai.google.dev/gemini-api/docs/openai ; https://console.groq.com/docs/openai ; https://ollama.com/library/bge-m3 ; https://github.com/pgvector/pgvector ; https://docs.temporal.io/develop/java/best-practices/testing-suite
