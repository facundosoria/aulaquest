package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Indicators monitored by configurable alerts in reporting (HU14).
 */
public enum AlertIndicator {
    /** Failure rate percentage of challenges in a cohort. */
    FAILURE_RATE,

    /** Consecutive inactive days without student activity. */
    INACTIVITY_DAYS,

    /** High risk students percentage in a cohort. */
    HIGH_RISK_STUDENTS_RATE,

    /** Student dropout rate in a cohort. */
    DROPOUT_RATE,

    /** Satisfaction CSAT KPI percentage. */
    CSAT_SATISFACTION,

    /** Detractors CSAT KPI percentage. */
    CSAT_DETRACTORS
}
