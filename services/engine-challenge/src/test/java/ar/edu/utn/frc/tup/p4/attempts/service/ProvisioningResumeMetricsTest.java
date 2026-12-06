package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ProvisioningResumeMetricsTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-12T12:00:00Z"), ZoneOffset.UTC);

    @Test
    @DisplayName("counts the openings past the provisioning age that wait to be resumed")
    void countsOpeningsPastTheProvisioningAge() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptExpirationProperties expiration = mock(AttemptExpirationProperties.class);
        when(expiration.getSyncProvisioningTimeout()).thenReturn(Duration.ofMinutes(15));
        when(attempts.countSyncProvisioningPendingResume(LocalDateTime.parse("2026-11-12T11:45:00"))).thenReturn(3L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new ProvisioningResumeMetrics(attempts, expiration, clock).bindTo(registry);

        assertThat(registry.get(ProvisioningResumeMetrics.PENDING_RESUME_METRIC).gauge().value()).isEqualTo(3.0);
    }

    @Test
    @DisplayName("reports zero when the stale sweep is disabled")
    void reportsZeroWithoutAProvisioningAge() {
        AttemptExpirationProperties expiration = mock(AttemptExpirationProperties.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new ProvisioningResumeMetrics(mock(AttemptRepository.class), expiration, clock).bindTo(registry);

        assertThat(registry.get(ProvisioningResumeMetrics.PENDING_RESUME_METRIC).gauge().value()).isZero();
    }
}
