-- V150: isolate Backoffice reporting data and asynchronous jobs by organization.
-- Every row carries the organization that owns it; there is no default, so a write without
-- organization context fails instead of landing in another tenant.

-- The parameter catalogue is platform-wide: its declarations are the only events without organization.
ALTER TABLE reporting.processed_event
    ADD COLUMN organization_id UUID;
ALTER TABLE reporting.processed_event
    ADD CONSTRAINT ck_processed_event_organization
        CHECK (organization_id IS NOT NULL OR event_type = 'PARAMETER_CATALOG_DECLARED');
ALTER TABLE reporting.ingested_event
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.cohort_roster
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.student_activity_summary
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.student_challenge_outcome
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.survey_summary
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.alert_threshold
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.alert
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.report_template
    ADD COLUMN organization_id UUID NOT NULL;
ALTER TABLE reporting.export_job
    ADD COLUMN organization_id UUID NOT NULL;

CREATE TABLE reporting.course_organization (
    course_id        VARCHAR(64) PRIMARY KEY,
    organization_id  UUID         NOT NULL,
    registered_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_course_organization_course_not_blank CHECK (btrim(course_id) <> '')
);
CREATE INDEX idx_course_organization_org ON reporting.course_organization (organization_id);

CREATE TABLE reporting.organization_status (
    organization_id UUID PRIMARY KEY,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    event_timestamp TIMESTAMPTZ NOT NULL
);

ALTER TABLE administration.outbox_message ADD COLUMN organization_id UUID;

ALTER TABLE reporting.processed_event
    DROP CONSTRAINT uk_processed_event_consumer_event;
ALTER TABLE reporting.processed_event
    ADD CONSTRAINT uk_processed_event_org_consumer_event UNIQUE (organization_id, consumer, event_id);
CREATE UNIQUE INDEX ux_processed_event_platform_consumer_event
    ON reporting.processed_event (consumer, event_id) WHERE organization_id IS NULL;
CREATE INDEX idx_processed_event_org_aggregate
    ON reporting.processed_event (organization_id, consumer, aggregate_key, event_version);

ALTER TABLE reporting.ingested_event
    DROP CONSTRAINT uk_ingested_event_topic_event;
ALTER TABLE reporting.ingested_event
    ADD CONSTRAINT uk_ingested_event_org_topic_event UNIQUE (organization_id, topic, event_id);
CREATE INDEX idx_ingested_event_org_received_at
    ON reporting.ingested_event (organization_id, received_at DESC);

CREATE INDEX idx_export_job_organization_id ON reporting.export_job (organization_id);
CREATE INDEX idx_report_template_organization_owner
    ON reporting.report_template (organization_id, owner_id);
DROP INDEX reporting.ux_alert_threshold_indicator_course;
CREATE UNIQUE INDEX ux_alert_threshold_org_indicator_course
    ON reporting.alert_threshold (organization_id, indicator, COALESCE(course_id, ''))
    WHERE deleted_at IS NULL;

DROP POLICY cohort_roster_by_course ON reporting.cohort_roster;
CREATE POLICY cohort_roster_by_organization_course ON reporting.cohort_roster
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DROP POLICY student_activity_summary_by_course ON reporting.student_activity_summary;
CREATE POLICY student_activity_summary_by_organization_course ON reporting.student_activity_summary
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DROP POLICY survey_summary_by_course ON reporting.survey_summary;
CREATE POLICY survey_summary_by_organization_course ON reporting.survey_summary
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DROP POLICY student_challenge_outcome_by_course ON reporting.student_challenge_outcome;
CREATE POLICY student_challenge_outcome_by_organization_course ON reporting.student_challenge_outcome
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DROP POLICY alert_threshold_by_course ON reporting.alert_threshold;
CREATE POLICY alert_threshold_by_organization_course ON reporting.alert_threshold
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (course_id IS NULL
                OR current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (course_id IS NULL
                     OR current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

DROP POLICY alert_by_course ON reporting.alert;
CREATE POLICY alert_by_organization_course ON reporting.alert
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (course_id IS NULL
                OR current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (course_id IS NULL
                     OR current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));

ALTER TABLE reporting.report_template ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.report_template FORCE ROW LEVEL SECURITY;
CREATE POLICY report_template_by_organization ON reporting.report_template
    USING (current_setting('app.current_organization', true) = organization_id::text)
    WITH CHECK (current_setting('app.current_organization', true) = organization_id::text);

ALTER TABLE reporting.export_job ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.export_job FORCE ROW LEVEL SECURITY;
CREATE POLICY export_job_by_organization ON reporting.export_job
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR current_setting('app.current_organization', true) = organization_id::text)
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR current_setting('app.current_organization', true) = organization_id::text);
