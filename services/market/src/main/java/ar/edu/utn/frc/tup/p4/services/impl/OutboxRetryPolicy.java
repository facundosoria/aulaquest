package ar.edu.utn.frc.tup.p4.services.impl;

import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.InterruptException;

/**
 * Decisions of the outbox relay about a failed send (RB5): whether it was an
 * interrupt or a closed producer, neither of which counts as a failed
 * attempt. Static and side-effect free so each rule is testable without a
 * broker or a database.
 */
final class OutboxRetryPolicy {

    /**
     * Most causes inspected in one chain; also stops a self-referencing
     * chain.
     */
    static final int MAX_CAUSE_DEPTH = 10;

    /**
     * Raised by {@code KafkaProducer} for any call made after
     * {@code close()} (kafka-clients 4.1.1, {@code throwIfProducerClosed}).
     */
    private static final String CLOSED_PRODUCER_MESSAGE = "Cannot perform operation after producer has been closed";

    /**
     * Raised by {@code RecordAccumulator} when the producer closes while a
     * send is in progress (kafka-clients 4.1.1).
     */
    private static final String CLOSED_WHILE_SENDING_MESSAGE = "Producer closed while send in progress";

    /**
     * Completes the pending sends when the producer closes forcefully
     * ({@code RecordAccumulator.abortBatches}, kafka-clients 4.1.1).
     */
    private static final String CLOSED_FORCEFULLY_MESSAGE = "Producer is closed forcefully.";

    /**
     * Utility class.
     */
    private OutboxRetryPolicy() {
    }

    /**
     * Tells whether the send ended because the thread was interrupted: an
     * {@link InterruptedException} or a Kafka {@link InterruptException} in
     * the cause chain. An interrupt is not a failed attempt (RB5).
     *
     * @param failure what made the send fail
     * @return {@code true} when the failure is an interrupt
     */
    static boolean isInterrupt(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof InterruptedException || current instanceof InterruptException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Tells whether the send failed because the producer was closed, which
     * happens when the application shuts down during a rollout. Kafka
     * exposes no dedicated type: the producer raises an
     * {@link IllegalStateException} and a plain {@link KafkaException} with
     * fixed messages (kafka-clients 4.1.1), so type and exact message are
     * matched together, anywhere in the cause chain. Like an interrupt, it is
     * not a failed attempt of the row (RB5).
     *
     * <p>Re-check these messages on every kafka-clients upgrade:
     * {@code OutboxRetryPolicyRealKafkaTest} raises the real exceptions and
     * fails if they drift.</p>
     *
     * @param failure what made the send fail
     * @return {@code true} when the failure is a closed producer
     */
    static boolean isProducerClosed(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (isClosedProducerError(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isClosedProducerError(Throwable error) {
        if (error instanceof IllegalStateException) {
            return CLOSED_PRODUCER_MESSAGE.equals(error.getMessage());
        }
        return error.getClass() == KafkaException.class
                && (CLOSED_WHILE_SENDING_MESSAGE.equals(error.getMessage())
                        || CLOSED_FORCEFULLY_MESSAGE.equals(error.getMessage()));
    }
}
