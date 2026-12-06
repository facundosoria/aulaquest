-- Capture the verified Git author on each attempt; legacy rows remain null.
ALTER TABLE attempts ADD COLUMN author_login varchar(255);
ALTER TABLE attempts ADD COLUMN author_email varchar(255);
-- Persist the fixed deadline/key encoding needed by the v2 session contract.
ALTER TABLE assessment_sessions ADD COLUMN total_deadline_at timestamp(6) with time zone
    NOT NULL DEFAULT '9999-12-31T23:59:59Z';
ALTER TABLE assessment_sessions ALTER COLUMN device_public_key TYPE varchar(128);
