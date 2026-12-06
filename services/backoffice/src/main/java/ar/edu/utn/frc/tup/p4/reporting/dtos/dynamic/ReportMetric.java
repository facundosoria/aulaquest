package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

/**
 * Metrics a dynamic report can compute (US-15), as a closed allow-list.
 * Free expressions are never accepted. Each constant maps to a row of the
 * initial metric catalog; the catalog owner adds its source and
 * availability when implementing it.
 */
public enum ReportMetric {

    /** Students with activity in the period (T03). */
    ACTIVE_STUDENTS,

    /** Challenge activity per week (T03). */
    WEEKLY_ACTIVITY,

    /** Resolution pace, KPI-07: challenges passed per active student per week (T03). */
    RESOLUTION_PACE,

    /** Share of the settled challenges that were passed (T03). */
    APPROVAL_RATE,

    /** Share of the settled challenges failed with no attempts left (T03). */
    FAILURE_RATE,

    /** Average challenge resolution time (T03). */
    AVG_RESOLUTION_TIME,

    /** Share of attempts that used the AI tutor (T03). */
    AI_TUTOR_USAGE,

    /** XP earned, approximated from T03 (T10 owns the exact XP). */
    XP_EARNED,

    /** Distribution of students by risk level (HU11). */
    RISK_DISTRIBUTION,

    /** Share of 4-5 star survey answers (T02, aggregated only). */
    CSAT_SATISFIED_PCT,

    /** Share of 1-2 star survey answers (T02, aggregated only). */
    CSAT_DETRACTOR_PCT,

    /** Survey answers received (T02, aggregated only). */
    SURVEY_RESPONSES,

    /** Explicit survey abstentions (T02, aggregated only). */
    SURVEY_ABSTENTIONS,

    /** Students promoted (T10, pending contract). */
    PROMOTION_RATE,

    /** Students who dropped out (T10, pending contract). */
    DROPOUT_RATE,

    /** Late submissions of each course (T05, attempt summary by REST). */
    LATE_SUBMISSIONS
}
