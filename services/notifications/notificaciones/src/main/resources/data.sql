-- Demo data of the dev profile only. The organization below is a synthetic demo tenant.
-- 1. Course Projection
MERGE INTO course_projection (course_id, organization_id, status, updated_at, display_name)
KEY (course_id)
VALUES ('c1111111-1111-1111-1111-111111111111', 'de000000-0000-4000-8000-000000000001', 'ACTIVE', CURRENT_TIMESTAMP(), 'Programación IV');

-- 2. Course Membership Projection
MERGE INTO course_membership_projection (course_id, user_id, role, active, updated_at)
KEY (course_id, user_id)
VALUES
('c1111111-1111-1111-1111-111111111111', '00000000-0000-4000-8000-000000000004', 'STUDENT', TRUE, CURRENT_TIMESTAMP()),
('c1111111-1111-1111-1111-111111111111', '00000000-0000-4000-8000-000000000002', 'PROFESSOR', TRUE, CURRENT_TIMESTAMP());

-- 3. Directory Persons
MERGE INTO chat_directory_person (user_id, first_names, last_names, search_text, sort_name, role, account_status, synced_at)
KEY (user_id)
VALUES
('00000000-0000-4000-8000-000000000004', 'Alumno', 'Demo', 'alumno demo', 'demo alumno', 'STUDENT', 'ACTIVE', CURRENT_TIMESTAMP()),
('00000000-0000-4000-8000-000000000002', 'Profesor', 'Demo', 'profesor demo', 'demo profesor', 'PROFESSOR', 'ACTIVE', CURRENT_TIMESTAMP()),
('00000000-0000-4000-8000-000000000003', 'Admin', 'Demo', 'admin demo', 'demo admin', 'ADMIN', 'ACTIVE', CURRENT_TIMESTAMP());

-- 4. Channel (Linked to Course c1111111-1111-1111-1111-111111111111)
MERGE INTO chat_channel (id, organization_id, type, room_kind, name, course_id, reason, status, is_academic_record, pair_key, archive_effect, ai_interactions_preserved, pending_moderation_kept, created_at, archived_at)
KEY (id)
VALUES (
  '11111111-1111-1111-1111-111111111111',
  'de000000-0000-4000-8000-000000000001',
  'TEACHER_DIRECT',
  'STUDENT_TEACHER',
  'Profesor Demo',
  'c1111111-1111-1111-1111-111111111111',
  NULL,
  'ACTIVE',
  FALSE,
  'STUDENT_TEACHER|c1111111-1111-1111-1111-111111111111|00000000-0000-4000-8000-000000000002|00000000-0000-4000-8000-000000000004',
  'RETAIN_UNDER_REGIME',
  FALSE,
  FALSE,
  CURRENT_TIMESTAMP(),
  NULL
);

-- 5. Channel Members
MERGE INTO chat_channel_member (id, channel_id, user_id, member_role, joined_at)
KEY (id)
VALUES
('22222222-2222-2222-2222-222222222221', '11111111-1111-1111-1111-111111111111', '00000000-0000-4000-8000-000000000004', 'STUDENT', CURRENT_TIMESTAMP()),
('22222222-2222-2222-2222-222222222222', '11111111-1111-1111-1111-111111111111', '00000000-0000-4000-8000-000000000002', 'PROFESSOR', CURRENT_TIMESTAMP());

