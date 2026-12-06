-- Migration: V84__create_chat_user_block.sql
-- Bloqueos dirigidos entre alumnos (HU-13 T01).
-- BR-01: único par ordenado (blocker, blocked) vigente.
-- BR-02: el bloqueo es unidireccional.

CREATE TABLE chat_user_block (
    id         UUID      NOT NULL,
    blocker_id UUID      NOT NULL,
    blocked_id UUID      NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    active     BOOLEAN   NOT NULL DEFAULT TRUE,
    CONSTRAINT pk_chat_user_block PRIMARY KEY (id),
    CONSTRAINT uq_chat_user_block_pair UNIQUE (blocker_id, blocked_id)
);

CREATE INDEX idx_chat_user_block_blocker ON chat_user_block (blocker_id, active);
CREATE INDEX idx_chat_user_block_blocked ON chat_user_block (blocked_id, active);
