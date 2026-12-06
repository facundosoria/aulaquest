package ar.edu.utn.frc.tup.p4.reporting.exceptions;

/**
 * A malformed record could not be written to its Dead Letter Topic (US-08 T4).
 * Thrown so the consumer transaction rolls back and the offset is not committed.
 */
public class DeadLetterPublishException extends RuntimeException {

    /** Serialization version of this exception. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a failed or timed-out DLT send.
     *
     * @param dltTopic Dead Letter Topic the record was sent to
     * @param cause failure reported by the Kafka producer
     */
    public DeadLetterPublishException(String dltTopic, Throwable cause) {
        super("Could not publish to " + dltTopic, cause);
    }
}
