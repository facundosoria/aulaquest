package ar.edu.utn.frc.tup.p4.assessment.ingestion;

/**
 * Stable reason codes of the BATCH_REJECTED evidence (CON-108, ING-013). The five original
 * codes of the contract plus the session and idempotency verdicts the ingestion boundary
 * distinguishes; every rejection category maps to exactly one code.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AssessmentRejectionReason {
    /** Event or batch shape is malformed, including a tampered batch hash. */
    MALFORMED,
    /** Ed25519 signature is invalid for the registered device key. */
    SIGNATURE_INVALID,
    /** Batch or event exceeds a CON-204 size limit. */
    TOO_LARGE,
    /** Sequence range has already been accepted under another batch id. */
    REPLAY,
    /** Event chain does not continue from the accepted session head. */
    CHAIN_BREAK,
    /** Token session id differs from the route or submitted batch. */
    SESSION_MISMATCH,
    /** Supplied key id is not the one paired to the session. */
    DEVICE_KEY_MISMATCH,
    /** Session is not active and outside its flush grace. */
    SESSION_NOT_ACTIVE,
    /** Batch id was reused with different content. */
    IDEMPOTENCY_CONFLICT,
    /** Event id was already used by another accepted event. */
    EVENT_ID_CONFLICT,
    /** The student workspace was not ready yet when the batch arrived. */
    WORKSPACE_NOT_READY;

    /**
     * Maps an ingestion failure to its rejection code. A batch hash that does not match its
     * content is a tampered batch, so it is recorded as MALFORMED.
     *
     * @param failure the stable ingestion failure
     * @return the reason code of the rejection evidence
     */
    public static AssessmentRejectionReason of(AssessmentIngestionFailure failure) {
        return switch (failure) {
            case MALFORMED, BATCH_HASH_INVALID -> MALFORMED;
            case SIGNATURE_INVALID -> SIGNATURE_INVALID;
            case BATCH_TOO_LARGE -> TOO_LARGE;
            case REPLAY -> REPLAY;
            case CHAIN_BREAK -> CHAIN_BREAK;
            case SESSION_MISMATCH -> SESSION_MISMATCH;
            case DEVICE_KEY_MISMATCH -> DEVICE_KEY_MISMATCH;
            case SESSION_NOT_ACTIVE -> SESSION_NOT_ACTIVE;
            case IDEMPOTENCY_CONFLICT -> IDEMPOTENCY_CONFLICT;
            case EVENT_ID_CONFLICT -> EVENT_ID_CONFLICT;
            case WORKSPACE_NOT_READY -> WORKSPACE_NOT_READY;
        };
    }
}
