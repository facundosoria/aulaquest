-- Durable cadence independent of outbox retention, scoped to the persisted cohort owner.
-- The delivery claim and its outbox event are committed in the same transaction.
CREATE TABLE report_reminder_deliveries (
    organization_id UUID NOT NULL,
    cohort_id UUID NOT NULL REFERENCES cohort_communities(cohort_id) ON DELETE CASCADE,
    recipient_user_id UUID NOT NULL,
    last_notified_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (organization_id, cohort_id, recipient_user_id)
);
