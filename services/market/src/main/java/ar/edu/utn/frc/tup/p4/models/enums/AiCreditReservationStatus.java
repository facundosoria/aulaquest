package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Reservation status of an AI credit order in LLM service.
 */
public enum AiCreditReservationStatus {

    /**
     * Initial state before contacting LLM service or while a request is in flight.
     */
    PENDING,

    /**
     * Reservation successfully confirmed by LLM service.
     */
    RESERVED,

    /**
     * Reservation rejected by LLM service (e.g. pool exhausted or closed).
     */
    REJECTED,

    /**
     * Reservation cancelled after hold release, expiration or rejection.
     */
    CANCELLED,

    /**
     * Credits delivered and credited to the student.
     */
    DELIVERED,

    /**
     * Inconsistency detected requiring manual intervention.
     */
    RECONCILIATION_REQUIRED
}
