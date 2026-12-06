package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationCandidates.Candidate;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationCandidates.Phase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

/**
 * Candidate reads of the expiration sweep: each phase must compute its cutoff from the deadline of the right
 * organization and content type, and fall back to the global deadline when no organization has attempts.
 */
class AttemptExpirationCandidatesTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final LocalDateTime NOW_LOCAL = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    // practical 24h, theoretical 72h, manual 168h, abandoned 48h, manual expiration on, provisioning 2h
    private final AttemptExpirationProperties properties =
            new AttemptExpirationProperties(24, 72, 168, 48, true, 2);

    private AttemptExpirationCandidates candidates;

    @BeforeEach
    void setUp() {
        candidates = new AttemptExpirationCandidates(attempts, clock, properties, 5);
    }

    private static AttemptEntity attempt() {
        AttemptEntity attempt = new AttemptEntity();
        attempt.setId(UUID.randomUUID());
        return attempt;
    }

    @Test
    void overduePracticalCorrectionsWithoutOrganizationsUseThePracticalDeadlineGlobally() {
        AttemptEntity overdue = attempt();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of());
        when(attempts.findOverdueByChallengeType(any(), any(), any())).thenReturn(List.of(overdue));

        Phase<AttemptEntity> phase = candidates.overdueCorrections(ChallengeType.PRACTICAL);

        LocalDateTime expectedCutoff = NOW_LOCAL.minusHours(24);
        verify(attempts).findOverdueByChallengeType(AttemptStatus.SUBMITTED, expectedCutoff,
                ChallengeType.PRACTICAL);
        assertThat(phase.candidates()).containsExactly(new Candidate<>(overdue, expectedCutoff));
    }

    @Test
    void overdueTheoreticalCorrectionsUseALongerDeadlineThanPracticalOnes() {
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(null);
        when(attempts.findOverdueByChallengeType(any(), any(), any())).thenReturn(List.of());

        candidates.overdueCorrections(ChallengeType.THEORETICAL);

        verify(attempts).findOverdueByChallengeType(AttemptStatus.SUBMITTED, NOW_LOCAL.minusHours(72),
                ChallengeType.THEORETICAL);
    }

    @Test
    void overdueCorrectionsAreReadOncePerOrganizationAndKeepEachCutoff() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        AttemptEntity firstAttempt = attempt();
        AttemptEntity secondAttempt = attempt();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of(first, second));
        when(attempts.findOverdueByChallengeTypeForOrganization(eq(first), any(), any(), any()))
                .thenReturn(List.of(firstAttempt));
        when(attempts.findOverdueByChallengeTypeForOrganization(eq(second), any(), any(), any()))
                .thenReturn(List.of(secondAttempt));

        Phase<AttemptEntity> phase = candidates.overdueCorrections(ChallengeType.PRACTICAL);

        assertThat(phase.candidates()).extracting(Candidate::value).containsExactly(firstAttempt, secondAttempt);
        verify(attempts, never()).findOverdueByChallengeType(any(), any(), any());
    }

    @Test
    void abandonedLateAttemptsUseTheAbandonedDeadlineOverStartedAttempts() {
        AttemptEntity abandoned = attempt();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of());
        when(attempts.findAbandonedLateAttempts(any(), any())).thenReturn(List.of(abandoned));

        Phase<AttemptEntity> phase = candidates.abandonedLate();

        LocalDateTime expectedCutoff = NOW_LOCAL.minusHours(48);
        verify(attempts).findAbandonedLateAttempts(AttemptStatus.STARTED, expectedCutoff);
        assertThat(phase.candidates()).containsExactly(new Candidate<>(abandoned, expectedCutoff));
    }

    @Test
    void pendingManualIsEmptyAndDoesNotTouchTheRepositoryWhenManualExpirationIsOff() {
        AttemptExpirationProperties disabled = new AttemptExpirationProperties(24, 72, 168, 48, false, 2);
        AttemptExpirationCandidates off = new AttemptExpirationCandidates(attempts, clock, disabled, 5);

        assertThat(off.pendingManual().candidates()).isEmpty();

        verifyNoMoreInteractions(attempts);
    }

    @Test
    void pendingManualUsesTheManualDeadlineWhenEnabled() {
        AttemptEntity waiting = attempt();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of());
        when(attempts.findOverduePendingManualAttempts(any(), any())).thenReturn(List.of(waiting));

        Phase<AttemptEntity> phase = candidates.pendingManual();

        LocalDateTime expectedCutoff = NOW_LOCAL.minusHours(168);
        verify(attempts).findOverduePendingManualAttempts(AttemptStatus.PENDING_MANUAL, expectedCutoff);
        assertThat(phase.candidates()).containsExactly(new Candidate<>(waiting, expectedCutoff));
    }

    @Test
    void activeExpiredAttemptsAreComparedAgainstTheCurrentInstantNotADeadline() {
        AttemptEntity expired = attempt();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of());
        when(attempts.findActiveExpiredAttempts(any(), any())).thenReturn(List.of(expired));

        Phase<AttemptEntity> phase = candidates.activeExpired();

        verify(attempts).findActiveExpiredAttempts(AttemptStatus.STARTED, NOW_LOCAL);
        assertThat(phase.candidates()).containsExactly(new Candidate<>(expired, NOW_LOCAL));
    }

    @Test
    void staleProvisioningUsesTheProvisioningAgeAndTheConfiguredBatchSize() {
        UUID stale = UUID.randomUUID();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of());
        when(attempts.findStaleSyncProvisioningAttempts(any(), any(), any(), any(Pageable.class)))
                .thenReturn(List.of(stale));

        Phase<UUID> phase = candidates.staleProvisioning();

        LocalDateTime expectedCutoff = NOW_LOCAL.minusHours(2);
        verify(attempts).findStaleSyncProvisioningAttempts(AttemptStatus.PROVISIONING, expectedCutoff, null,
                org.springframework.data.domain.PageRequest.of(0, 5));
        assertThat(phase.candidates()).containsExactly(new Candidate<>(stale, expectedCutoff));
    }

    @Test
    void staleProvisioningSharesOneBatchBudgetAcrossOrganizations() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of(first, second, third));
        // The first organization fills the whole batch of 5, so later organizations must not be queried.
        when(attempts.findStaleSyncProvisioningAttemptsForOrganization(eq(first), any(), any(), any(), any()))
                .thenReturn(List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        UUID.randomUUID()));

        Phase<UUID> phase = candidates.staleProvisioning();

        assertThat(phase.candidates()).hasSize(5);
        verify(attempts).findStaleSyncProvisioningAttemptsForOrganization(eq(first), any(), any(), any(),
                eq(org.springframework.data.domain.PageRequest.of(0, 5)));
        verify(attempts, never()).findStaleSyncProvisioningAttemptsForOrganization(eq(second), any(), any(), any(), any());
        verify(attempts, never()).findStaleSyncProvisioningAttemptsForOrganization(eq(third), any(), any(), any(), any());
    }

    @Test
    void staleProvisioningAsksLaterOrganizationsOnlyForTheRemainingBudget() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(attempts.findDistinctAttemptOrganizationIds()).thenReturn(List.of(first, second));
        when(attempts.findStaleSyncProvisioningAttemptsForOrganization(eq(first), any(), any(), any(), any()))
                .thenReturn(List.of(UUID.randomUUID(), UUID.randomUUID()));
        when(attempts.findStaleSyncProvisioningAttemptsForOrganization(eq(second), any(), any(), any(), any()))
                .thenReturn(List.of());

        candidates.staleProvisioning();

        verify(attempts).findStaleSyncProvisioningAttemptsForOrganization(eq(second), any(), any(), any(),
                eq(org.springframework.data.domain.PageRequest.of(0, 3)));
    }

    @Test
    void anEmptyPhaseHasNoCandidates() {
        assertThat(Phase.<AttemptEntity>empty().candidates()).isEmpty();
    }
}
