-- Migration: V77__create_notification_preferences.sql
-- Description: Table for in-app bell notification preferences by user and category (HU-19).
-- Persists whether a user receives notifications for a given category and their sound preference.

CREATE TABLE notification_preferences (
    user_id UUID NOT NULL,
    category VARCHAR(50) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    sound_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_notification_preferences PRIMARY KEY (user_id, category)
);

CREATE INDEX idx_notification_preferences_user ON notification_preferences (user_id);
