package ar.edu.utn.frc.tup.p4.services.impl;

import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.NetworkException;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaProducerException;

import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit test for {@link OutboxRetryPolicy}: which failures are
 * interrupts and which are a closed producer.
 */
class OutboxRetryPolicyTest {

    @Test
    @DisplayName("isInterrupt: a self-referencing cause chain terminates")
    void isInterrupt_shouldTerminate_whenCauseLoops() {
        RuntimeException loop = new RuntimeException("loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        assertThat(OutboxRetryPolicy.isInterrupt(loop)).isFalse();
    }

    @Test
    @DisplayName("isInterrupt: thread interrupts and Kafka interrupt exceptions are interrupts, direct or wrapped")
    void isInterrupt_shouldDetectInterruptsInTheCauseChain() {
        try {
            assertThat(OutboxRetryPolicy.isInterrupt(new InterruptedException("stop"))).isTrue();
            assertThat(OutboxRetryPolicy.isInterrupt(new InterruptException("stop"))).isTrue();
            assertThat(OutboxRetryPolicy.isInterrupt(new ExecutionException(new InterruptException("stop"))))
                    .isTrue();
            assertThat(OutboxRetryPolicy.isInterrupt(new RuntimeException(new InterruptedException("stop"))))
                    .isTrue();
            assertThat(OutboxRetryPolicy.isInterrupt(new NetworkException("net"))).isFalse();
            assertThat(OutboxRetryPolicy.isInterrupt(new TimeoutException("ack"))).isFalse();
        } finally {
            // The Kafka InterruptException constructor re-sets the interrupt flag of this thread.
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("isProducerClosed: the verified Kafka closed-producer errors are detected, direct or wrapped")
    void isProducerClosed_shouldDetectTheKafkaClosedProducerErrors() {
        // Strings verified in kafka-clients 4.1.1: KafkaProducer.throwIfProducerClosed,
        // RecordAccumulator (append after close, abortBatches on a forced close).
        Throwable direct = new IllegalStateException("Cannot perform operation after producer has been closed");
        Throwable duringSend = new KafkaException("Producer closed while send in progress");
        Throwable forced = new KafkaException("Producer is closed forcefully.");

        assertThat(OutboxRetryPolicy.isProducerClosed(direct)).isTrue();
        assertThat(OutboxRetryPolicy.isProducerClosed(duringSend)).isTrue();
        assertThat(OutboxRetryPolicy.isProducerClosed(forced)).isTrue();
        assertThat(OutboxRetryPolicy.isProducerClosed(new ExecutionException(duringSend))).isTrue();
        assertThat(OutboxRetryPolicy.isProducerClosed(
                new ExecutionException(new KafkaProducerException(null, "send failed", direct)))).isTrue();
    }

    @Test
    @DisplayName("isProducerClosed: other errors, even with a similar type or message, are not a closed producer")
    void isProducerClosed_shouldBeFalse_forOtherErrors() {
        Set<Throwable> others = Set.of(new IllegalStateException("producer closed"),
                new IllegalStateException("Kafka is down"),
                new KafkaException("Failed to construct kafka producer"),
                new RuntimeException("Producer closed while send in progress"),
                new NetworkException("Producer closed while send in progress"),
                new RecordTooLargeException("too big"), new TimeoutException("no ack"),
                new ExecutionException(new RecordTooLargeException("too big")));

        assertThat(others).hasSize(8).allSatisfy(error ->
                assertThat(OutboxRetryPolicy.isProducerClosed(error)).as(error.toString()).isFalse());
    }

    @Test
    @DisplayName("isProducerClosed: respects the walk cap and terminates on a looping chain")
    void isProducerClosed_shouldRespectTheWalkCap_andTerminateOnALoop() {
        Throwable deep = new IllegalStateException("Cannot perform operation after producer has been closed");
        for (int i = 0; i < OutboxRetryPolicy.MAX_CAUSE_DEPTH; i++) {
            deep = new RuntimeException("wrapper " + i, deep);
        }
        RuntimeException loop = new RuntimeException("loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        assertThat(OutboxRetryPolicy.isProducerClosed(deep)).isFalse();
        assertThat(OutboxRetryPolicy.isProducerClosed(loop)).isFalse();
    }
}
