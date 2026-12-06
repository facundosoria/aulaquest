-- D18: global cohort release; V125 and prior migrations remain immutable.
INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at) VALUES
    ('TPL_COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED',1,'COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED',
     'Resoluciones disponibles',
     'Ya podés consultar las resoluciones del desafío. Abrí «{{post_title}}».',
     '[]','{"post_title":"la comunidad"}','{"post_title":"STRING"}','APROBADA','system',CURRENT_TIMESTAMP);

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
    updated_by_admin_id, created_at, updated_at, version, system_required) VALUES
    ('aa342f18-85f3-4f29-bdd3-d40a9273b635','COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED',
     'Resoluciones disponibles','TPL_COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED',
     'ACTIVO','IN_APP','system',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,0,TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED','COMMUNITY','system',CURRENT_TIMESTAMP,0);
