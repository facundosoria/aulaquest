ALTER TABLE correction_event_outbox RENAME TO platform_event_outbox;

ALTER TABLE platform_event_outbox RENAME COLUMN attempt_id TO message_key;

ALTER INDEX idx_correction_outbox_pending RENAME TO idx_platform_event_outbox_pending;
