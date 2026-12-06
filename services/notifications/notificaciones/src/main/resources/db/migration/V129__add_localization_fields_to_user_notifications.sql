-- Stores raw parameters and text source for frontend localization (i18n).
-- Nullable: legacy rows stay unmarked and fall back to title and body.
ALTER TABLE user_notifications
    ADD COLUMN params TEXT,
    ADD COLUMN text_source VARCHAR(20) DEFAULT 'SYSTEM';
