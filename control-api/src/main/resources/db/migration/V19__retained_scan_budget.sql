ALTER TABLE tenants ADD COLUMN max_retained_scans integer NOT NULL DEFAULT 100 CHECK(max_retained_scans BETWEEN 2 AND 1000);
-- Admission is bounded by active and retained scan counts. Operators may lower this policy;
-- no API caller or model can raise its limit. Purge terminal evidence explicitly to free slots.