-- 6. Notification Categories
MERGE INTO notification_category (code, default_label, sort_order, active, system_defined, updated_by, created_at, updated_at, version)
KEY (code)
VALUES
('CHALLENGES', 'Desafíos', 10, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('COURSES', 'Cursos', 20, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('CHAT', 'Mensajes', 30, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('MARKET', 'Mercado', 40, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('ACCOUNT', 'Cuenta', 50, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('SYSTEM', 'Sistema y gestión', 60, TRUE, FALSE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0),
('OTHER', 'Otros', 999, TRUE, TRUE, 'system', CURRENT_TIMESTAMP(), CURRENT_TIMESTAMP(), 0);

-- 7. Notification Type Categories
MERGE INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
KEY (notification_type)
VALUES
('CHALLENGE_PUBLISHED', 'CHALLENGES', 'system', CURRENT_TIMESTAMP(), 0),
('CHALLENGE_COMPLETED', 'CHALLENGES', 'system', CURRENT_TIMESTAMP(), 0),
('COURSE_COHORT_ACTIVATED', 'COURSES', 'system', CURRENT_TIMESTAMP(), 0),
('ACADEMIC_DATA_EXPIRING', 'COURSES', 'system', CURRENT_TIMESTAMP(), 0),
('CHAT_MESSAGE_SENT', 'CHAT', 'system', CURRENT_TIMESTAMP(), 0),
('CHAT_UNREAD_MESSAGES', 'CHAT', 'system', CURRENT_TIMESTAMP(), 0),
('AUCTION_START', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('AUCTION_OPENED', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('AUCTION_OUTBID', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('NEW_TRADE_AVAILABLE', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('COLLECTIVE_GOAL_PUBLISHED', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('COLLECTIVE_GOAL_CLOSING_SOON', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('COLLECTIVE_GOAL_FUNDED', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('COLLECTIVE_GOAL_FAILED', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('COLLECTIVE_GOAL_CANCELLED', 'MARKET', 'system', CURRENT_TIMESTAMP(), 0),
('PASSWORD_CHANGED', 'ACCOUNT', 'system', CURRENT_TIMESTAMP(), 0),
('EXPORT_READY', 'SYSTEM', 'system', CURRENT_TIMESTAMP(), 0);

-- 8. Sample User Notifications (for Profesor Demo)
MERGE INTO user_notifications (id, user_id, organization_id, title, body, is_read, created_at, target_url, notification_type, archived, search_text)
KEY (id)
VALUES
('33333333-3333-3333-3333-333333333331', '00000000-0000-4000-8000-000000000002', 'de000000-0000-4000-8000-000000000001', 'Nuevo Desafío de Java', 'Tenés un nuevo desafío práctico asignado.', FALSE, CURRENT_TIMESTAMP(), '/challenges', 'CHALLENGE_PUBLISHED', FALSE, 'nuevo desafio de java tenes un nuevo desafio practico asignado.'),
('33333333-3333-3333-3333-333333333332', '00000000-0000-4000-8000-000000000002', 'de000000-0000-4000-8000-000000000001', 'Consulta de Alumno', 'Alumno Demo te envió un mensaje en el chat.', FALSE, CURRENT_TIMESTAMP(), '/chat', 'CHAT_MESSAGE_SENT', FALSE, 'consulta de alumno alumno demo te envio un mensaje en el chat.'),
('33333333-3333-3333-3333-333333333333', '00000000-0000-4000-8000-000000000002', 'de000000-0000-4000-8000-000000000001', 'Cohorte 2026 Activada', 'La cohorte de Programación IV ya se encuentra activa.', TRUE, CURRENT_TIMESTAMP(), '/courses', 'COURSE_COHORT_ACTIVATED', FALSE, 'cohorte 2026 activada la cohorte de programacion iv ya se encuentra activa.'),
('33333333-3333-3333-3333-333333333334', '00000000-0000-4000-8000-000000000002', 'de000000-0000-4000-8000-000000000001', 'Nueva Subasta en el Mercado', 'Se inició una nueva subasta de ítems.', TRUE, CURRENT_TIMESTAMP(), '/marketplace', 'AUCTION_START', FALSE, 'nueva subasta en el mercado se inicio una nueva subasta de items.'),
('33333333-3333-3333-3333-333333333335', '00000000-0000-4000-8000-000000000002', 'de000000-0000-4000-8000-000000000001', 'Exportación de Datos Lista', 'El archivo solicitado está listo para descargar.', FALSE, CURRENT_TIMESTAMP(), '/settings', 'EXPORT_READY', FALSE, 'exportacion de datos lista el archivo solicitado esta listo para descargar.');
