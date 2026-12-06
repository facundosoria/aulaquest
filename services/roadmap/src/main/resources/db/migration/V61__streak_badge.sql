-- Renumerada de V59 a V61: V59 lo ocupa la configuración de nodos y V60 las subsecciones.
-- HU-73, T-73.4: insignias del sistema por racha de días con actividad.
-- Son filas más del catálogo (origin SYSTEM, global, sin cohorte), con el
-- mismo patrón de id fijo que V17 para que sean las mismas en todos los entornos.
-- El criterio MAX_STREAK compara la racha MÁXIMA del alumno contra
-- criterion_value (una racha cortada no pierde el logro, HU-73 CA6). Hay una
-- insignia por hito (30, 60 y 90 días): el equipo puede ajustar los valores sin
-- tocar código, son datos de las filas. Si se cambia un criterion_value hay que
-- actualizar también su description, que repite los días.
INSERT INTO badge (id, course_cohort_id, origin, type, name, description, criterion, criterion_value,
                   node_id, icon_code, created_at)
VALUES
    ('b0d6e000-0000-4000-8000-000000000013', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Constancia — 30 días',
     'Mantuviste una racha de 30 días seguidos con actividad.', 'MAX_STREAK', 30, NULL,
     'badge_streak_flame', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000014', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Constancia — 60 días',
     'Mantuviste una racha de 60 días seguidos con actividad.', 'MAX_STREAK', 60, NULL,
     'badge_streak_flame', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000015', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Constancia — 90 días',
     'Mantuviste una racha de 90 días seguidos con actividad.', 'MAX_STREAK', 90, NULL,
     'badge_streak_flame', CURRENT_TIMESTAMP);
