-- Migration: V49__create_chat_channel_retention.sql
-- Description: Creates chat_channel_retention table for academic channel conservation lifecycle (HU 5/2 - T01, RF-CHT-08).

CREATE TABLE chat_channel_retention (
    channel_id UUID NOT NULL,
    course_id UUID NOT NULL,
    channel_type VARCHAR(40) NOT NULL,
    course_archived_at TIMESTAMP WITH TIME ZONE NOT NULL,
    retention_started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    retention_expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    retention_status VARCHAR(40) NOT NULL,
    retention_period VARCHAR(40) NOT NULL,
    CONSTRAINT pk_chat_channel_retention PRIMARY KEY (channel_id),
    CONSTRAINT fk_chat_channel_retention_channel
        FOREIGN KEY (channel_id) REFERENCES chat_channel (id) ON DELETE RESTRICT,
    CONSTRAINT chk_chat_channel_retention_type
        CHECK (channel_type IN ('STUDENT_TEACHER', 'TEACHER_TEACHER')),
    CONSTRAINT chk_chat_channel_retention_status
        CHECK (retention_status IN ('VIGENTE', 'PENDIENTE_DE_DECISION', 'EXTENDIDO', 'ANONIMIZADO'))
);

CREATE INDEX idx_chat_channel_retention_status_expires
    ON chat_channel_retention (retention_status, retention_expires_at);

CREATE INDEX idx_chat_channel_retention_course
    ON chat_channel_retention (course_id);
