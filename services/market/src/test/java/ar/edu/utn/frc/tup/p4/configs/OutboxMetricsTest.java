package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link OutboxMetrics} (US-5219 T07).
 */
@ExtendWith(MockitoExtension.class)
class OutboxMetricsTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private SimpleMeterRegistry meterRegistry;
    private OutboxMetrics outboxMetrics;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        outboxMetrics = new OutboxMetrics(outboxEventRepository, meterRegistry);
        outboxMetrics.registerMetrics();
    }

    @Test
    @DisplayName("metric updates automatically when repository count changes")
    void gauge_shouldReflectRepositoryCount() {
        when(outboxEventRepository.countByProcessedFalseAndFailedFalse()).thenReturn(5L);
        Gauge gauge = meterRegistry.find("market.outbox.pending").gauge();
        assertThat(gauge).isNotNull();
        assertThat(gauge.value()).isEqualTo(5.0);

        when(outboxEventRepository.countByProcessedFalseAndFailedFalse()).thenReturn(2L);
        assertThat(gauge.value()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("metric returns NaN without exception if repository fails")
    void gauge_shouldReturnNaN_whenRepositoryFails() {
        when(outboxEventRepository.countByProcessedFalseAndFailedFalse())
                .thenThrow(new RuntimeException("Database down"));

        Gauge gauge = meterRegistry.find("market.outbox.pending").gauge();
        assertThat(gauge.value()).isNaN();
    }

    @Test
    @DisplayName("metric recovers the real count after a failing scrape")
    void gauge_shouldRecover_afterRepositoryFailure() {
        when(outboxEventRepository.countByProcessedFalseAndFailedFalse())
                .thenThrow(new RuntimeException("Database down"))
                .thenThrow(new RuntimeException("Database down"))
                .thenReturn(3L);
        Gauge gauge = meterRegistry.find("market.outbox.pending").gauge();

        assertThat(gauge.value()).isNaN();
        assertThat(gauge.value()).isNaN();
        assertThat(gauge.value()).isEqualTo(3.0);
    }
}
