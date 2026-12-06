CREATE TABLE mail_log (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    recipient VARCHAR(320) NOT NULL,
    template_id VARCHAR(64) NOT NULL,
    producer VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    failure_reason VARCHAR(32) NULL,
    last_error VARCHAR(512) NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE NULL,
    CONSTRAINT uq_mail_log_event_id UNIQUE (event_id)
);

CREATE INDEX ix_mail_log_recipient_created ON mail_log (recipient, created_at);
CREATE INDEX ix_mail_log_status_created ON mail_log (status, created_at);
