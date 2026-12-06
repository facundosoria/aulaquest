-- Durable checkpoints for the asynchronous practical opening: the academic start is decided only
-- after the workspace is READY and the desktop session is authenticated and live. Preparation
-- keeps no Accounting reservation; workspace_ready_at stops the two-minute preparation limit.
-- activation_key lets a retry/recovery correlate the remote activation with this attempt.
ALTER TABLE attempt ADD COLUMN workspace_ready_at TIMESTAMP NULL;

ALTER TABLE attempt ADD COLUMN activation_key UUID NULL;

ALTER TABLE attempt ADD COLUMN activation_started_at TIMESTAMP NULL;

ALTER TABLE attempt ADD COLUMN activation_deadline TIMESTAMP NULL;

-- Written before the Accounting reservation call, so a lost answer is reconciled instead of
-- being mistaken for "nothing was reserved".
ALTER TABLE attempt ADD COLUMN reservation_requested_at TIMESTAMP NULL;

-- Exact item selection captured from Accounting's read-only preview during preparation.
ALTER TABLE attempt ADD COLUMN pinned_item_instance_ids TEXT NULL;

-- Durable practical technical-abort delivery, its frozen reason and its acknowledgement.
ALTER TABLE attempt ADD COLUMN practical_abort_requested_at TIMESTAMP NULL;

ALTER TABLE attempt ADD COLUMN practical_abort_reason VARCHAR(64) NULL;

ALTER TABLE attempt ADD COLUMN practical_abort_confirmed_at TIMESTAMP NULL;
