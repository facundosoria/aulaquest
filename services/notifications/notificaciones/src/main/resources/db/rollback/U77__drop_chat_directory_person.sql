-- Rollback: U77__drop_chat_directory_person.sql
-- Description: Drops the local copy of the global chat directory (V77).

DROP TABLE IF EXISTS chat_directory_person;
