-- Latest practical workspace provisioning failure.
-- The metadata is retained after a later successful activation so the
-- attempt history can report that the workspace recovered on retry.

ALTER TABLE attempt
    ADD COLUMN workspace_preparation_error VARCHAR(64) NULL,
    ADD COLUMN workspace_preparation_failed_at TIMESTAMP NULL;
