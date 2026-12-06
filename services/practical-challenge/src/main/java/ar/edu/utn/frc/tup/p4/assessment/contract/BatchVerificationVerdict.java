package ar.edu.utn.frc.tup.p4.assessment.contract;

/** First failure found while verifying a client batch before ingestion. */
public enum BatchVerificationVerdict {
    /** Batch envelope, event hashes and signature all verify. */
    VALID,
    /** Batch shape or one of its event chains is malformed. */
    MALFORMED,
    /** Batch or event payload exceeds a CON-204 limit. */
    BATCH_TOO_LARGE,
    /** The supplied batchHash does not match the canonical batch inputs. */
    BATCH_HASH_INVALID,
    /** The Ed25519 signature does not match the registered device key. */
    SIGNATURE_INVALID
}
