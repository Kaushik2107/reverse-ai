# Temporal history fixture

agent-pre-budget-history.json was exported from the real completed synthetic Gemini/Temporal plan e247e8d0-809d-4d61-bbc4-48f1d46abe7f on the local development server, before task-wall-budget-v1 was introduced. Worker identity metadata was normalized to synthetic-worker. It contains synthetic plan/activity data, no customer source or provider credentials. This is a replay regression artifact, not a production fallback or simulated agent result.

Export command: docker compose exec -T temporal temporal workflow show --workflow-id plan-e247e8d0-809d-4d61-bbc4-48f1d46abe7f --output json
