-- ============================================================================
-- V61: Agregar pregunta de escala UTN standard a la plantilla predeterminada
-- ============================================================================

DO $$
DECLARE
    v_general_sec_id UUID;
BEGIN
    -- Obtener la sección GENERAL de la plantilla predeterminada del sistema
    SELECT s.id INTO v_general_sec_id
    FROM survey_template_section s
    JOIN survey_template t ON t.id = s.template_id
    WHERE t.is_system_default = TRUE
      AND s.section_type = 'GENERAL'
      AND s.is_active = TRUE
    ORDER BY s.order_index ASC
    LIMIT 1;

    IF v_general_sec_id IS NOT NULL THEN
        -- Insertar pregunta de calificación general UTN (Escala UTN Standard: Excelente a Malo)
        INSERT INTO survey_template_question (
            section_id, question_text, question_type, is_required, order_index, is_active
        )
        VALUES (
            v_general_sec_id,
            '¿Cómo calificarías la calidad general del curso?',
            'SCALE_UTN_STANDARD',
            TRUE,
            2,
            TRUE
        );
    END IF;
END $$;
