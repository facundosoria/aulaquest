package ar.edu.utn.frc.tup.p4.entities;

/**
 * Where the invitation of a roster entry stands. The order of the constants is
 * the order of progress: a status only moves forward, never back.
 */
public enum InvitationStatus {

    /** Nobody invited this entry yet: the cohort is a draft, or it was added late. */
    NOT_INVITED,

    /** Asked for, but the users service has not confirmed it received it. */
    PENDING_SEND,

    /** The users service accepted it and handed the mail to Notifications. */
    QUEUED,

    /** Notifications reported the mail accepted by the relay. */
    SENT,

    /** The mail could not be sent, or the invitation could not be published. */
    FAILED,

    /** The mailbox rejected the mail after the relay accepted it. */
    BOUNCED,

    /** The student confirmed the email and still has to enter the code. */
    REGISTERED,

    /** The student is enrolled in the cohort. */
    ENROLLED,

    /** The student ran out of attempts to enter the course code. */
    LOCKED,

    /** The users service will not invite this entry; see the skip reason. */
    SKIPPED
}
