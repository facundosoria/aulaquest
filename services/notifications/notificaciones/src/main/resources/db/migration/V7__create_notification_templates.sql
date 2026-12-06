-- G02-T02: versioned catalog of in-app notification templates (HU2/1).
-- One row per (template_id, version); rows are never overwritten, only their status changes.
CREATE TABLE notification_templates (
    template_id         VARCHAR(100)             NOT NULL,
    version             INTEGER                  NOT NULL,
    event_type          VARCHAR(100)             NOT NULL,
    title_template      VARCHAR(120)             NOT NULL,
    body_template       VARCHAR(500)             NOT NULL,
    required_variables  TEXT                     NOT NULL, -- JSON array of snake_case names
    fallback_values     TEXT                     NOT NULL, -- JSON object name -> fallback text
    variable_types      TEXT                     NOT NULL DEFAULT '{}', -- JSON object name -> STRING|NUMBER|DATE (G02-T06)
    status              VARCHAR(20)              NOT NULL, -- BORRADOR | APROBADA | DEPRECADA
    updated_by_admin_id VARCHAR(100)             NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_notification_templates PRIMARY KEY (template_id, version)
);

-- BR-02: at most one APROBADA version per event_type (partial unique index).
CREATE UNIQUE INDEX ux_notification_templates_approved_event
    ON notification_templates (event_type)
    WHERE status = 'APROBADA';

CREATE INDEX ix_notification_templates_event_type ON notification_templates (event_type);
