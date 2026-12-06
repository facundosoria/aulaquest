package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.util.backoff.BackOffExecution;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import org.springframework.dao.DataAccessResourceFailureException;

class PracticalContentConsumerRetryAlertTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ConsumerRecord<String, String> record = new ConsumerRecord<>("challenges.events", 0, 7L, "k", "v");

    @Test
    void failuresBeforeTheTenthDeliveryAreNotAlerts() {
        PracticalContentConsumerConfig.alertOnRetry(meters, record, new IllegalStateException("db down"),
                PracticalContentConsumerConfig.ALERT_ATTEMPT - 1);

        assertThat(meters.counter(PracticalContentConsumerConfig.ALERT_METRIC).count()).isZero();
    }

    @Test
    void everyFailureFromTheTenthDeliveryIsCounted() {
        PracticalContentConsumerConfig.alertOnRetry(meters, record, new IllegalStateException("db down"),
                PracticalContentConsumerConfig.ALERT_ATTEMPT);
        PracticalContentConsumerConfig.alertOnRetry(meters, record, new IllegalStateException("db down"),
                PracticalContentConsumerConfig.ALERT_ATTEMPT + 1);

        assertThat(meters.counter(PracticalContentConsumerConfig.ALERT_METRIC).count()).isEqualTo(2.0);
    }
    @Test
    void aPersistentStateFailureExhaustsRetriesForDurableParking() {
        BackOffExecution execution = PracticalContentConsumerConfig.retryBackOff(
                new IllegalStateException("invalid persisted state")).start();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isEqualTo(BackOffExecution.STOP);
    }

    @Test
    void aConstraintViolationGetsTheBoundedRetriesOfAnInsertRace() {
        BackOffExecution execution = PracticalContentConsumerConfig.retryBackOff(
                new org.springframework.dao.DataIntegrityViolationException("duplicate key")).start();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isPositive();
        assertThat(execution.nextBackOff()).isEqualTo(BackOffExecution.STOP);
    }

    @Test
    void anUnavailableDatabaseKeepsItsExponentialRetryBudget() {
        BackOffExecution execution = PracticalContentConsumerConfig.retryBackOff(
                new DataAccessResourceFailureException("database offline")).start();
        for (int delivery = 0; delivery < 20; delivery++) {
            assertThat(execution.nextBackOff()).isPositive();
        }
    }

    @Test
    void aCoursesOutageWithoutCauseKeepsRetryingUntilCoursesRecovers() {
        BackOffExecution execution = PracticalContentConsumerConfig.retryBackOff(
                new IllegalStateException("closure failed", new CourseServiceUnavailableException())).start();
        for (int delivery = 0; delivery < 20; delivery++) {
            assertThat(execution.nextBackOff()).isPositive();
        }
    }
}
