package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link ObservabilityQueryRunner}: every refresh query runs in
 * a read-only transaction whose timeout is {@code market.observability.query-timeout}
 * (a JPA query hint cannot be read from a property, a transaction timeout can).
 */
class ObservabilityQueryRunnerTest {

    private TransactionDefinition run(Duration queryTimeout) {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(mock(TransactionStatus.class));
        ObservabilityProperties properties = new ObservabilityProperties();
        properties.setQueryTimeout(queryTimeout);
        ObservabilityQueryRunner runner = new ObservabilityQueryRunner(manager, properties);

        String result = runner.call(() -> "rows");

        assertThat(result).isEqualTo("rows");
        ArgumentCaptor<TransactionDefinition> captor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(manager).getTransaction(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("call: a read-only transaction timed out at the configured query timeout")
    void call_shouldUseTheConfiguredTimeoutInAReadOnlyTransaction() {
        TransactionDefinition definition = run(Duration.ofSeconds(2));

        assertThat(definition.isReadOnly()).isTrue();
        assertThat(definition.getTimeout()).isEqualTo(2);
    }

    @Test
    @DisplayName("call: a sub-second timeout rounds up to one second, never to no timeout")
    void call_shouldRoundASubSecondTimeoutUp() {
        assertThat(run(Duration.ofMillis(100)).getTimeout()).isEqualTo(1);
    }
}
