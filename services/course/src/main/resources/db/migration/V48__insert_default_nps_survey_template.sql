-- ============================================================================
-- V42: Plantilla Predeterminada de NPS
-- ============================================================================

DO $$
DECLARE
    v_template_id UUID;
    v_sec_nps_id UUID;
    v_sec_comments_id UUID;
BEGIN
    -- 1. Plantilla principal de NPS (predeterminada del sistema)
    -- El ID es autogenerado por la base de datos (DEFAULT gen_random_uuid())
    INSERT INTO survey_template (title, description, is_system_default, is_active)
    VALUES (
        'Encuesta de Satisfacción y NPS',
        'Encuesta de satisfacción y recomendación al finalizar la cohorte.',
        TRUE,
        TRUE
    )
    RETURNING id INTO v_template_id;

    -- 2. Sección 1: Evaluación NPS (GENERAL)
    INSERT INTO survey_template_section (template_id, title, description, section_type, order_index, is_active)
    VALUES (
        v_template_id,
        'Evaluación NPS',
        'Califique su experiencia general en el curso:',
        'GENERAL',
        1,
        TRUE
    )
    RETURNING id INTO v_sec_nps_id;

    -- Pregunta NPS (Escala del 1 al 10)
    INSERT INTO survey_template_question (section_id, question_text, question_type, is_required, order_index, is_active)
    VALUES (
        v_sec_nps_id,
        'En una escala del 1 al 10, ¿con qué probabilidad recomendarías este curso a otro estudiante?',
        'SCALE_NPS_1_10',
        TRUE,
        1,
        TRUE
    );

    -- 3. Sección 2: Comentarios y Sugerencias (COMMENTS)
    INSERT INTO survey_template_section (template_id, title, description, section_type, order_index, is_active)
    VALUES (
        v_template_id,
        'Comentarios y Sugerencias',
        'Comentarios adicionales para la mejora de la cursada:',
        'COMMENTS',
        2,
        TRUE
    )
    RETURNING id INTO v_sec_comments_id;

    -- Pregunta de Comentarios (Texto libre)
    INSERT INTO survey_template_question (section_id, question_text, question_type, is_required, order_index, is_active)
    VALUES (
        v_sec_comments_id,
        '¿Cuál es el motivo principal de tu calificación o qué sugerencias tienes para mejorar la cursada?',
        'TEXT',
        FALSE,
        1,
        TRUE
    );
END $$;
