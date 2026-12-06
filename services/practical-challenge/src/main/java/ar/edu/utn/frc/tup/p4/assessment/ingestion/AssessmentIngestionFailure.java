package ar.edu.utn.frc.tup.p4.assessment.ingestion;

/** Stable application failure categories used by the HTTP Problem Details adapter. */
@SuppressWarnings("PMD.CommentSize")
public enum AssessmentIngestionFailure {
    /** Event or batch shape is malformed. */
    MALFORMED,
    /** Supplied batch hash differs from the canonical batch hash. */
    BATCH_HASH_INVALID,
    /** Ed25519 signature is invalid for the registered device key. */
    SIGNATURE_INVALID,
    /** Token session id differs from the route or submitted batch. */
    SESSION_MISMATCH,
    /** Supplied key id is not the one paired to the session. */
    DEVICE_KEY_MISMATCH,
    /** Session is not active and outside its flush grace. */
    SESSION_NOT_ACTIVE,
    /** Event chain does not continue from the accepted session head. */
    CHAIN_BREAK,
    /** Batch id was reused with different content. */
    IDEMPOTENCY_CONFLICT,
    /** Event id was already used by another accepted event. */
    EVENT_ID_CONFLICT,
    /** Sequence range has already been accepted under another batch id. */
    REPLAY,
    /** Batch or event exceeds a CON-204 size limit. */
    BATCH_TOO_LARGE,
    /** The student workspace is still being prepared (or its provisioning failed): evidence is refused. */
    WORKSPACE_NOT_READY
}
