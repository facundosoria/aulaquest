package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

/**
 * Why a record could not be ingested (ingestion monitor, V155). Each reason
 * belongs to one {@link IngestionFailureStage}: the stored stage is always the
 * one of its reason, kept in its own column only to filter by it.
 */
public enum IngestionFailureReason {

    /** The value is not a JSON envelope the consumer can parse. */
    MALFORMED_ENVELOPE(IngestionFailureStage.ENVELOPE),

    /** The envelope has no eventId or no eventType. */
    MISSING_IDENTIFIERS(IngestionFailureStage.ENVELOPE),

    /** The envelope names no producer, so it cannot be attributed. */
    MISSING_PRODUCER(IngestionFailureStage.ENVELOPE),

    /** The organization or course does not match the trusted context. */
    ORGANIZATION_MISMATCH(IngestionFailureStage.ENVELOPE),

    /** The payload does not have the shape its event type requires. */
    INVALID_PAYLOAD(IngestionFailureStage.PAYLOAD),

    /** The handling threw (database, projection) and the retries ran out. */
    PROCESSING_ERROR(IngestionFailureStage.PROCESSING);

    /** Stage the reason belongs to. */
    @SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
    private final IngestionFailureStage stage;

    IngestionFailureReason(IngestionFailureStage failureStage) {
        this.stage = failureStage;
    }

    /**
     * Stage the reason belongs to.
     *
     * @return the stage
     */
    public IngestionFailureStage stage() {
        return stage;
    }
}
