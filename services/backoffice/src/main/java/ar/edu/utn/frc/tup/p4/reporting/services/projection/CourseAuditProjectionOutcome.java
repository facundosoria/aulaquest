package ar.edu.utn.frc.tup.p4.reporting.services.projection;

/** Result of projecting one parsed course governance action. */
public enum CourseAuditProjectionOutcome {
    /** The action was recorded in the caller's transaction. */
    RECORDED,
    /** The logical consumer or audit store already knows this event. */
    DUPLICATE,
    /** Disabled without any persistence or lookup side effects. */
    DISABLED
}
