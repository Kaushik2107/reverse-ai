ALTER TABLE scans ADD COLUMN configuration jsonb NOT NULL DEFAULT '{"profile":"STATIC_ONLY","adapter":"reverse-java-ast/1","parser":"javaparser-3.29.0-java21-mask-v1","maxFiles":10000,"maxRepositoryBytes":268435456,"maxFileBytes":2097152,"maxActivitySeconds":180,"maxAttempts":2}';
ALTER TABLE scans ADD COLUMN configuration_fingerprint varchar(64);
