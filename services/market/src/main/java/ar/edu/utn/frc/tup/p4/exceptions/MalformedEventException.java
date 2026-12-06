package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a consumed Kafka message cannot be parsed into a valid
 * {@code EventEnvelope} — malformed JSON or a missing required envelope
 * field (US-138 T07, saga-messaging spec: "Envelope shape"). Registered as
 * non-retryable in {@code KafkaConfig} (KD8): a message that raises this
 * exception is routed straight to the dead-letter topic, without consuming
 * any of the consumer's bounded retry attempts.
 */
public class MalformedEventException extends RuntimeException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive message.
     *
     * @param message descriptive explanation of the parse/validation failure
     */
    public MalformedEventException(String message) {
        super(message);
    }

    /**
     * Constructs the exception with a descriptive message and underlying cause.
     *
     * @param message descriptive explanation of the parse/validation failure
     * @param cause underlying cause of the failure
     */
    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
