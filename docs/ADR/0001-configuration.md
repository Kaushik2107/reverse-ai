# ADR 0001: provider and execution defaults

Status: accepted configuration direction; implementation pending.

The user request supersedes the blueprint provider defaults. Use Spring AI with Google Gemini primary and Groq secondary, both explicitly configured for free-tier use. Local BGE-M3 supplies embeddings. No automatic paid-model switching. Exhausted or unknown quota must yield unavailable/deferred work, not hidden fallback. Explicit consent controls external source disclosure. Default model calls disabled until configured and tested.

Credentials belong in ignored private .env only; committed examples contain blank values. API configuration is requested only when real provider integration tests require it.

Retain modular Java 21/Spring Boot, PostgreSQL and Temporal architecture. Do not advance milestones without actual gate evidence. Dependency version selection remains pending official-source compatibility verification; no guessed versions are recorded.

Validation: documentation decision only; no implementation or provider test performed.
