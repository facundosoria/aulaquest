-- HU-20, T-20.7: las 12 insignias fijas del sistema (origin SYSTEM, sin cohorte).
-- Nombres y descripciones de la semilla del front; icon_code es la clave del
-- ícono del front. Criterios y valores definidos por el equipo el 03/10:
-- los hitos de XP siguen la curva PAR-09 (600 = nivel 3, 1800 = nivel 5,
-- 4200 = nivel 7). SPECIFIC_MANDATORY_NODE sin nodo es "cualquier obligatorio".
-- Boss y Evento quedan afuera: una insignia del sistema es global y no puede
-- apuntar a un nodo de un curso. Los ids son fijos para que sean los mismos en
-- todos los entornos; la clave primaria impide duplicarlas.
INSERT INTO badge (id, course_cohort_id, origin, type, name, description, criterion, criterion_value,
                   node_id, icon_code, created_at)
VALUES
    ('b0d6e000-0000-4000-8000-000000000001', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Hito de XP · Bronce',
     'Alcanzaste el primer umbral de XP del curso.', 'MIN_XP', 600, NULL,
     'badge_milestone_xp_bronze', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000002', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Hito de XP · Plata',
     'Alcanzaste el segundo umbral de XP del curso.', 'MIN_XP', 1800, NULL,
     'badge_milestone_xp_silver', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000003', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Hito de XP · Oro',
     'Alcanzaste el tercer umbral de XP del curso.', 'MIN_XP', 4200, NULL,
     'badge_milestone_xp_gold', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000004', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Subiste de nivel',
     'Llegaste a un nuevo nivel.', 'LEVEL_REACHED', 2, NULL,
     'badge_level_up', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000005', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Primeros pasos',
     'Completaste tu primer nodo obligatorio.', 'SPECIFIC_MANDATORY_NODE', NULL, NULL,
     'badge_first_steps', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000006', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Explorador',
     'Completaste un nodo opcional.', 'OPTIONAL_NODE_COMPLETED', NULL, NULL,
     'badge_explorer', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000007', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Maratón',
     'Completaste una sección entera en un solo día.', 'SECTION_IN_ONE_DAY', NULL, NULL,
     'badge_marathon', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000008', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Pionero',
     'Fuiste el primero de la cohorte en completar un nodo.', 'FIRST_ON_NODE', NULL, NULL,
     'badge_pioneer', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000009', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Sección perfecta',
     'Completaste una sección entera sin perder vidas.', 'SECTION_NO_LIVES_LOST', NULL, NULL,
     'badge_perfect_section', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000010', NULL, 'SYSTEM', 'CROSS_CUTTING', 'A la primera',
     'Superaste un nodo sin usar reintentos.', 'NODE_NO_RETRIES', NULL, NULL,
     'badge_first_try', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000011', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Segunda oportunidad',
     'Recuperaste una vida perdida.', 'LIFE_RECOVERED', NULL, NULL,
     'badge_second_chance', CURRENT_TIMESTAMP),
    ('b0d6e000-0000-4000-8000-000000000012', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Zona de élite',
     'Entraste a la zona P90 del ranking de la cohorte.', 'ZONE_P90', NULL, NULL,
     'badge_elite_zone', CURRENT_TIMESTAMP);
