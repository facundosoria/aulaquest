package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The periodic lifecycle sweep: expired preparations, expired desktop waits and due repository cleanups. */
class AttemptCleanupSweeperTest {

    private static final Instant NOW = Instant.parse("2026-11-04T12:00:00Z");
    private static final Duration MAX_PREPARATION = Duration.ofMinutes(2);
    private static final Duration TOKEN_TTL = Duration.ofMinutes(30);

    private AttemptJpaRepository attempts;
    private AttemptProvisioningProperties properties;
    private AttemptTechnicalAbortService aborts;
    private AttemptCleanupService cleanups;
    private AttemptCleanupSweeper sweeper;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        properties = new AttemptProvisioningProperties();
        properties.setMaxPreparation(MAX_PREPARATION);
        properties.setCleanupBatchSize(25);
        AssessmentProperties assessment = mock(AssessmentProperties.class, Mockito.RETURNS_DEEP_STUBS);
        when(assessment.session().tokenTtl()).thenReturn(TOKEN_TTL);
        aborts = mock(AttemptTechnicalAbortService.class);
        cleanups = mock(AttemptCleanupService.class);
        sweeper = new AttemptCleanupSweeper(attempts, properties, assessment, aborts, cleanups,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(attempts.findExpiredPreparationIds(any(), any(), any(Pageable.class))).thenReturn(List.of());
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any(Pageable.class))).thenReturn(List.of());
        when(attempts.findDueForCleanup(anyString(), any(), any(Pageable.class))).thenReturn(List.of());
    }

    @Test
    void returnsTheSumOfWhatEachPhaseChanged() {
        when(attempts.findExpiredPreparationIds(any(), any(), any(Pageable.class))).thenReturn(List.of("p1", "p2"));
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of("d1", "d2", "d3"));
        when(attempts.findDueForCleanup(anyString(), any(), any(Pageable.class)))
                .thenReturn(List.of("c1", "c2", "c3", "c4"));
        when(attempts.findById(anyString())).thenReturn(Optional.empty());
        when(aborts.abortExpired(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(mock(AttemptAbortResponse.class)));
        when(cleanups.cleanup(anyString())).thenReturn(AttemptCleanupService.Outcome.CONFIRMED);

        assertThat(sweeper.sweep()).isEqualTo(9);
    }

    @Test
    void countsOnlyTheAbortsThatActuallyChangedAnAttempt() {
        when(attempts.findExpiredPreparationIds(any(), any(), any(Pageable.class))).thenReturn(List.of("p1", "p2"));
        when(attempts.findById(anyString())).thenReturn(Optional.empty());
        when(aborts.abortExpired(eq("p1"), anyString(), anyString()))
                .thenReturn(Optional.of(mock(AttemptAbortResponse.class)));
        when(aborts.abortExpired(eq("p2"), anyString(), anyString())).thenReturn(Optional.empty());

        assertThat(sweeper.sweep()).isEqualTo(1);
    }

    @Test
    void countsEveryCleanupOutcomeExceptNotAttempted() {
        when(attempts.findDueForCleanup(anyString(), any(), any(Pageable.class)))
                .thenReturn(List.of("a", "b", "c", "d", "e"));
        when(cleanups.cleanup("a")).thenReturn(AttemptCleanupService.Outcome.CONFIRMED);
        when(cleanups.cleanup("b")).thenReturn(AttemptCleanupService.Outcome.PRESERVED);
        when(cleanups.cleanup("c")).thenReturn(AttemptCleanupService.Outcome.RETRY);
        when(cleanups.cleanup("d")).thenReturn(AttemptCleanupService.Outcome.NOT_ATTEMPTED);
        when(cleanups.cleanup("e")).thenReturn(AttemptCleanupService.Outcome.NOT_ATTEMPTED);

        assertThat(sweeper.sweep()).isEqualTo(3);
    }

    @Test
    void looksForPreparationsOlderThanTheLimitAndDesktopWaitsOlderThanTheTokenLifetime() {
        sweeper.sweep();

        verify(attempts).findExpiredPreparationIds(eq(ProvisioningStatus.PROVISIONING),
                eq(NOW.minus(MAX_PREPARATION)), any(Pageable.class));
        verify(attempts).findExpiredDesktopWaitIds(eq(ProvisioningStatus.READY), eq(NOW),
                eq(NOW.minus(TOKEN_TTL)), any(Pageable.class));
        verify(attempts).findDueForCleanup(eq(AttemptEntity.CLEANUP_PENDING), eq(NOW), any(Pageable.class));
    }

    @Test
    void usesTheConfiguredBatchSizeAsTheWindowAndNeverLessThanOne() {
        ArgumentCaptor<Pageable> window = ArgumentCaptor.forClass(Pageable.class);
        sweeper.sweep();
        verify(attempts).findDueForCleanup(anyString(), any(), window.capture());
        assertThat(window.getValue().getPageSize()).isEqualTo(25);
        assertThat(window.getValue().getPageNumber()).isZero();

        properties.setCleanupBatchSize(0);
        ArgumentCaptor<Pageable> floor = ArgumentCaptor.forClass(Pageable.class);
        sweeper.sweep();
        verify(attempts, Mockito.times(2)).findDueForCleanup(anyString(), any(), floor.capture());
        assertThat(floor.getAllValues().get(1).getPageSize()).isEqualTo(1);
    }

    @Test
    void picksTheAbsoluteDeadlineReasonOnlyOnceTheDeadlineHasPassedForPreparations() {
        when(attempts.findExpiredPreparationIds(any(), any(), any(Pageable.class)))
                .thenReturn(List.of("past", "exact", "future", "none", "missing"));
        when(attempts.findById("past")).thenReturn(Optional.of(attemptWithDeadline(NOW.minusSeconds(1))));
        when(attempts.findById("exact")).thenReturn(Optional.of(attemptWithDeadline(NOW)));
        when(attempts.findById("future")).thenReturn(Optional.of(attemptWithDeadline(NOW.plusSeconds(1))));
        when(attempts.findById("none")).thenReturn(Optional.of(attemptWithDeadline(null)));
        when(attempts.findById("missing")).thenReturn(Optional.empty());
        when(aborts.abortExpired(anyString(), anyString(), anyString())).thenReturn(Optional.empty());

        sweeper.sweep();

        String absolute = AttemptTechnicalAbortService.ABSOLUTE_DEADLINE_BEFORE_ACTIVATION;
        String timeout = AttemptTechnicalAbortService.PREPARATION_TIMEOUT;
        verify(aborts).abortExpired("past", absolute, "preparation-limit-expired");
        verify(aborts).abortExpired("exact", absolute, "preparation-limit-expired");
        verify(aborts).abortExpired("future", timeout, "preparation-limit-expired");
        verify(aborts).abortExpired("none", timeout, "preparation-limit-expired");
        verify(aborts).abortExpired("missing", timeout, "preparation-limit-expired");
    }

    @Test
    void picksTheAbsoluteDeadlineReasonOnlyOnceTheDeadlineHasPassedForDesktopWaits() {
        when(attempts.findExpiredDesktopWaitIds(any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of("past", "exact", "future", "none", "missing"));
        when(attempts.findById("past")).thenReturn(Optional.of(attemptWithDeadline(NOW.minusSeconds(1))));
        when(attempts.findById("exact")).thenReturn(Optional.of(attemptWithDeadline(NOW)));
        when(attempts.findById("future")).thenReturn(Optional.of(attemptWithDeadline(NOW.plusSeconds(1))));
        when(attempts.findById("none")).thenReturn(Optional.of(attemptWithDeadline(null)));
        when(attempts.findById("missing")).thenReturn(Optional.empty());
        when(aborts.abortExpired(anyString(), anyString(), anyString())).thenReturn(Optional.empty());

        sweeper.sweep();

        String absolute = AttemptTechnicalAbortService.ABSOLUTE_DEADLINE_BEFORE_ACTIVATION;
        String expired = AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED;
        verify(aborts).abortExpired("past", absolute, "desktop-wait-lifetime-expired");
        verify(aborts).abortExpired("exact", absolute, "desktop-wait-lifetime-expired");
        verify(aborts).abortExpired("future", expired, "desktop-wait-lifetime-expired");
        verify(aborts).abortExpired("none", expired, "desktop-wait-lifetime-expired");
        verify(aborts).abortExpired("missing", expired, "desktop-wait-lifetime-expired");
    }

    @Test
    void survivesAFailureAndReportsNothingChanged() {
        when(attempts.findExpiredPreparationIds(any(), any(), any(Pageable.class)))
                .thenThrow(new IllegalStateException("database down"));

        assertThat(sweeper.sweep()).isZero();
        verify(attempts, never()).findDueForCleanup(anyString(), any(), any(Pageable.class));
    }

    private static AttemptEntity attemptWithDeadline(Instant deadline) {
        return AttemptEntity.builder().id("x").absoluteDeadline(deadline).build();
    }
}
