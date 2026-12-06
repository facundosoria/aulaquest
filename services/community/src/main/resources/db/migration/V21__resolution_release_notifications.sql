-- Opt in only releases and archives recorded after this notification was introduced.
ALTER TABLE challenge_releases ADD COLUMN notifications_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE cohort_communities ADD COLUMN resolution_notifications_since TIMESTAMPTZ;

CREATE TABLE challenge_release_deliveries (
    organization_id UUID NOT NULL,
    cohort_id UUID NOT NULL,
    challenge_id UUID NOT NULL,
    recipient_user_id UUID NOT NULL,
    notified_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, cohort_id, challenge_id, recipient_user_id),
    FOREIGN KEY (cohort_id, challenge_id)
        REFERENCES challenge_releases (cohort_id, challenge_id)
);
CREATE INDEX idx_challenge_releases_notifiable
    ON challenge_releases (cohort_id, challenge_id) WHERE notifications_enabled;
