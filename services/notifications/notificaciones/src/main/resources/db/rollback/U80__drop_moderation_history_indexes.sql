-- Rollback for V80__index_moderation_history_queries.sql
DROP INDEX IF EXISTS idx_chat_incident_course_opened_at;
DROP INDEX IF EXISTS idx_chat_incident_opened_at;
DROP INDEX IF EXISTS idx_chat_message_author;
