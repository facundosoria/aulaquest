-- V3 large objects to text: the baseline declared these @Lob String columns
-- as oid because that is how Hibernate maps a @Lob String on PostgreSQL. The
-- trade off is wrong: PostgreSQL refuses to read a large object outside a
-- transaction ("Large Objects may not be used in auto-commit mode"), and the
-- read paths of this module run in autocommit, so every read of a statement
-- or a message failed. A statement, a test error and a correction message are
-- text, not large objects, so the columns become text and the entities map
-- them with @JdbcTypeCode(SqlTypes.LONGVARCHAR).
--
-- A plain ALTER ... TYPE text is rejected on an oid column without an explicit
-- USING clause, and USING NULL is not an option because statement is NOT NULL
-- and a development database already holds rows. The content is converted from
-- the large object instead: convert_from(lo_get(...), 'UTF8') for text and
-- lo_get(...) for bytea. This script only runs in the prod profile (Flyway
-- enabled), while dev and tests keep Hibernate ddl-auto against H2.

ALTER TABLE practical_challenges
    ALTER COLUMN statement TYPE text USING convert_from(lo_get(statement), 'UTF8');

ALTER TABLE test_executions
    ALTER COLUMN error_message TYPE text USING convert_from(lo_get(error_message), 'UTF8');

ALTER TABLE test_executions
    ALTER COLUMN failure_message TYPE text USING convert_from(lo_get(failure_message), 'UTF8');

ALTER TABLE llm_corrections
    ALTER COLUMN message TYPE text USING convert_from(lo_get(message), 'UTF8');

ALTER TABLE teacher_corrections
    ALTER COLUMN description TYPE text USING convert_from(lo_get(description), 'UTF8');

