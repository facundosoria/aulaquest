-- Migration: V141__evaluation_review_notifications.sql
-- Description: Aviso agrupado al docente titular por las notas de la IA que quedaron en revisión
-- (SCORE_UNDER_REVIEW) y se resuelven con SCORE_CALCULATED.
-- 1) evaluation_review_pending: los intentos en revisión que ya se contaron en un aviso. Su PK por intento
--    evita contar dos veces un SCORE_UNDER_REVIEW repetido. reference_key es el grupo del aviso (el desafío,
--    o el curso si el evento no trae desafío) y organization_id es el de la organización del evento.
-- 2) evaluation_review_processed_event: idempotencia propia del consumidor (mismo criterio que V140): el
--    processed_events compartido se indexa solo por event_id y bloquearía a los demás grupos.
-- 3) Categoría COURSES para EVALUATION_REVIEW_PENDING, la que ya usan los avisos de cursos.
-- 4) Índice único parcial: a lo sumo un aviso NO LEÍDO por (usuario, tipo, reference_key). Cierra la carrera entre
--    dos eventos concurrentes del mismo grupo; el aviso leído deja de ocupar el lugar y el próximo crea otro.

CREATE TABLE evaluation_review_pending (
    attempt_id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    course_id UUID NOT NULL,
    challenge_id UUID,
    teacher_id UUID NOT NULL,
    reference_key VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_evaluation_review_pending_group
    ON evaluation_review_pending (teacher_id, reference_key);

CREATE TABLE evaluation_review_processed_event (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_evaluation_review_processed_event_processed_at
    ON evaluation_review_processed_event (processed_at);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('EVALUATION_REVIEW_PENDING', 'COURSES', 'system', TIMESTAMPTZ '2026-11-18T00:00:00Z', 0);

CREATE UNIQUE INDEX uq_user_notifications_unread_evaluation_review
    ON user_notifications (user_id, notification_type, reference_key)
    WHERE notification_type = 'EVALUATION_REVIEW_PENDING' AND is_read = false;
