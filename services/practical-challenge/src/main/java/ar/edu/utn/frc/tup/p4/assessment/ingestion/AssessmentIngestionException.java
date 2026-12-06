package ar.edu.utn.frc.tup.p4.assessment.ingestion;

/** A typed failure for the assessment ingestion boundary. */
@SuppressWarnings("PMD.CommentSize")
public class AssessmentIngestionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Stable failure category returned to the HTTP boundary. */
    private final AssessmentIngestionFailure failureCategory;

    /** Last event-chain sequence accepted by the store, for a client chain-break resync. */
    private final Long acceptedSeq;

    /** Hash at {@link #lastAcceptedSeq}. */
    private final String acceptedClientHash;

    /** Last accepted receipt hash, echoed by the client in its next batch. */
    private final String acceptedServerReceiptHash;

    /**
     * Creates an ingestion failure.
     *
     * @param category stable failure category
     */
    public AssessmentIngestionException(AssessmentIngestionFailure category) {
        super(category.name());
        this.failureCategory = category;
        this.acceptedSeq = null;
        this.acceptedClientHash = null;
        this.acceptedServerReceiptHash = null;
    }

    /**
     * Creates a failure with its underlying persistence cause.
     *
     * @param category stable failure category
     * @param cause underlying exception
     */
    public AssessmentIngestionException(AssessmentIngestionFailure category, Throwable cause) {
        super(category.name(), cause);
        this.failureCategory = category;
        this.acceptedSeq = null;
        this.acceptedClientHash = null;
        this.acceptedServerReceiptHash = null;
    }

    /**
     * Creates a chain-position refusal that the client can use to resynchronize without rewriting
     * its locally signed event history.
     *
     * @param category replay or chain-break category
     * @param lastAcceptedSequence last client event sequence accepted by the store
     * @param acceptedHash hash of the last accepted client event
     * @param receiptHash hash of the last accepted server receipt
     */
    public AssessmentIngestionException(AssessmentIngestionFailure category, long lastAcceptedSequence,
            String acceptedHash, String receiptHash) {
        super(category.name());
        this.failureCategory = category;
        this.acceptedSeq = lastAcceptedSequence;
        this.acceptedClientHash = acceptedHash;
        this.acceptedServerReceiptHash = receiptHash;
    }

    /**
     * Returns the stable failure category.
     *
     * @return ingestion failure
     */
    public AssessmentIngestionFailure category() {
        return failureCategory;
    }

    /** @return last accepted sequence, present for a chain-position refusal */
    public Long lastAcceptedSeq() {
        return acceptedSeq;
    }

    /** @return last accepted client-chain hash, present for a chain-position refusal */
    public String lastAcceptedHash() {
        return acceptedClientHash;
    }

    /** @return last accepted server-receipt hash, present for a chain-position refusal */
    public String lastReceiptHash() {
        return acceptedServerReceiptHash;
    }
}
