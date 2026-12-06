package ar.edu.utn.frc.tup.p4.administration.services.audit;

/**
 * Names of the administrative actions the Backoffice audits. The same name is
 * the event type on identity.audit.events and on GET /audit.
 */
public final class AuditActions {

    /** A global parameter got a new version. */
    public static final String PARAMETER_CHANGED = "PARAMETER_CHANGED";

    /** An ADMIN created a parameter definition from the catalogue (HU18). */
    public static final String PARAMETER_DEFINITION_CREATED = "PARAMETER_DEFINITION_CREATED";

    /** An ADMIN deprecated / removed a parameter definition or global parameter. */
    public static final String PARAMETER_DELETED = "PARAMETER_DELETED";

    /** A system setting (SYS-01..07) got a new value. */
    public static final String SYSTEM_SETTING_CHANGED = "SYSTEM_SETTING_CHANGED";

    /** An ADMIN created an evaluator model through T07. */
    public static final String LLM_MODEL_CREATED = "LLM_MODEL_CREATED";

    /** An ADMIN activated an evaluator model through T07. */
    public static final String LLM_MODEL_ACTIVATED = "LLM_MODEL_ACTIVATED";

    /** An ADMIN deleted an evaluator model through T07. */
    public static final String LLM_MODEL_DELETED = "LLM_MODEL_DELETED";

    /** An ADMIN created a provider credential through T07. */
    public static final String LLM_CREDENTIAL_CREATED = "LLM_CREDENTIAL_CREATED";

    /** An ADMIN removed a provider credential through T07. */
    public static final String LLM_CREDENTIAL_DELETED = "LLM_CREDENTIAL_DELETED";

    /** An ADMIN created an organization or course provider credential in T07. */
    public static final String PROVIDER_CREDENTIAL_CREATED = "PROVIDER_CREDENTIAL_CREATED";

    /** An ADMIN updated a provider credential's metadata or configuration keys in T07. */
    public static final String PROVIDER_CREDENTIAL_UPDATED = "PROVIDER_CREDENTIAL_UPDATED";

    /** An ADMIN rotated a provider credential's secret in T07. */
    public static final String PROVIDER_CREDENTIAL_SECRET_ROTATED = "PROVIDER_CREDENTIAL_SECRET_ROTATED";

    /** An ADMIN disabled a provider credential in T07. */
    public static final String PROVIDER_CREDENTIAL_DISABLED = "PROVIDER_CREDENTIAL_DISABLED";

    /** An ADMIN topped up funds on a provider credential in T07. */
    public static final String PROVIDER_CREDENTIAL_FUNDS_TOPPED_UP = "PROVIDER_CREDENTIAL_FUNDS_TOPPED_UP";

    /** An ADMIN set the funds balance on a provider credential in T07. */
    public static final String PROVIDER_CREDENTIAL_FUNDS_SET = "PROVIDER_CREDENTIAL_FUNDS_SET";

    /** An ADMIN created an alert threshold. */
    public static final String ALERT_THRESHOLD_CREATED = "ALERT_THRESHOLD_CREATED";

    /** An ADMIN changed an alert threshold. */
    public static final String ALERT_THRESHOLD_UPDATED = "ALERT_THRESHOLD_UPDATED";

    /** An ADMIN removed an alert threshold. */
    public static final String ALERT_THRESHOLD_DELETED = "ALERT_THRESHOLD_DELETED";

    /** A person requested or generated a report export. */
    public static final String REPORT_EXPORTED = "REPORT_EXPORTED";

    /** An ADMIN changed the organization's Git integration. */
    public static final String GIT_INTEGRATION_CHANGED = "GIT_INTEGRATION_CHANGED";

    /** A person manually resolved an alert. */
    public static final String ALERT_RESOLVED = "ALERT_RESOLVED";

    /** A person removed an alert. */
    public static final String ALERT_DELETED = "ALERT_DELETED";

    /** A person created a manual alert. */
    public static final String MANUAL_ALERT_CREATED = "MANUAL_ALERT_CREATED";

    /** A person removed a manual alert. */
    public static final String MANUAL_ALERT_DELETED = "MANUAL_ALERT_DELETED";

    /** Courses activated a cohort. */
    public static final String COURSE_COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Courses archived a cohort. */
    public static final String COURSE_COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Courses assigned a professor to a cohort. */
    public static final String PROFESSOR_ASSIGNED = "PROFESSOR_ASSIGNED";

    /** Courses removed a professor from a cohort. */
    public static final String PROFESSOR_UNASSIGNED = "PROFESSOR_UNASSIGNED";

    /** Courses changed the AI setting of a cohort. */
    public static final String COURSE_COHORT_AI_TOGGLED = "COURSE_COHORT_AI_TOGGLED";

    /** Prevents instantiation of the shared vocabulary. */
    private AuditActions() {
    }
}
