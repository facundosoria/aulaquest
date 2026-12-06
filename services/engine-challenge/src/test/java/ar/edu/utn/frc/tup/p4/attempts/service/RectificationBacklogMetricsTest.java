package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RectificationBacklogMetricsTest {

    @Test
    @DisplayName("operator-only rectifications are counted per state when scraped")
    void countsUnresolvedRowsPerState() {
        AttemptResultPropagationRepository propagations = mock(AttemptResultPropagationRepository.class);
        when(propagations.countByStatus(AttemptResultPropagationEntity.HELD)).thenReturn(2L);
        when(propagations.countByStatus(AttemptResultPropagationEntity.AWAITING_SETTLEMENT)).thenReturn(5L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new RectificationBacklogMetrics(propagations).bindTo(registry);

        assertThat(registry.get(RectificationBacklogMetrics.UNRESOLVED_METRIC).tag("status", "HELD").gauge().value())
                .isEqualTo(2.0);
        assertThat(registry.get(RectificationBacklogMetrics.UNRESOLVED_METRIC)
                .tag("status", "AWAITING_SETTLEMENT").gauge().value()).isEqualTo(5.0);
    }
}
