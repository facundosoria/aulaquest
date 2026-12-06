package com.utn.tpi.roadmap.common.health;

import com.utn.tpi.roadmap.graph.resilience.GraphAvailability;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * La sonda del grafo no saca al servicio de readiness: informa el circuito y
 * el backlog pendiente por separado.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GraphHealthIndicator")
class GraphHealthIndicatorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock
    private GraphAvailability availability;

    @Mock
    private GraphSyncMarks marks;

    @Test
    void reportsUpWithThePendingBacklogWhenTheCircuitIsClosed() {
        when(availability.isOpen()).thenReturn(false);
        when(availability.state()).thenReturn("CLOSED");
        when(availability.failures()).thenReturn(0);
        when(marks.count()).thenReturn(2L);
        when(marks.oldestMarkedAt()).thenReturn(Optional.of(NOW.minusSeconds(30)));

        Health health = indicator().health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("pending", 2L)
                .containsEntry("oldestPendingAgeSeconds", 30L);
    }

    @Test
    void reportsOutOfServiceWhenTheCircuitIsOpen() {
        when(availability.isOpen()).thenReturn(true);
        when(availability.state()).thenReturn("OPEN");
        when(availability.failures()).thenReturn(3);
        when(availability.openUntil()).thenReturn(NOW.plusSeconds(30));
        when(marks.count()).thenReturn(1L);
        when(marks.oldestMarkedAt()).thenReturn(Optional.empty());

        Health health = indicator().health();

        assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
        assertThat(health.getDetails()).containsEntry("circuit", "OPEN")
                .containsEntry("consecutiveFailures", 3);
    }

    private GraphHealthIndicator indicator() {
        return new GraphHealthIndicator(availability, marks, Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
