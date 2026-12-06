-- V154: scope manual alerts by organization. V46 created reporting.manual_alert with a course-only
-- policy, so a person who reads the reports of the whole organization (current_course = 'ALL') saw
-- the alerts of every organization. As in V150 the column has no default and no backfill: a write
-- without organization fails instead of landing in another tenant, and databases that already hold
-- manual alerts must be recreated.

ALTER TABLE reporting.manual_alert
    ADD COLUMN organization_id UUID NOT NULL;

CREATE INDEX idx_manual_alert_organization_created
    ON reporting.manual_alert (organization_id, created_at DESC);

DROP POLICY manual_alert_by_course ON reporting.manual_alert;
CREATE POLICY manual_alert_by_organization_course ON reporting.manual_alert
    USING (current_setting('app.current_organization', true) = 'SYSTEM'
           OR (current_setting('app.current_organization', true) = organization_id::text
           AND (current_setting('app.current_course', true) = 'ALL'
                OR current_setting('app.current_course', true) = course_id)))
    WITH CHECK (current_setting('app.current_organization', true) = 'SYSTEM'
                OR (current_setting('app.current_organization', true) = organization_id::text
                AND (current_setting('app.current_course', true) = 'ALL'
                     OR current_setting('app.current_course', true) = course_id)));
