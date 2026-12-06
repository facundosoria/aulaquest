package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Verifies bounded, type-specific fact recovery and deterministic identities. */
class AttemptRecoveryTest {
    private static final CorrectionFact COMPLETED = new CorrectionFact("COMPLETED", new BigDecimal("82.50"));
    private static final List<AttemptStatus> RECOVERABLE = List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED);

    @Test
    void practicalRecoveryRotatesPagesIsolatesFailuresAndReusesDeterministicIds() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        PracticalAttemptFactReader facts = mock(PracticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        AttemptEntity first = attempt("11111111-1111-1111-1111-111111111111", AttemptStatus.SUBMITTED);
        AttemptEntity second = attempt("22222222-2222-2222-2222-222222222222", AttemptStatus.SUBMITTED);
        AttemptEntity third = attempt("33333333-3333-3333-3333-333333333333", AttemptStatus.SUBMITTED);
        Pageable firstPage = PageRequest.of(0, 2, Sort.by("id"));
        Pageable secondPage = PageRequest.of(1, 2, Sort.by("id"));
        when(attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.PRACTICAL, RECOVERABLE, firstPage))
                .thenReturn(new SliceImpl<>(List.of(first, second), firstPage, true),
                        new SliceImpl<>(List.of(first, second), firstPage, true));
        when(attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.PRACTICAL, RECOVERABLE, secondPage))
                .thenReturn(new SliceImpl<>(List.of(third), secondPage, false));
        when(facts.findCorrection(first.getId())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            throw new IllegalStateException("temporary practical read failure");
        });
        when(facts.findCorrection(second.getId())).thenReturn(Optional.of(COMPLETED));
        when(facts.findCorrection(third.getId()))
                .thenReturn(Optional.of(new CorrectionFact("PARTIAL_PENDING", null)));
        PracticalAttemptRecovery recovery = new PracticalAttemptRecovery(attempts, facts, transitions, 2);

        recovery.reconcile();
        recovery.reconcile();
        recovery.reconcile();

        ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
        verify(attempts, times(3)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.PRACTICAL), eq(RECOVERABLE), pages.capture());
        assertThat(pages.getAllValues()).extracting(Pageable::getPageNumber).containsExactly(0, 1, 0);
        verify(transitions, times(2)).correctAttempt(
                recoveryId("motor-practical-recovery:", second.getId(), "corrected:COMPLETED:82.5"),
                second.getId(), COMPLETED, ChallengeType.PRACTICAL);
        verify(transitions, never()).correctAttempt(any(UUID.class), eq(third.getId()),
                any(CorrectionFact.class), eq(ChallengeType.PRACTICAL));
    }

    @Test
    void theoreticalRecoveryDefersOpenAttemptsAndUsesItsOwnStableIdentity() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        TheoreticalAttemptFactReader facts = mock(TheoreticalAttemptFactReader.class);
        AttemptFactTransitions transitions = mock(AttemptFactTransitions.class);
        AttemptEntity open = attempt("44444444-4444-4444-4444-444444444444", AttemptStatus.STARTED);
        AttemptEntity submitted = attempt("55555555-5555-5555-5555-555555555555", AttemptStatus.SUBMITTED);
        Pageable page = PageRequest.of(0, 2, Sort.by("id"));
        when(attempts.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.THEORETICAL, RECOVERABLE, page))
                .thenReturn(new SliceImpl<>(List.of(open, submitted), page, false));
        when(facts.findSubmission(open.getId())).thenReturn(Optional.empty());
        when(facts.findCorrection(submitted.getId())).thenReturn(Optional.of(COMPLETED));
        TheoreticalAttemptRecovery recovery = new TheoreticalAttemptRecovery(attempts, facts, transitions, 2);

        recovery.reconcile();

        verify(facts).findSubmission(open.getId());
        verify(facts, never()).findCorrection(open.getId());
        verify(transitions, never()).applyFinalization(
                any(UUID.class), eq(open.getId()), any(Instant.class), eq(ChallengeType.THEORETICAL));
        verify(transitions).correctAttempt(
                recoveryId("motor-theoretical-recovery:", submitted.getId(), "corrected:COMPLETED:82.5"),
                submitted.getId(), COMPLETED, ChallengeType.THEORETICAL);
    }

    private AttemptEntity attempt(String id, AttemptStatus status) {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(UUID.fromString(id)).status(status).build();
    }

    private UUID recoveryId(String prefix, UUID attemptId, String fact) {
        return UUID.nameUUIDFromBytes((prefix + attemptId + ":" + fact).getBytes(StandardCharsets.UTF_8));
    }
}
