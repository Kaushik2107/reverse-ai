ALTER TABLE scope_grants DROP CONSTRAINT scope_grants_execution_profile_check;
ALTER TABLE scope_grants ADD CONSTRAINT scope_grants_execution_profile_check CHECK(execution_profile IN ('STATIC_ONLY','TRUSTED_FIXTURE','TRUSTED_WEB','TRUSTED_QA'));
ALTER TABLE runtime_attempts DROP CONSTRAINT runtime_attempts_attempt_check;
ALTER TABLE runtime_attempts ADD CONSTRAINT runtime_attempts_attempt_check CHECK(attempt IN ('REPRODUCE_1','REPRODUCE_2','CLEAN_CONTROL','WEB_1','WEB_2','WEB_CONTROL','SCHEMA_1','SCHEMA_2','SCHEMA_CONTROL','DEPENDENCIES','QA_1','QA_2'));
-- No destructive data rewrite. Recovery: disable QA admission; finish/cancel and clean QA workflows.
-- Keep the expanded constraints until QA evidence/grants have been exported and retained or removed
-- under an approved retention policy. Do not narrow constraints while QA rows remain.
