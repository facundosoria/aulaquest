package ar.edu.utn.frc.tup.p4.models.enums;

/** Administrative follow-up independent of the purchase state. */
public enum OrderReviewReason {
    /** Accounting could not establish the hold outcome before the cutoff. */
    HOLD_VERIFICATION_UNRESOLVED,
    /** Historical purchase lacks the original UUID needed for revocation. */
    REVOKE_IDENTITY_UNRESOLVED,
    /** Accounting credited fewer lives than were purchased (US-7697 T08). */
    LIFE_CREDIT_SHORTFALL,
    /** Accounting reported that remote item revocation failed (US-7697 T05). */
    ITEM_REVOKE_FAILED
}
