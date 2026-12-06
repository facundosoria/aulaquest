package ar.edu.utn.frc.tup.p4.entities;

/**
 * Types of sections in an academic evaluation survey.
 */
public enum SurveySectionType {

    /** General section applied to the course or subject. */
    GENERAL,

    /** Section repeated dynamically for each professor assigned to the cohort. */
    PER_PROFESSOR,

    /** Student self-assessment section. */
    STUDENT_SELF_ASSESSMENT,

    /** Open qualitative feedback and comments section. */
    COMMENTS
}
