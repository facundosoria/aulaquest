package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer.AiInput;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer.AiInputState;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Decision predicates that route a correction callback: replay, wait, manual grading or AI wait. */
class AttemptCallbackPolicyTest {

    private static AttemptResultEntity resultWithKey(String key) {
        AttemptResultEntity result = new AttemptResultEntity();
        result.setIdempotencyKey(key);
        return result;
    }

    private static ChallengeEntity challenge(ChallengeType type) {
        ChallengeEntity challenge = new ChallengeEntity();
        challenge.setType(type);
        return challenge;
    }

    @Test
    void aCallbackIsADuplicateOnlyWhenTheStoredResultCarriesTheSameKey() {
        assertThat(AttemptCallbackPolicy.isDuplicateCallback(Optional.of(resultWithKey("k1")), "k1")).isTrue();
        assertThat(AttemptCallbackPolicy.isDuplicateCallback(Optional.of(resultWithKey("k1")), "k2")).isFalse();
        assertThat(AttemptCallbackPolicy.isDuplicateCallback(Optional.empty(), "k1")).isFalse();
    }

    @Test
    void aStoredResultWithoutKeyNeverMatchesARealCallback() {
        assertThat(AttemptCallbackPolicy.isDuplicateCallback(Optional.of(resultWithKey(null)), "k1")).isFalse();
    }

    @Test
    void waitsForFinalizationOnlyForASubmittedAttemptWithAPendingFinalization() {
        AttemptEntity attempt = new AttemptEntity();
        attempt.setStatus(AttemptStatus.SUBMITTED);
        attempt.setFinalizationPending(true);
        assertThat(AttemptCallbackPolicy.awaitsFinalization(attempt)).isTrue();

        attempt.setFinalizationPending(false);
        assertThat(AttemptCallbackPolicy.awaitsFinalization(attempt)).isFalse();

        attempt.setFinalizationPending(null);
        assertThat(AttemptCallbackPolicy.awaitsFinalization(attempt)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = "SUBMITTED", mode = EnumSource.Mode.EXCLUDE)
    void aPendingFinalizationFlagIsIgnoredOutsideTheSubmittedState(AttemptStatus status) {
        AttemptEntity attempt = new AttemptEntity();
        attempt.setStatus(status);
        attempt.setFinalizationPending(true);

        assertThat(AttemptCallbackPolicy.awaitsFinalization(attempt)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GradingMode.class)
    void theoreticalChallengesNeverWaitForAProfessor(GradingMode mode) {
        assertThat(AttemptCallbackPolicy.needsManualGrading(false, challenge(ChallengeType.THEORETICAL), mode))
                .isFalse();
    }

    @ParameterizedTest
    @EnumSource(GradingMode.class)
    void aCompilationFailureNeverWaitsForAProfessor(GradingMode mode) {
        assertThat(AttemptCallbackPolicy.needsManualGrading(true, challenge(ChallengeType.PRACTICAL), mode))
                .isFalse();
    }

    @Test
    void aPracticalCorrectionWaitsForAProfessorOnlyInManualAndMixedModes() {
        ChallengeEntity practical = challenge(ChallengeType.PRACTICAL);

        assertThat(AttemptCallbackPolicy.needsManualGrading(false, practical, GradingMode.AUTOMATIC)).isFalse();
        assertThat(AttemptCallbackPolicy.needsManualGrading(false, practical, GradingMode.MANUAL)).isTrue();
        assertThat(AttemptCallbackPolicy.needsManualGrading(false, practical, GradingMode.MIXED)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(AiInputState.class)
    void neverWaitsForAiWhenTheInputAlreadyHasAScore(AiInputState state) {
        AiInput scored = new AiInput(state, new BigDecimal("0.5"));

        assertThat(AttemptCallbackPolicy.awaitsAiInput(scored, true, true)).isFalse();
    }

    @Test
    void aPendingAnnouncementAlwaysWaitsRegardlessOfTutorConfiguration() {
        AiInput pending = new AiInput(AiInputState.PENDING, null);

        assertThat(AttemptCallbackPolicy.awaitsAiInput(pending, false, false)).isTrue();
    }

    @Test
    void anUnannouncedEvaluationWaitsOnlyWhenTheTutorAndItsWaitAreBothEnabled() {
        AiInput unannounced = new AiInput(AiInputState.UNANNOUNCED, null);

        assertThat(AttemptCallbackPolicy.awaitsAiInput(unannounced, true, true)).isTrue();
        assertThat(AttemptCallbackPolicy.awaitsAiInput(unannounced, true, false)).isFalse();
        assertThat(AttemptCallbackPolicy.awaitsAiInput(unannounced, false, true)).isFalse();
    }

    @Test
    void terminalStatesNeverWait() {
        assertThat(AttemptCallbackPolicy.awaitsAiInput(new AiInput(AiInputState.TERMINAL_NEUTRAL, null), true, true))
                .isFalse();
        assertThat(AttemptCallbackPolicy.awaitsAiInput(new AiInput(AiInputState.TERMINAL_SCORE, null), true, true))
                .isFalse();
    }
}
