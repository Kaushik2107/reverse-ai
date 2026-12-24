ALTER TABLE agent_plans ADD COLUMN grounding_metadata jsonb NOT NULL DEFAULT '{}'::jsonb;
