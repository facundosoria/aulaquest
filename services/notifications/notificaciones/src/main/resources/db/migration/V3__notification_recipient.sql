ALTER TABLE notifications
    ADD COLUMN recipient_id UUID NOT NULL,
    ADD COLUMN title VARCHAR(160) NOT NULL,
    ADD COLUMN metadata TEXT;

CREATE INDEX idx_notifications_recipient_unread ON notifications (recipient_id, read, created_at DESC);
