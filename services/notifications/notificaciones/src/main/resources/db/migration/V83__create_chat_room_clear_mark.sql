-- Migration: V83__create_chat_room_clear_mark.sql
-- Marca de vaciado personal por usuario y conversación (HU-10 T01).
-- Un vaciado no borra mensajes: solo recuerda desde cuándo mostrarlos.

CREATE TABLE chat_room_clear_mark (
    id         UUID      NOT NULL,
    user_id    UUID      NOT NULL,
    channel_id UUID      NOT NULL,
    cleared_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_chat_room_clear_mark PRIMARY KEY (id),
    CONSTRAINT uq_chat_room_clear_mark_user_channel UNIQUE (user_id, channel_id)
);

CREATE INDEX idx_chat_room_clear_mark_user_channel ON chat_room_clear_mark (user_id, channel_id);
