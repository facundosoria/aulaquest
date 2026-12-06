-- Community #205/#206: new lifecycle notices and context-rich versions of existing templates.
-- V55 remains immutable. Templates of changed events keep their history as DEPRECADA.
UPDATE notification_templates SET status = 'DEPRECADA', updated_at = CURRENT_TIMESTAMP
WHERE event_type IN ('COMMUNITY_COMMENT_RECEIVED', 'COMMUNITY_ANSWER_ACCEPTED', 'COMMUNITY_CONTENT_MODERATED')
  AND status = 'APROBADA';

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at) VALUES
    ('TPL_COMMUNITY_COMMENT_RECEIVED',2,'COMMUNITY_COMMENT_RECEIVED','Nuevo comentario en tu publicación','Alguien comentó tu contenido en «{{post_title}}». El comentario ya está disponible.','[]','{"post_title":"sin título"}','{"post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_ANSWER_ACCEPTED',2,'COMMUNITY_ANSWER_ACCEPTED','Tu respuesta fue aceptada','El autor de «{{post_title}}» marcó tu respuesta como aceptada.','[]','{"post_title":"sin título"}','{"post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_CONTENT_MODERATED',2,'COMMUNITY_CONTENT_MODERATED','Actualización de tu contenido','{{action_label}} en «{{post_title}}». Motivo: {{reason}}.','[]','{"action_label":"Contenido moderado","post_title":"sin título","reason":"Consultá la comunidad para ver el motivo"}','{"action_label":"STRING","post_title":"STRING","reason":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_AGENT_REPLY_READY',1,'COMMUNITY_AGENT_REPLY_READY','La respuesta del agente está lista','El agente respondió tu consulta en «{{post_title}}».','[]','{"post_title":"sin título"}','{"post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_REPORTS_PENDING_REMINDER',1,'COMMUNITY_REPORTS_PENDING_REMINDER','Reportes pendientes de revisión','Tenés {{pending_count}} reportes pendientes en esta comunidad.','[]','{"pending_count":"0"}','{"pending_count":"NUMBER"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_TEACHER_VALIDATION_CHANGED',1,'COMMUNITY_TEACHER_VALIDATION_CHANGED','Actualización de validación docente','{{validation_label}} en «{{post_title}}».','[]','{"validation_label":"Cambió la validación docente","post_title":"sin título"}','{"validation_label":"STRING","post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_REPORT_REVIEWED',1,'COMMUNITY_REPORT_REVIEWED','Tu reporte fue revisado','Tu reporte sobre «{{post_title}}» fue {{status_label}}.','[]','{"post_title":"sin título","status_label":"revisado"}','{"post_title":"STRING","status_label":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED',1,'COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','Actualización de tu designación','{{action_label}} en esta comunidad. Vencimiento de la designación: {{expires_at}}.','[]','{"action_label":"Cambió tu designación como moderador","expires_at":"sin vencimiento"}','{"action_label":"STRING","expires_at":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_CONTENT_EDITED',1,'COMMUNITY_CONTENT_EDITED','Editaron tu contenido','Otra persona autorizada editó tu contenido en «{{post_title}}».','[]','{"post_title":"sin título"}','{"post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP);

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
    updated_by_admin_id, created_at, updated_at, version, system_required) VALUES
    ('8e3900da-4cdd-5ccd-a553-883aba612a1e','COMMUNITY_AGENT_REPLY_READY','La respuesta del agente está lista','TPL_COMMUNITY_AGENT_REPLY_READY','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE),
    ('bdbffd9a-266c-5dd9-9fc4-635a63b4d9c6','COMMUNITY_REPORTS_PENDING_REMINDER','Reportes pendientes de revisión','TPL_COMMUNITY_REPORTS_PENDING_REMINDER','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE),
    ('92ae7bf9-b781-5792-a605-17f45163fc63','COMMUNITY_TEACHER_VALIDATION_CHANGED','Actualización de validación docente','TPL_COMMUNITY_TEACHER_VALIDATION_CHANGED','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE),
    ('09e3f9b1-3292-528a-956d-05e6500d69bd','COMMUNITY_REPORT_REVIEWED','Tu reporte fue revisado','TPL_COMMUNITY_REPORT_REVIEWED','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE),
    ('fbaa9ddb-d21c-5f3a-8c13-517e4c237880','COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','Actualización de tu designación','TPL_COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE),
    ('9e88954d-8d12-56f7-956e-074595312cae','COMMUNITY_CONTENT_EDITED','Editaron tu contenido','TPL_COMMUNITY_CONTENT_EDITED','ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('COMMUNITY_AGENT_REPLY_READY','COMMUNITY','system',CURRENT_TIMESTAMP,0),
    ('COMMUNITY_REPORTS_PENDING_REMINDER','COMMUNITY','system',CURRENT_TIMESTAMP,0),
    ('COMMUNITY_TEACHER_VALIDATION_CHANGED','COMMUNITY','system',CURRENT_TIMESTAMP,0),
    ('COMMUNITY_REPORT_REVIEWED','COMMUNITY','system',CURRENT_TIMESTAMP,0),
    ('COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','COMMUNITY','system',CURRENT_TIMESTAMP,0),
    ('COMMUNITY_CONTENT_EDITED','COMMUNITY','system',CURRENT_TIMESTAMP,0);
