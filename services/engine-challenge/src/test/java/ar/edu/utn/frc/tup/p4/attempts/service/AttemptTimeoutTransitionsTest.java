package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/**
 * Unit tests verifying state machine transitions triggered by attempt timeouts,
 * including auto-submission, marking attempts as late, idempotency, and fallback timestamps.
 */
class AttemptTimeoutTransitionsTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-10-10T12:00:00Z"),
            ZoneId.of("UTC"));

    @Test
    void autoSubmitTransitionsStartedAttemptToSubmittedAndCancelsOutboxAlarm() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptResolutionDuration duration = new AttemptResolutionDuration();
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), duration, CLOCK);

        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        LocalDateTime startedAt = now.minusMinutes(30);
        LocalDateTime expiresAt = now.minusMinutes(5);

        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .startedAt(startedAt)
                .expiresAt(expiresAt)
                .isLate(false)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        boolean transitioned = transitions.autoSubmit(attemptId);

        assertThat(transitioned).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(attempt.getFinalizationPending()).isTrue();
        assertThat(attempt.getIsLate()).isTrue();
        assertThat(attempt.getSubmittedAt()).isEqualTo(expiresAt);
        assertThat(attempt.getResolutionDurationSeconds()).isEqualTo(Duration.between(startedAt, expiresAt).getSeconds());
        assertThat(attempt.getUpdatedAt()).isEqualTo(now);
        verify(closures).cancelScheduledExpiration(attemptId);
        verify(attempts).saveAndFlush(attempt);
    }

    @Test
    void theoreticalAutoSubmitExpeditesTheExistingExpirationAlarm() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, challenges, new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusMinutes(1))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);

        assertThat(transitions.autoSubmit(attemptId)).isTrue();

        verify(closures).expediteScheduledExpiration(attemptId, now);
        verify(closures, never()).cancelScheduledExpiration(attemptId);
    }

    @Test
    void autoSubmitReturnsFalseWhenAttemptNotFound() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.empty());

        boolean transitioned = transitions.autoSubmit(attemptId);

        assertThat(transitioned).isFalse();
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void autoSubmitReturnsFalseWhenAttemptNotStarted() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity completedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.COMPLETED)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(completedAttempt));

        boolean transitioned = transitions.autoSubmit(attemptId);

        assertThat(transitioned).isFalse();
        verify(attempts, never()).saveAndFlush(completedAttempt);
    }

    @Test
    void markLateFlagsStartedAttemptAsLateWithoutChangingStatus() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now)
                .isLate(false)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        boolean transitioned = transitions.markLate(attemptId);

        assertThat(transitioned).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempt.getIsLate()).isTrue();
        assertThat(attempt.getUpdatedAt()).isEqualTo(now);
        verify(attempts).saveAndFlush(attempt);
    }

    @Test
    void markLateReturnsFalseWhenAlreadyMarkedLate() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        boolean transitioned = transitions.markLate(attemptId);

        assertThat(transitioned).isFalse();
        verify(attempts, never()).saveAndFlush(attempt);
    }

    @Test
    void markLateReturnsFalseWhenAttemptNotStarted() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .isLate(false)
                .build();

        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        boolean transitioned = transitions.markLate(attemptId);

        assertThat(transitioned).isFalse();
        verify(attempts, never()).saveAndFlush(attempt);
    }

    @Test
    void autoSubmissionDoesNotCalculateADurationBeforeTheAttemptStarted() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), CLOCK);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.now(CLOCK)).expiresAt(LocalDateTime.now(CLOCK).minusMinutes(1)).build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        assertThat(transitions.autoSubmit(attemptId)).isFalse();

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempt.getFinalizationPending()).isFalse();
        verify(attempts, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void timeoutTransitionsDoNotProcessAMissingOrExtendedDeadline(boolean extended) {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), CLOCK);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .expiresAt(extended ? LocalDateTime.now(CLOCK).plusMinutes(1) : null)
                .isLate(false)
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        assertThat(transitions.autoSubmit(attemptId)).isFalse();
        assertThat(transitions.markLate(attemptId)).isFalse();

        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(attempt.getIsLate()).isFalse();
        assertThat(attempt.getSubmittedAt()).isNull();
        verify(attempts, never()).saveAndFlush(any());
        verify(closures, never()).cancelScheduledExpiration(any());
    }

    @Test
    void autoSubmitRecordsStatusChangeAsTheoretical() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, challenges, new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusMinutes(1))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(true);

        assertThat(transitions.autoSubmit(attemptId)).isTrue();

        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closures).recordStatusChange(captor.capture(), eq(ChallengeType.THEORETICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
    }

    @Test
    void autoSubmitRecordsStatusChangeAsPractical() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, challenges, new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusMinutes(1))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));
        when(challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)).thenReturn(false);

        assertThat(transitions.autoSubmit(attemptId)).isTrue();

        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closures).recordStatusChange(captor.capture(), eq(ChallengeType.PRACTICAL));
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
    }

    @Test
    void autoSubmitRecordsStatusChangeWithNullTypeWhenChallengeIdIsMissing() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        ChallengeRepository challenges = mock(ChallengeRepository.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, challenges, new AttemptResolutionDuration(), CLOCK);

        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(CLOCK);
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .expiresAt(now.minusMinutes(1))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        assertThat(transitions.autoSubmit(attemptId)).isTrue();

        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(closures).cancelScheduledExpiration(attemptId);
        verify(closures).recordStatusChange(captor.capture(), isNull());
        assertThat(captor.getValue().getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(challenges, never()).existsByIdAndType(any(), any());
    }

    @Test
    void autoSubmitNotDueRecordsNothing() {
        AttemptRepository attempts = mock(AttemptRepository.class);
        AttemptClosureOutbox closures = mock(AttemptClosureOutbox.class);
        AttemptTimeoutTransitions transitions = new AttemptTimeoutTransitions(
                attempts, closures, mock(ChallengeRepository.class), CLOCK);

        UUID attemptId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .expiresAt(LocalDateTime.now(CLOCK).plusMinutes(5))
                .build();
        when(attempts.findByIdForUpdate(attemptId)).thenReturn(Optional.of(attempt));

        assertThat(transitions.autoSubmit(attemptId)).isFalse();

        verify(closures, never()).recordStatusChange(any(), any());
    }

}
