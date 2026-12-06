package ar.edu.utn.frc.tup.p4.reporting.services.lives;

/**
 * Outcome of asking accounting-service (T08) for the lives of one student.
 */
public enum LivesLookupStatus {

    /** T08 answered the current lives. */
    FOUND,

    /** T08 answered 404 ACCOUNTING_ACCOUNT_NOT_FOUND (or still provisioning). */
    NO_ACCOUNT,

    /** T08 rejected this student (400, 409, 422, unusable body): skip it only. */
    STUDENT_REJECTED,

    /** T08 failed as a service: 5xx, timeout, 401/403, 429, other 404, no token. */
    SERVICE_UNAVAILABLE
}
