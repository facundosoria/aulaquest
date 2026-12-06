package ar.edu.utn.frc.tup.p4.administration.services.audit;

/**
 * Kinds of entity an administrative audit entry can be about: the
 * {@code entity_type} of GET /audit (HU20, S3-13). The front reads them to
 * name and group the entries, so they are a closed vocabulary.
 */
public final class AuditEntityTypes {

    /** A global parameter PAR-XX, read from the parameter history. */
    public static final String GLOBAL_PARAMETER = "GLOBAL_PARAMETER";

    /** A parameter definition of the catalogue (HU18); served once V35 lands. */
    public static final String PARAMETER_DEFINITION = "PARAMETER_DEFINITION";

    /** A system setting SYS-XX (HU19); served once its history is stored. */
    public static final String SYSTEM_SETTING = "SYSTEM_SETTING";

    /** An evaluator model governed through T07. */
    public static final String LLM_MODEL = "LLM_MODEL";

    /** A provider credential governed through T07, never its secret. */
    public static final String LLM_CREDENTIAL = "LLM_CREDENTIAL";

    /** A global or course-scoped indicator threshold. */
    public static final String ALERT_THRESHOLD = "ALERT_THRESHOLD";

    /** A requested or generated report export. */
    public static final String REPORT_EXPORT = "REPORT_EXPORT";

    /** The organization's Git integration configuration. */
    public static final String GIT_INTEGRATION = "GIT_INTEGRATION";

    /** An automatically evaluated alert. */
    public static final String ALERT = "ALERT";

    /** A manually created alert. */
    public static final String MANUAL_ALERT = "MANUAL_ALERT";

    /** A course cohort governed by Courses (T02). */
    public static final String COURSE_COHORT = "COURSE_COHORT";

    /** Prevents instantiation of the shared vocabulary. */
    private AuditEntityTypes() {
    }
}
