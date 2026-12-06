-- Rollback: U48__drop_course_purge_processed_event.sql
-- Description: Reverts V48__create_course_purge_processed_event.sql (HU 5/1 - T02).

DROP TABLE IF EXISTS chat_course_purge_processed_event;
