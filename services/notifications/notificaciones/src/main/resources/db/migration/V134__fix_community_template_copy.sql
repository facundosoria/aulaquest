-- Issue #377: community notices whose V126 copy read badly when Community omits a value.
-- V126 remains immutable. The replaced versions keep their history as DEPRECADA.
UPDATE notification_templates SET status = 'DEPRECADA', updated_at = CURRENT_TIMESTAMP
WHERE event_type IN ('COMMUNITY_CONTENT_MODERATED', 'COMMUNITY_REPORTS_PENDING_REMINDER',
                     'COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED')
  AND status = 'APROBADA';

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at) VALUES
    ('TPL_COMMUNITY_CONTENT_MODERATED',3,'COMMUNITY_CONTENT_MODERATED','Actualización de tu contenido','{{action_label}}. Motivo: {{reason}}.','[]','{"action_label":"Contenido moderado","reason":"no especificado"}','{"action_label":"STRING","reason":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_REPORTS_PENDING_REMINDER',2,'COMMUNITY_REPORTS_PENDING_REMINDER','Reportes pendientes de revisión','Hay reportes pendientes de revisión en esta comunidad ({{pending_count}}).','[]','{"pending_count":"0"}','{"pending_count":"NUMBER"}','APROBADA','system',CURRENT_TIMESTAMP),
    ('TPL_COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED',2,'COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED','Actualización de tu designación','{{action_label}} en esta comunidad. Vencimiento de la designación: {{expires_at}}.','[]','{"action_label":"Cambió tu designación como moderador","expires_at":"sin vencimiento"}','{"action_label":"STRING","expires_at":"DATE"}','APROBADA','system',CURRENT_TIMESTAMP);
