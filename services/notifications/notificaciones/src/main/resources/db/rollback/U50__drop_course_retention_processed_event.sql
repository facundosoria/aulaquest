-- Rollback: U50__drop_course_retention_processed_event.sql
-- Description: Reverts V50__create_course_retention_processed_event.sql (HU 5/2 - T03).

DROP TABLE IF EXISTS chat_course_retention_processed_event;
