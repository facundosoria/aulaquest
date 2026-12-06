package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** Unit tests for the pure due-date policy decisions (G09-HU38). */
class LateDeliveryPolicyTest {
    private static final LocalDateTime DUE = LocalDateTime.of(2026, 10, 9, 10, 0);

    @Test
    void acceptsOnTimeDeliveriesWhateverThePolicy() {
        for (LatePolicy policy : LatePolicy.values()) {
            assertThat(LateDeliveryPolicy.decide(DUE.minusSeconds(1), DUE, policy, 25))
                    .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
            assertThat(LateDeliveryPolicy.decide(DUE, DUE, policy, 25))
                    .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
        }
    }

    @Test
    void acceptsLateDeliveriesWithoutADueDateOrPolicy() {
        LocalDateTime late = DUE.plusSeconds(1);
        assertThat(LateDeliveryPolicy.decide(late, null, LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
        assertThat(LateDeliveryPolicy.decide(late, DUE, null, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
        assertThat(LateDeliveryPolicy.decide(late, DUE, LatePolicy.ACCEPT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
        assertThat(LateDeliveryPolicy.decide(null, DUE, LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
    }

    @Test
    void rejectsLateDeliveriesUnderRejectPolicy() {
        assertThat(LateDeliveryPolicy.decide(DUE.plusSeconds(1), DUE, LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.REJECT);
    }

    @Test
    void penalizesLateDeliveriesOnlyWithPercentConfigured() {
        LocalDateTime late = DUE.plusSeconds(1);
        assertThat(LateDeliveryPolicy.decide(late, DUE, LatePolicy.ACCEPT_WITH_PENALTY, 25))
                .isEqualTo(LateDeliveryPolicy.Outcome.PENALIZE);
        assertThat(LateDeliveryPolicy.decide(late, DUE, LatePolicy.ACCEPT_WITH_PENALTY, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
    }

    @Test
    void penalizedScoreAppliesThePercentReduction() {
        assertThat(LateDeliveryPolicy.penalizedScore(new BigDecimal("100.00"), 25))
                .isEqualByComparingTo("75.00");
        assertThat(LateDeliveryPolicy.penalizedScore(new BigDecimal("80.00"), 10))
                .isEqualByComparingTo("72.00");
    }

    @Test
    void penalizedScoreIsExactSoTheConfiguredRoundingAppliesOnce() {
        assertThat(LateDeliveryPolicy.penalizedScore(new BigDecimal("6.662"), 10))
                .isEqualByComparingTo("5.9958");
    }

    @Test
    void penalizesDeliveryPastPersonalTimerWhenDueDateIsNull() {
        LocalDateTime personalTimerExpiresAt = LocalDateTime.of(2026, 10, 15, 14, 0);
        LocalDateTime submittedPastTimer = personalTimerExpiresAt.plusMinutes(5);

        assertThat(LateDeliveryPolicy.decide(submittedPastTimer, personalTimerExpiresAt,
                LatePolicy.ACCEPT_WITH_PENALTY, 20))
                .isEqualTo(LateDeliveryPolicy.Outcome.PENALIZE);
    }

    @Test
    void rejectsDeliveryPastPersonalTimerWhenDueDateIsNull() {
        LocalDateTime personalTimerExpiresAt = LocalDateTime.of(2026, 10, 15, 14, 0);
        LocalDateTime submittedPastTimer = personalTimerExpiresAt.plusSeconds(30);

        assertThat(LateDeliveryPolicy.decide(submittedPastTimer, personalTimerExpiresAt,
                LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.REJECT);
    }

    @Test
    void boundaryDeliveryExactlyAtDeadlineIsAccepted() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 15, 14, 0, 0);

        assertThat(LateDeliveryPolicy.decide(deadline, deadline, LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
        assertThat(LateDeliveryPolicy.decide(deadline, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 50))
                .isEqualTo(LateDeliveryPolicy.Outcome.ACCEPT);
    }

    @Test
    void boundaryDeliveryOneSecondPastDeadlineIsPenalizedOrRejected() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 15, 14, 0, 0);
        LocalDateTime slightlyLate = deadline.plusSeconds(1);

        assertThat(LateDeliveryPolicy.decide(slightlyLate, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 15))
                .isEqualTo(LateDeliveryPolicy.Outcome.PENALIZE);
        assertThat(LateDeliveryPolicy.decide(slightlyLate, deadline, LatePolicy.REJECT, null))
                .isEqualTo(LateDeliveryPolicy.Outcome.REJECT);
    }

    @Test
    void zeroPercentPenaltyLeavesScoreUnchanged() {
        BigDecimal score = new BigDecimal("85.50");
        assertThat(LateDeliveryPolicy.penalizedScore(score, 0))
                .isEqualByComparingTo("85.5000");
    }

    @Test
    void shouldPenalizeWhenIsLateFlagIsTrueEvenIfSubmissionIsBeforeDeadline() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 15, 14, 0);
        LocalDateTime onTimeSubmission = deadline.minusMinutes(10);

        // When attempt is already marked as late, shouldPenalize is true
        assertThat(LateDeliveryPolicy.shouldPenalize(
                true, onTimeSubmission, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 20)).isTrue();
        assertThat(LateDeliveryPolicy.shouldPenalize(
                true, null, null, LatePolicy.ACCEPT_WITH_PENALTY, 20)).isTrue();

        // But false if policy is not ACCEPT_WITH_PENALTY or penalty percent is null
        assertThat(LateDeliveryPolicy.shouldPenalize(
                true, onTimeSubmission, deadline, LatePolicy.REJECT, 20)).isFalse();
        assertThat(LateDeliveryPolicy.shouldPenalize(
                true, onTimeSubmission, deadline, LatePolicy.ACCEPT_WITH_PENALTY, null)).isFalse();
    }

    @Test
    void shouldPenalizeWhenIsLateFlagIsFalseOrNullEvaluatesTimestamps() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 15, 14, 0);
        LocalDateTime onTime = deadline.minusMinutes(5);
        LocalDateTime pastDeadline = deadline.plusMinutes(5);

        // Not late submission with isLate false or null -> false
        assertThat(LateDeliveryPolicy.shouldPenalize(
                false, onTime, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 15)).isFalse();
        assertThat(LateDeliveryPolicy.shouldPenalize(
                null, onTime, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 15)).isFalse();

        // Late submission with isLate false or null -> true
        assertThat(LateDeliveryPolicy.shouldPenalize(
                false, pastDeadline, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 15)).isTrue();
        assertThat(LateDeliveryPolicy.shouldPenalize(
                null, pastDeadline, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 15)).isTrue();
    }

    @Test
    void applyLatePenaltyCalculatesReducedScoreOrReturnsOriginal() {
        LocalDateTime deadline = LocalDateTime.of(2026, 10, 15, 14, 0);
        LocalDateTime late = deadline.plusMinutes(5);
        BigDecimal score = new BigDecimal("80.00");

        // Applies penalty
        assertThat(LateDeliveryPolicy.applyLatePenalty(
                score, true, null, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 25))
                .isEqualByComparingTo("60.00");

        // Null score returns null
        assertThat(LateDeliveryPolicy.applyLatePenalty(
                null, true, null, deadline, LatePolicy.ACCEPT_WITH_PENALTY, 25))
                .isNull();

        // Does not qualify for penalty -> returns original score
        assertThat(LateDeliveryPolicy.applyLatePenalty(
                score, false, deadline.minusMinutes(5), deadline, LatePolicy.ACCEPT_WITH_PENALTY, 25))
                .isEqualTo(score);
    }
}
