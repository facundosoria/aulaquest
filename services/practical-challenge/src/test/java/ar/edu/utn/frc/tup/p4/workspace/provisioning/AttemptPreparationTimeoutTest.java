package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttemptPreparationTimeoutTest {

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptTechnicalAbortService aborts = mock(AttemptTechnicalAbortService.class);
    private final AttemptCleanupService cleanups = mock(AttemptCleanupService.class);
    private final AttemptProvisioningProperties provisioning = new AttemptProvisioningProperties();
    private final MutableClock clock = new MutableClock(NOW);
    private final AssessmentProperties assessment = new AssessmentProperties(Duration.ofMinutes(5),
            "tpi-assessment", "inline:pepper", 10, Duration.ofHours(1),
            new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
            SessionPropertiesFixture.defaults(), true);
    private final AttemptCleanupSweeper sweeper = new AttemptCleanupSweeper(attempts, provisioning, assessment,
            aborts, cleanups, clock);

    @Test
    void expiresAStalePreparationWithThePreparationReason() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1")
                .creationDatetime(NOW.minus(provisioning.getMaxPreparation()).minusSeconds(1))
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        when(attempts.findExpiredPreparationIds(eq(ProvisioningStatus.PROVISIONING), any(), any()))
                .thenReturn(java.util.List.of("attempt-1"));
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(attempt));
        when(aborts.abortExpired(eq("attempt-1"), any(), any()))
                .thenReturn(Optional.of(mock(AttemptAbortResponse.class)));
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any())).thenReturn(java.util.List.of());
        when(attempts.findDueForCleanup(any(), any(), any())).thenReturn(java.util.List.of());

        sweeper.sweep();

        verify(aborts).abortExpired(eq("attempt-1"), eq(AttemptTechnicalAbortService.PREPARATION_TIMEOUT), any());
    }

    @Test
    void expiresAnAbsoluteDeadlineBeforeActivationWithItsOwnReason() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1")
                .creationDatetime(NOW.minusSeconds(30)).absoluteDeadline(NOW.minusSeconds(1))
                .provisioningStatus(ProvisioningStatus.PROVISIONING).build();
        when(attempts.findExpiredPreparationIds(any(), any(), any())).thenReturn(java.util.List.of("attempt-1"));
        when(attempts.findById("attempt-1")).thenReturn(Optional.of(attempt));
        when(aborts.abortExpired(eq("attempt-1"), any(), any()))
                .thenReturn(Optional.of(mock(AttemptAbortResponse.class)));
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any())).thenReturn(java.util.List.of());
        when(attempts.findDueForCleanup(any(), any(), any())).thenReturn(java.util.List.of());

        sweeper.sweep();

        verify(aborts).abortExpired(eq("attempt-1"),
                eq(AttemptTechnicalAbortService.ABSOLUTE_DEADLINE_BEFORE_ACTIVATION), any());
    }

    @Test
    void expiresAReadyWaitWithTheExistingSessionTtl() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-2").provisioningStatus(ProvisioningStatus.READY)
                .provisioningUpdatedAt(NOW.minus(assessment.session().tokenTtl()).minusSeconds(1))
                .activationRequired(true).creationDatetime(NOW.minusSeconds(3600)).build();
        when(attempts.findExpiredPreparationIds(any(), any(), any())).thenReturn(java.util.List.of());
        when(attempts.findExpiredDesktopWaitIds(eq(ProvisioningStatus.READY), eq(NOW), any(), any()))
                .thenReturn(java.util.List.of("attempt-2"));
        when(attempts.findById("attempt-2")).thenReturn(Optional.of(attempt));
        when(aborts.abortExpired(eq("attempt-2"), any(), any()))
                .thenReturn(Optional.of(mock(AttemptAbortResponse.class)));
        when(attempts.findDueForCleanup(any(), any(), any())).thenReturn(java.util.List.of());

        sweeper.sweep();

        verify(aborts).abortExpired(eq("attempt-2"),
                eq(AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED), any());
    }

    @Test
    void processesDueCleanups() {
        when(attempts.findExpiredPreparationIds(any(), any(), any())).thenReturn(java.util.List.of());
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any())).thenReturn(java.util.List.of());
        when(attempts.findDueForCleanup(any(), any(), any())).thenReturn(java.util.List.of("attempt-3"));
        when(cleanups.cleanup("attempt-3")).thenReturn(AttemptCleanupService.Outcome.CONFIRMED);

        sweeper.sweep();

        verify(cleanups).cleanup("attempt-3");
    }
}
