ALTER TABLE mail_log ADD COLUMN correlation_id VARCHAR(255) NULL;
ALTER TABLE mail_log ADD COLUMN notified_status VARCHAR(16) NULL;
ALTER TABLE mail_log ADD COLUMN bounced_at TIMESTAMP WITH TIME ZONE NULL;
ALTER TABLE mail_log ADD COLUMN bounce_kind VARCHAR(8) NULL;
ALTER TABLE mail_log ADD COLUMN bounce_reason VARCHAR(512) NULL;

CREATE INDEX ix_mail_log_correlation_id ON mail_log (correlation_id);

ALTER TABLE outbox_event ADD COLUMN message_key VARCHAR(255) NULL;
