-- Chat sound is a user preference independent of the global notification sound.
ALTER TABLE notification_preferences
    ADD COLUMN chat_sound_enabled BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN notification_preferences.chat_sound_enabled IS
    'Whether the user wants chat sound alerts; independent of sound_enabled.';
