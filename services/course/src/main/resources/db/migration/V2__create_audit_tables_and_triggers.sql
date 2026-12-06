-- Generic transactional audit for every operational table.
-- snapshot stores the exact row, including JSONB settings and generated UUIDs.

CREATE TABLE system_parameter_audit (
    version UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    operation VARCHAR(10) NOT NULL CHECK (operation IN ('INSERT', 'UPDATE', 'DELETE')),
    audit_datetime TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    record_id UUID,
    snapshot JSONB NOT NULL
);

CREATE TABLE institution_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_base_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_cohort_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_integration_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_cohort_professor_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE student_roster_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE enrollment_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE class_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE attendance_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE cohort_group_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE cohort_group_member_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_section_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE course_activity_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE activity_restriction_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);
CREATE TABLE student_activity_completion_audit (LIKE system_parameter_audit INCLUDING DEFAULTS);

CREATE FUNCTION audit_operational_row() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
    row_snapshot JSONB;
    row_id UUID;
    audit_table NAME;
BEGIN
    IF TG_OP = 'DELETE' THEN
        row_snapshot := to_jsonb(OLD);
        row_id := OLD.id;
    ELSE
        row_snapshot := to_jsonb(NEW);
        row_id := NEW.id;
    END IF;

    audit_table := TG_TABLE_NAME || '_audit';
    EXECUTE format(
        'INSERT INTO %I (operation, record_id, snapshot) VALUES ($1, $2, $3)',
        audit_table
    ) USING TG_OP, row_id, row_snapshot;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

DO $$
DECLARE
    table_name NAME;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'system_parameter',
        'institution',
        'course_base',
        'course_cohort',
        'course_integration',
        'course_cohort_professor',
        'student_roster',
        'enrollment',
        'class',
        'attendance',
        'cohort_group',
        'cohort_group_member',
        'course_section',
        'course_activity',
        'activity_restriction',
        'student_activity_completion'
    ]
    LOOP
        EXECUTE format(
            'CREATE TRIGGER trg_%I_audit
             AFTER INSERT OR UPDATE OR DELETE ON %I
             FOR EACH ROW EXECUTE FUNCTION audit_operational_row()',
            table_name,
            table_name
        );
    END LOOP;
END;
$$;
