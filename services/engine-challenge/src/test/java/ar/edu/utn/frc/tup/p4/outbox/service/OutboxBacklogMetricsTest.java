package ar.edu.utn.frc.tup.p4.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OutboxBacklogMetricsTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 14, 12, 0);

    @Test
    @DisplayName("reports the publishable backlog, its oldest age and the stale claims")
    void reportsTheBacklog() {
        OutboxEventRepository events = mock(OutboxEventRepository.class);
        when(events.countPublishable(NOW)).thenReturn(4L);
        when(events.countStalePublishingClaims(NOW.minusSeconds(OutboxPublisher.STALE_CLAIM_THRESHOLD_SECONDS)))
                .thenReturn(2L);
        when(events.findOldestPublishableDueAt(NOW)).thenReturn(NOW.minusMinutes(8));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new OutboxBacklogMetrics(events, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC))
                .bindTo(registry);

        assertThat(registry.get(OutboxBacklogMetrics.PENDING_METRIC).gauge().value()).isEqualTo(4.0);
        assertThat(registry.get(OutboxBacklogMetrics.OLDEST_AGE_SECONDS_METRIC).gauge().value())
                .isEqualTo(Duration.ofMinutes(8).toSeconds());
        assertThat(registry.get(OutboxBacklogMetrics.STALE_PUBLISHING_METRIC).gauge().value()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("reports an empty backlog as zeros")
    void reportsAnEmptyBacklog() {
        OutboxEventRepository events = mock(OutboxEventRepository.class);
        when(events.findOldestPublishableDueAt(NOW)).thenReturn(null);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new OutboxBacklogMetrics(events, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC))
                .bindTo(registry);

        assertThat(registry.get(OutboxBacklogMetrics.PENDING_METRIC).gauge().value()).isZero();
        assertThat(registry.get(OutboxBacklogMetrics.OLDEST_AGE_SECONDS_METRIC).gauge().value()).isZero();
        assertThat(registry.get(OutboxBacklogMetrics.STALE_PUBLISHING_METRIC).gauge().value()).isZero();
    }

    @Test
    @DisplayName("reads the backlog once per refresh window, whatever the scrape frequency")
    void readsTheBacklogOncePerRefreshWindow() {
        MutableClock clock = new MutableClock(NOW);
        OutboxEventRepository events = mock(OutboxEventRepository.class);
        when(events.countPublishable(any())).thenReturn(1L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new OutboxBacklogMetrics(events, clock).bindTo(registry);

        registry.get(OutboxBacklogMetrics.PENDING_METRIC).gauge().value();
        clock.advance(Duration.ofSeconds(OutboxBacklogMetrics.REFRESH_SECONDS));
        registry.get(OutboxBacklogMetrics.OLDEST_AGE_SECONDS_METRIC).gauge().value();
        verify(events, times(1)).countPublishable(any());

        clock.advance(Duration.ofSeconds(1));
        registry.get(OutboxBacklogMetrics.STALE_PUBLISHING_METRIC).gauge().value();
        verify(events, times(2)).countPublishable(any());
        verify(events, times(2)).findOldestPublishableDueAt(any());
        verify(events, times(2)).countStalePublishingClaims(any());
    }

    /** Clock the test advances to cross the refresh window. */
    private static final class MutableClock extends Clock {
        private LocalDateTime now;

        MutableClock(LocalDateTime now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.toInstant(ZoneOffset.UTC);
        }
    }
}
