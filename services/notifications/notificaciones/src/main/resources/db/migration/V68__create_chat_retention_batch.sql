-- Migration: V68__create_chat_retention_batch.sql
-- Description: Creates chat_retention_batch table for admin retention decision tray (HU 5/5 - T01, RF-NFR-10).

CREATE TABLE IF NOT EXISTS chat_retention_batch (
    id UUID PRIMARY KEY,
    course_id UUID NOT NULL,
    retention_class VARCHAR(40) NOT NULL,
    channel_type VARCHAR(40) NOT NULL,
    retention_until TIMESTAMP WITH TIME ZONE NOT NULL,
    state VARCHAR(40) NOT NULL,
    pending_since TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_chat_retention_batch_course_class UNIQUE (course_id, retention_class),
    CONSTRAINT chk_chat_retention_batch_class
        CHECK (retention_class IN ('ACADEMIC', 'AI')),
    CONSTRAINT chk_chat_retention_batch_state
        CHECK (state IN ('VIGENTE', 'PENDIENTE_DE_DECISION', 'EXTENDIDO', 'ANONIMIZACION_EN_CURSO', 'ANONIMIZADO'))
);

CREATE INDEX IF NOT EXISTS idx_chat_retention_batch_state_until
    ON chat_retention_batch (state, retention_until ASC);

CREATE INDEX IF NOT EXISTS idx_chat_retention_batch_course
    ON chat_retention_batch (course_id);
