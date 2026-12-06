-- The algorithm a similarity job last ran with. When the algorithm changes, the worker puts every finished job
-- whose version differs back in the queue, so all frozen attempts are compared again with the new one.
-- Null for the jobs that ran before this column existed: they are outdated by definition.
ALTER TABLE attempt_similarity_jobs ADD COLUMN algorithm_version varchar(32);

CREATE INDEX idx_attempt_similarity_jobs_version ON attempt_similarity_jobs (status, algorithm_version);
