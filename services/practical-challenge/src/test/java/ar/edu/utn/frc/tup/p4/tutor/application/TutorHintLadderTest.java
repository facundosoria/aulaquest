package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorFailedRunsPort;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorHintProperties;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TutorHintLadderTest {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final TutorFailedRunsPort failedRuns = mock(TutorFailedRunsPort.class);
    private final TutorHintLadder ladder = new TutorHintLadder(attempts, failedRuns,
            new TutorHintProperties(Duration.ofMinutes(10), 3, 4));

    private int decide(TutorHintLadder target, AttemptEntity attempt, Instant now) {
        TutorHintLadder.Decision decision = target.decide(attempt, now);
        target.commit(attempt.getId(), decision, now);
        return decision.step();
    }

    private static AttemptEntity attempt(int step, Instant since) {
        AttemptEntity attempt = mock(AttemptEntity.class);
        when(attempt.getId()).thenReturn("attempt-1");
        when(attempt.getTutorHintStep()).thenReturn(step);
        when(attempt.getTutorHintStepSince()).thenReturn(since);
        return attempt;
    }

    @Test
    void theFirstQuestionStartsTheClockAtStepOne() {
        TutorHintLadder.Decision decision = ladder.decide(attempt(0, null), NOW);
        assertThat(decision.step()).isEqualTo(1);
        verify(attempts, never()).startTutorHintClock(any(), any());
        ladder.commit("attempt-1", decision, NOW);

        verify(attempts).startTutorHintClock("attempt-1", NOW);
        verify(attempts, never()).raiseTutorHintStep(any(), anyInt(), any());
    }

    @Test
    void theStepStaysWhileNeitherTimeNorFailedRunsUnlockIt() {
        when(failedRuns.failedRunsSince("attempt-1", NOW.minusSeconds(60))).thenReturn(2);

        assertThat(decide(ladder, attempt(2, NOW.minusSeconds(60)), NOW)).isEqualTo(2);

        verify(attempts, never()).raiseTutorHintStep(any(), anyInt(), any());
    }

    @Test
    void timeOnTheStepUnlocksTheNextOne() {
        assertThat(decide(ladder, attempt(1, NOW.minus(Duration.ofMinutes(10))), NOW)).isEqualTo(2);

        verify(attempts).raiseTutorHintStep("attempt-1", 2, NOW);
    }

    @Test
    void failedRunsUnlockTheNextOneBeforeTheTime() {
        when(failedRuns.failedRunsSince("attempt-1", NOW.minusSeconds(30))).thenReturn(3);

        assertThat(decide(ladder, attempt(2, NOW.minusSeconds(30)), NOW)).isEqualTo(3);

        verify(attempts).raiseTutorHintStep("attempt-1", 3, NOW);
    }

    @Test
    void onlyOneStepIsUnlockedPerQuestionAndTheLastStepIsTheCeiling() {
        assertThat(decide(ladder, attempt(1, NOW.minus(Duration.ofDays(1))), NOW)).isEqualTo(2);
        assertThat(decide(ladder, attempt(4, NOW.minus(Duration.ofDays(1))), NOW)).isEqualTo(4);

        verify(attempts, never()).raiseTutorHintStep("attempt-1", 5, NOW);
    }

    @Test
    void theConfiguredMaximumLimitsTheLadder() {
        TutorHintLadder shortLadder = new TutorHintLadder(attempts, failedRuns,
                new TutorHintProperties(Duration.ofMinutes(1), 1, 2));

        assertThat(decide(shortLadder, attempt(2, NOW.minus(Duration.ofDays(1))), NOW)).isEqualTo(2);
        assertThat(decide(shortLadder, attempt(3, null), NOW)).isEqualTo(2);
    }

    @Test
    void thePropertiesRejectNonsense() {
        assertThatThrownBy(() -> new TutorHintProperties(Duration.ZERO, 3, 4))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TutorHintProperties(null, 3, 4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TutorHintProperties(Duration.ofMinutes(1), 0, 4))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TutorHintProperties(Duration.ofMinutes(1), 1, 5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
