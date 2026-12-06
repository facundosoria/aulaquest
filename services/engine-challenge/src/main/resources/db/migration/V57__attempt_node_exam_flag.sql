-- Preserve Roadmap's exam flag across retries of external attempt provisioning.
ALTER TABLE attempt ADD COLUMN node_is_exam BOOLEAN NULL;
