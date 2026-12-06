package ar.edu.utn.frc.tup.p4.administration.services.audit;

/** Stable source names used by audit projections. */
public final class AuditSources {

    /** Governance events published by Courses (T02). */
    public static final String COURSE_SERVICE = "course-service";

    /** Provider credential audit events published by LLM (T07). */
    public static final String LLM_SERVICE = "llm-service";

    /** Prevents instantiation of the source vocabulary. */
    private AuditSources() {
    }
}
