package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auction settlement step transitions")
class AuctionSettlementStepEntityTest {

    private static final UUID AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000003");
    private static final UUID COMMAND = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID ANSWER = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);

    @Test
    void pending_should_startDueNow_withoutAttempts() {
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, AUCTION,
                AuctionSettlementStepType.LOSER_RELEASE, 4L, "hold-4", NOW);

        assertThat(step.getAuctionId()).isEqualTo(AUCTION);
        assertThat(step.getStepType()).isEqualTo(AuctionSettlementStepType.LOSER_RELEASE);
        assertThat(step.getBidId()).isEqualTo(4L);
        assertThat(step.getHoldId()).isEqualTo("hold-4");
        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
        assertThat(step.getAttempts()).isZero();
        assertThat(step.getNextAttemptAt()).isEqualTo(NOW);
        assertThat(step.getCreatedAt()).isEqualTo(NOW);
        assertThat(step.getUpdatedAt()).isEqualTo(NOW);
        assertThat(step.getConfirmedAt()).isNull();
        assertThat(step.isResolved()).isFalse();
    }

    @Test
    void pending_should_reject_when_aRequiredValueIsMissing() {
        assertThatThrownBy(() -> AuctionSettlementStepEntity.pending(ORG_A, null, AuctionSettlementStepType.ITEM_CREDIT,
                1L, null, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionSettlementStepEntity.pending(ORG_A, AUCTION, null, 1L, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionSettlementStepEntity.pending(ORG_A, AUCTION, AuctionSettlementStepType.ITEM_CREDIT,
                null, null, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionSettlementStepEntity.pending(ORG_A, AUCTION, AuctionSettlementStepType.ITEM_CREDIT,
                1L, null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recordAttempt_should_countTheAttempt_and_keepTheCommandReference() {
        AuctionSettlementStepEntity step = pending();

        assertThat(step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW.plusSeconds(1))).isTrue();
        assertThat(step.recordAttempt(COMMAND, NOW.plusMinutes(10), NOW.plusMinutes(6))).isTrue();

        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(step.getAttempts()).isEqualTo(2);
        assertThat(step.getCommandEventId()).isEqualTo(COMMAND);
        assertThat(step.getNextAttemptAt()).isEqualTo(NOW.plusMinutes(10));
        assertThat(step.getUpdatedAt()).isEqualTo(NOW.plusMinutes(6));
        assertThat(step.isResolved()).isFalse();
    }

    @Test
    void recordAttempt_should_reject_when_theCommandReferenceIsMissing() {
        assertThatThrownBy(() -> pending().recordAttempt(null, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void markFailed_should_keepTheBoundedError_and_neverConfirm() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);

        assertThat(step.markFailed("x".repeat(600), ANSWER, null, NOW.plusSeconds(3))).isTrue();

        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(step.getLastError()).hasSize(AuctionSettlementStepEntity.LAST_ERROR_LENGTH);
        assertThat(step.getAnswerEventId()).isEqualTo(ANSWER);
        assertThat(step.getNextAttemptAt()).isNull();
        assertThat(step.getConfirmedAt()).isNull();
        assertThat(step.isResolved()).isFalse();
    }

    @Test
    void markFailed_should_allowARetryAttempt_afterwards() {
        AuctionSettlementStepEntity step = pending();
        step.markFailed("timeout", null, NOW.plusMinutes(1), NOW);

        assertThat(step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW.plusMinutes(1))).isTrue();
        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(step.getLastError()).isEqualTo("timeout");
    }

    @Test
    void markConfirmed_should_resolveTheStep_and_clearTheRetry() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);

        assertThat(step.markConfirmed(ANSWER, NOW.plusMinutes(1))).isTrue();

        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(step.getConfirmedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(step.getAnswerEventId()).isEqualTo(ANSWER);
        assertThat(step.getNextAttemptAt()).isNull();
        assertThat(step.isResolved()).isTrue();
    }

    @Test
    void markConfirmed_should_reject_when_thePositiveAnswerReferenceIsMissing() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);

        assertThatThrownBy(() -> step.markConfirmed(null, NOW.plusMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(step.isResolved()).isFalse();
    }

    @Test
    void markConfirmed_should_reject_when_noCommandWasEverSent() {
        AuctionSettlementStepEntity step = pending();

        assertThatThrownBy(() -> step.markConfirmed(ANSWER, NOW.plusMinutes(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
        assertThat(step.getConfirmedAt()).isNull();
    }

    @Nested
    @DisplayName("A confirmed step is terminal")
    class Confirmed {

        @Test
        void confirmedStep_should_ignoreLateAttemptsFailuresAndConfirmations() {
            AuctionSettlementStepEntity step = pending();
            step.recordAttempt(COMMAND, NOW, NOW);
            step.markConfirmed(ANSWER, NOW);
            UUID late = UUID.randomUUID();

            assertThat(step.recordAttempt(late, NOW.plusMinutes(1), NOW.plusMinutes(1))).isFalse();
            assertThat(step.markFailed("late rejection", late, NOW.plusMinutes(1), NOW.plusMinutes(1))).isFalse();
            assertThat(step.markConfirmed(late, NOW.plusMinutes(2))).isFalse();

            assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
            assertThat(step.getAttempts()).isEqualTo(1);
            assertThat(step.getLastError()).isNull();
            assertThat(step.getAnswerEventId()).isEqualTo(ANSWER);
            assertThat(step.getConfirmedAt()).isEqualTo(NOW);
            assertThat(step.getNextAttemptAt()).isNull();
            assertThat(step.getUpdatedAt()).isEqualTo(NOW);
        }
    }

    @Test
    void stepType_should_tellWhichStepsAreOnePerLosingBid() {
        assertThat(AuctionSettlementStepType.LOSER_RELEASE.isPerLosingBid()).isTrue();
        assertThat(AuctionSettlementStepType.ITEM_CREDIT.isPerLosingBid()).isFalse();
        assertThat(AuctionSettlementStepType.LEDGER_CONFIRM.isPerLosingBid()).isFalse();
    }

    private static AuctionSettlementStepEntity pending() {
        return AuctionSettlementStepEntity.pending(ORG_A, AUCTION, AuctionSettlementStepType.ITEM_CREDIT, 1L, "hold-1", NOW);
    }

    @Test
    void rearm_should_renewTheAttemptBudget_ofAFailedStep_andMakeItDueNow() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);
        step.markFailed("HOLD_EXPIRED", ANSWER, null, NOW.plusMinutes(1));

        assertThat(step.rearm(NOW.plusHours(1))).isTrue();

        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(step.getAttempts()).isZero();
        assertThat(step.getNextAttemptAt()).isEqualTo(NOW.plusHours(1));
        assertThat(step.getLastError()).isEqualTo("HOLD_EXPIRED");
        assertThat(step.getUpdatedAt()).isEqualTo(NOW.plusHours(1));
        assertThat(step.rearm(NOW.plusHours(2))).as("a re-armed step is already due").isFalse();
    }

    @Test
    void rearm_should_changeNothing_whenARecoveryIsAlreadyScheduled() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);
        step.markFailed("SERVICE_UNAVAILABLE", ANSWER, NOW.plusMinutes(5), NOW);

        assertThat(step.rearm(NOW.plusMinutes(1))).as("a transient failure is a scheduled recovery").isFalse();

        assertThat(step.getAttempts()).isEqualTo(1);
        assertThat(step.getNextAttemptAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @Test
    void rearm_should_changeNothing_whenTheStepIsNotFailed() {
        AuctionSettlementStepEntity inFlight = pending();
        inFlight.recordAttempt(COMMAND, NOW.plusMinutes(5), NOW);
        AuctionSettlementStepEntity confirmed = pending();
        confirmed.recordAttempt(COMMAND, null, NOW);
        confirmed.markConfirmed(ANSWER, NOW);

        assertThat(pending().rearm(NOW)).isFalse();
        assertThat(inFlight.rearm(NOW.plusHours(1))).isFalse();
        assertThat(confirmed.rearm(NOW.plusHours(1))).isFalse();
        assertThat(inFlight.getAttempts()).isEqualTo(1);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    void hasAttemptsLeft_should_compareTheSentCommandsWithTheBudget() {
        AuctionSettlementStepEntity step = pending();
        assertThat(step.hasAttemptsLeft(2)).isTrue();
        step.recordAttempt(COMMAND, NOW, NOW);
        assertThat(step.hasAttemptsLeft(2)).isTrue();
        step.recordAttempt(COMMAND, NOW, NOW);
        assertThat(step.hasAttemptsLeft(2)).isFalse();
    }
    @Test
    void recordAttempt_shouldClearPreviousNegativeAnswer_beforeAwaitingNewCommand() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW, NOW);
        step.markFailed("INTERNAL_ERROR", ANSWER, NOW, NOW);
        step.recordAttempt(UUID.randomUUID(), NOW.plusMinutes(5), NOW);
        assertThat(step.getAnswerEventId()).isNull();
        assertThat(step.getLastError()).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void markConfirmed_shouldAcceptSentCommand_afterBudgetRenewalBeforeNextSweep() {
        AuctionSettlementStepEntity step = pending();
        step.recordAttempt(COMMAND, NOW, NOW);
        step.markFailed("RETRIES_EXHAUSTED", null, null, NOW);
        step.rearm(NOW);
        assertThat(step.markConfirmed(ANSWER, NOW)).isTrue();
        assertThat(step.getAttempts()).isEqualTo(1);
        assertThat(step.getCommandEventId()).isEqualTo(COMMAND);
    }

}
