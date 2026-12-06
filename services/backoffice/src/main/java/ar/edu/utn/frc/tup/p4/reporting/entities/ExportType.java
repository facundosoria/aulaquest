package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Type of report to export.
 */
public enum ExportType {
    /** Cohort summary report. */
    COHORT_SUMMARY,
    /** Teacher panel overview report. */
    TEACHER_PANEL,
    /** Dynamic metrics report. */
    DYNAMIC_METRICS,
    /** Global parameters audit trail report. */
    PARAMETERS_AUDIT,
    /** LLM / AI consumption metrics report. */
    AI_CONSUMPTION_METRICS,
    /** Students identified at academic risk report. */
    STUDENTS_AT_RISK,
    /**
     * Platform-level summary of one organization: its courses and the period asked.
     * Only a platform administrator may request it, for an explicit organization.
     */
    ORGANIZATION_SUMMARY
}
