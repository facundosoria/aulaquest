CREATE TABLE reminder_dispatch_log (
    id UUID PRIMARY KEY,
    student_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_student_event UNIQUE (student_id, event_type)
);

CREATE INDEX idx_reminder_dispatch_student ON reminder_dispatch_log (student_id);
