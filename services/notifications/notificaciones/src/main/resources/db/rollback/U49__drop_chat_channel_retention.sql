-- Rollback: U49__drop_chat_channel_retention.sql
-- Description: Reverts V49__create_chat_channel_retention.sql (HU 5/2 - T01).

DROP TABLE IF EXISTS chat_channel_retention;
