package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldConfirmSettlement;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementAdminActionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.DispatchOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link AuctionLoserReleaseWriter} (US #8397, Task
 * #8419): one {@code AUCTION_LOST} release per due step, recorded on the step
 * in the same call, and never for a step that is not a due release.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionLoserReleaseWriter")
class AuctionLoserReleaseWriterTest {

    private static final long STEP_ID = 5L;
    private static final long BID_ID = 11L;
    private static final UUID AUCTION_ID = UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 22, 12, 0);

    @Mock
    private AuctionSettlementStepRepository steps;
    @Mock
    private AuctionHoldReleaseObservationRepository observations;
    @Mock
    private AuctionBidRepository bids;
    @Mock
    private AuctionRepository auctions;
    @Mock
    private AuctionSettlementLedger ledger;
    @Mock
    private BankHoldClient bankHoldClient;
    @Mock
    private AuctionSettlementStepEntity step;
    @Mock
    private AuctionBidEntity bid;
    @Mock
    private AuctionSettlementAdminActionRepository adminActions;
    @Mock
    private AuctionSettlementCommandReplay commandReplay;

    private AuctionLoserReleaseWriter writer;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        lenient().when(step.hasAttemptsLeft(3)).thenReturn(true);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        auction = new AuctionEntity();
        auction.setStatus(AuctionStatus.RELEASING_LOSERS);
        lenient().when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(auction));
        lenient().when(bid.getAuctionId()).thenReturn(AUCTION_ID);
        writer = new AuctionLoserReleaseWriter(steps, observations, bids, auctions, ledger, bankHoldClient,
                adminActions, new AuctionSettlementRetryPolicy(java.time.Duration.ofMinutes(5), 3),
                org.mockito.Mockito.mock(AuctionSettlementCloser.class), clock, commandReplay);
    }

    private void dueStep(AuctionSettlementStepStatus status, LocalDateTime next, String holdId) {
        dueStep(AuctionSettlementStepType.LOSER_RELEASE, status, next, holdId);
    }

    private void dueStep(AuctionSettlementStepType type, AuctionSettlementStepStatus status, LocalDateTime next,
            String holdId) {
        lenient().when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        lenient().when(step.getStepType()).thenReturn(type);
        lenient().when(step.getId()).thenReturn(STEP_ID);
        lenient().when(step.getOrganizationId()).thenReturn(ORG_A);
        lenient().when(step.getAuctionId()).thenReturn(AUCTION_ID);
        when(step.getStatus()).thenReturn(status);
        when(step.getNextAttemptAt()).thenReturn(next);
        lenient().when(step.getBidId()).thenReturn(BID_ID);
        lenient().when(step.getHoldId()).thenReturn(holdId);
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        lenient().when(bid.getHoldId()).thenReturn(holdId);
        lenient().when(bid.getOrganizationId()).thenReturn(ORG_A);
    }

    @Test
    @DisplayName("dispatch: writes one AUCTION_LOST release for the bid's account and records the attempt")
    void dispatch_shouldWriteReleaseAndRecordAttempt_whenStepIsPending() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        when(bid.getId()).thenReturn(BID_ID);
        when(bid.getStudentId()).thenReturn("usr-a");
        when(bid.getCourseId()).thenReturn("COURSE_A");
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        DispatchOutcome outcome = writer.dispatch(ORG_A, STEP_ID);

        assertThat(outcome).isEqualTo(DispatchOutcome.DISPATCHED);
        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        ArgumentCaptor<UUID> commandId = ArgumentCaptor.forClass(UUID.class);
        InOrder order = inOrder(bankHoldClient, ledger);
        order.verify(bankHoldClient).releaseHold(eq(SagaRouting.auctionBid(BID_ID, "usr-a", "COURSE_A", ORG_A)),
                request.capture(), commandId.capture());
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, commandId.getValue(), NOW.plusMinutes(5));
        assertThat(request.getValue().holdId()).isEqualTo("hld-1");
        assertThat(request.getValue().releaseReason()).isEqualTo(BankHoldReleaseReason.AUCTION_LOST);
    }

    @Test
    @DisplayName("dispatch: a loser charge confirms the bid's hold for its account and records the attempt")
    void dispatch_shouldWriteConfirmAndRecordAttempt_whenStepIsAPendingCharge() {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        when(bid.getId()).thenReturn(BID_ID);
        when(bid.getStudentId()).thenReturn("usr-a");
        when(bid.getCourseId()).thenReturn("COURSE_A");
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.DISPATCHED);

        ArgumentCaptor<UUID> commandId = ArgumentCaptor.forClass(UUID.class);
        InOrder order = inOrder(bankHoldClient, ledger);
        order.verify(bankHoldClient).confirmHold(eq(SagaRouting.auctionBid(BID_ID, "usr-a", "COURSE_A", ORG_A)),
                eq(new BankHoldConfirmRequestDto(null, "hld-1", BankHoldConfirmSettlement.AUCTION_LOST)),
                commandId.capture());
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, commandId.getValue(), NOW.plusMinutes(5));
        verify(bankHoldClient, never()).releaseHold(any(), any(), any());
    }

    @Test
    @DisplayName("dispatch: a charge whose answer is unknown replays its command instead of a new one")
    void dispatch_shouldReplayTheCharge_whenTheLastCommandGotNoAnswer() {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.IN_FLIGHT, NOW, "hld-1");
        UUID sent = UUID.randomUUID();
        when(step.getCommandEventId()).thenReturn(sent);
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.RETRIED);

        verify(commandReplay).replay(sent);
        verify(ledger).recordAttempt(ORG_A, STEP_ID, sent, NOW.plusMinutes(5));
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: a charge with its attempts spent is left failed and nothing is sent")
    void dispatch_shouldExhaustTheCharge_whenNoAttemptIsLeft() {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.IN_FLIGHT, NOW, "hld-1");
        when(step.hasAttemptsLeft(3)).thenReturn(false);
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.EXHAUSTED);

        verify(ledger).markFailed(ORG_A, STEP_ID, "RETRIES_EXHAUSTED: NO_ANSWER", null, null);
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: a charge of a cancelled auction is failed as AUCTION_CANCELLED and nothing is sent")
    void dispatch_shouldFailTheCharge_whenTheAdministratorCancelledTheAuction() {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        when(adminActions.existsByOrganizationIdAndAuctionIdAndAction(ORG_A, AUCTION_ID,
                AuctionSettlementAdminActionType.CANCEL)).thenReturn(true);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.CANCELLED);

        verify(ledger).markFailed(ORG_A, STEP_ID, "AUCTION_CANCELLED", null, null);
        verifyNoInteractions(bankHoldClient);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "CONFIRMING_LEDGER", "CREDITING_ITEM",
            "FAILED_SETTLEMENT", "CANCELLED", "CLOSED"})
    @DisplayName("dispatch: no charge is sent, and the step is untouched, unless the auction is RELEASING_LOSERS")
    void dispatch_shouldSendNoCharge_whenTheAuctionIsNotReleasingLosers(AuctionStatus status) {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        auction.setStatus(status);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.NOT_RELEASING);

        verifyNoInteractions(bankHoldClient, ledger);
    }

    @Test
    @DisplayName("dispatch: a hold Accounting already released fails the charge instead of confirming it")
    void dispatch_shouldFailTheCharge_whenTheHoldWasAlreadyReleased() {
        dueStep(AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, UUID.randomUUID(),
                        "HOLD_EXPIRED", NOW)));

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.ALREADY_RELEASED);

        verify(ledger).markFailed(ORG_A, STEP_ID, AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR, null, null);
        verify(ledger, never()).markConfirmed(any(), any(), any());
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: a release Accounting already made confirms the step and sends nothing")
    void dispatch_shouldConfirmFromObservation_whenHoldWasAlreadyReleased() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        UUID answer = UUID.randomUUID();
        when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, answer, "ACCOUNT_DEACTIVATED", NOW)));

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.RELEASED_BY_ACCOUNTING);

        InOrder order = inOrder(ledger);
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, answer, null);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        verifyNoInteractions(bankHoldClient);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "CONFIRMING_LEDGER", "CREDITING_ITEM",
            "FAILED_SETTLEMENT", "CANCELLED", "CLOSED"})
    @DisplayName("dispatch: no release is sent, and the step is untouched, unless the auction is RELEASING_LOSERS")
    void dispatch_shouldSendNothing_whenTheAuctionIsNotReleasingLosers(AuctionStatus status) {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        auction.setStatus(status);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.NOT_RELEASING);

        verifyNoInteractions(bankHoldClient, ledger);
    }

    @Test
    @DisplayName("dispatch: a release Accounting already made confirms the step even if the auction failed")
    void dispatch_shouldConfirmFromObservation_whenTheAuctionIsNotReleasingLosers() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        auction.setStatus(AuctionStatus.FAILED_SETTLEMENT);
        UUID answer = UUID.randomUUID();
        when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, answer, "ACCOUNT_DEACTIVATED", NOW)));

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.RELEASED_BY_ACCOUNTING);

        verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: a failed step whose next attempt is due is sent again")
    void dispatch_shouldSend_whenFailedStepHasDueNextAttempt() {
        dueStep(AuctionSettlementStepStatus.FAILED, NOW.minusMinutes(1), "hld-1");
        when(bid.getId()).thenReturn(BID_ID);
        when(bid.getStudentId()).thenReturn("usr-a");
        when(bid.getCourseId()).thenReturn("COURSE_A");
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.DISPATCHED);

        verify(ledger).recordAttempt(eq(ORG_A), eq(STEP_ID), any(UUID.class), eq(NOW.plusMinutes(5)));
    }

    @Test
    @DisplayName("dispatch: uses the bid's hold when the step kept none")
    void dispatch_shouldUseBidHold_whenStepHasNoHold() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, null);
        when(bid.getHoldId()).thenReturn("hld-bid");
        when(bid.getId()).thenReturn(BID_ID);
        when(bid.getStudentId()).thenReturn("usr-a");
        when(bid.getCourseId()).thenReturn("COURSE_A");
        when(bid.getStatus()).thenReturn(AuctionBidStatus.OUTBID);

        writer.dispatch(ORG_A, STEP_ID);

        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), request.capture(), any(UUID.class));
        assertThat(request.getValue().holdId()).isEqualTo("hld-bid");
    }

    @Test
    @DisplayName("dispatch: a bid with no hold sends nothing and marks the step failed with no retry")
    void dispatch_shouldMarkFailed_whenBidHasNoHold() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-stale-snapshot");
        when(bid.getHoldId()).thenReturn(null);
        lenient().when(bid.getId()).thenReturn(BID_ID);
        lenient().when(bid.getStudentId()).thenReturn("usr-a");
        lenient().when(bid.getCourseId()).thenReturn("COURSE_A");

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.NO_HOLD);

        verify(ledger).markFailed(ORG_A, STEP_ID, AuctionLoserReleaseWriter.NO_HOLD_ERROR, null, null);
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: an already released bid sends nothing and marks the step failed with no retry")
    void dispatch_shouldMarkFailed_whenBidAlreadyReleased() {
        dueStep(AuctionSettlementStepStatus.PENDING, NOW, "hld-1");
        when(bid.getStatus()).thenReturn(AuctionBidStatus.RELEASED);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.ALREADY_RELEASED);

        verify(ledger).markFailed(ORG_A, STEP_ID, AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR, null, null);
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("dispatch: an in-flight or confirmed step never gets a second release")
    void dispatch_shouldSkip_whenStepIsInFlightOrConfirmed() {
        for (AuctionSettlementStepStatus status : new AuctionSettlementStepStatus[] {
            AuctionSettlementStepStatus.IN_FLIGHT, AuctionSettlementStepStatus.CONFIRMED}) {
            lenient().when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
            when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
            lenient().when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
            when(step.getStepType()).thenReturn(AuctionSettlementStepType.LOSER_RELEASE);
            when(step.getStatus()).thenReturn(status);

            assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);
        }

        verifyNoInteractions(bankHoldClient, ledger);
    }

    @Test
    @DisplayName("dispatch: a failed step with no next attempt, or a future one, is not sent")
    void dispatch_shouldSkip_whenFailedStepIsNotDue() {
        lenient().when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        lenient().when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.LOSER_RELEASE);
        when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.FAILED);
        when(step.getNextAttemptAt()).thenReturn(null, NOW.plusSeconds(1));

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);
        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);

        verifyNoInteractions(bankHoldClient, ledger);
    }

    @Test
    @DisplayName("dispatch: a missing step or one of another type is skipped")
    void dispatch_shouldSkip_whenStepIsMissingOrNotARelease() {
        lenient().when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        lenient().when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.empty(), Optional.of(step));
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.ITEM_CREDIT);

        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);
        assertThat(writer.dispatch(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);

        verify(bankHoldClient, never()).releaseHold(any(), any(), any());
        verifyNoInteractions(ledger);
    }

    private void failedAsAlreadyReleased(String lastError) {
        when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.LOSER_RELEASE);
        when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.FAILED);
        lenient().when(step.getLastError()).thenReturn(lastError);
        lenient().when(step.getHoldId()).thenReturn("hld-1");
    }

    @Test
    @DisplayName("confirmExpired: a step failed as BID_ALREADY_RELEASED with an expiry observation is confirmed, no command")
    void confirmExpired_shouldConfirmFromExpiry_whenFailedAsAlreadyReleased() {
        failedAsAlreadyReleased(AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR);
        UUID answer = UUID.randomUUID();
        when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, answer,
                        AuctionHoldReleaseObservationEntity.EXPIRED_REASON, NOW)));

        assertThat(writer.confirmExpired(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.RELEASED_BY_ACCOUNTING);

        InOrder order = inOrder(ledger);
        order.verify(ledger).recordAttempt(ORG_A, STEP_ID, answer, null);
        order.verify(ledger).markConfirmed(ORG_A, STEP_ID, answer);
        verifyNoInteractions(bankHoldClient);
    }

    @Test
    @DisplayName("confirmExpired: a release observation that is not an expiry leaves the failed step alone")
    void confirmExpired_shouldSkip_whenObservationIsNotAnExpiry() {
        failedAsAlreadyReleased(AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR);
        when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, UUID.randomUUID(), "AUCTION_LOST", NOW)));

        assertThat(writer.confirmExpired(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);

        verifyNoInteractions(ledger, bankHoldClient);
    }

    @Test
    @DisplayName("confirmExpired: a failed loser charge is never confirmed from an expiry observation")
    void confirmExpired_shouldSkip_whenTheStepIsALoserCharge() {
        when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.LOSER_CHARGE);
        lenient().when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.FAILED);
        lenient().when(step.getLastError()).thenReturn(AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR);
        lenient().when(step.getHoldId()).thenReturn("hld-1");
        lenient().when(observations.findByOrganizationIdAndHoldId(ORG_A, "hld-1")).thenReturn(Optional.of(
                AuctionHoldReleaseObservationEntity.observe(ORG_A, "hld-1", BID_ID, UUID.randomUUID(),
                        AuctionHoldReleaseObservationEntity.EXPIRED_REASON, NOW)));

        assertThat(writer.confirmExpired(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);

        verifyNoInteractions(ledger, bankHoldClient);
    }

    @Test
    @DisplayName("confirmExpired: a step failed for another reason is not touched")
    void confirmExpired_shouldSkip_whenFailureIsNotAlreadyReleased() {
        failedAsAlreadyReleased(AuctionLoserReleaseWriter.NO_HOLD_ERROR);

        assertThat(writer.confirmExpired(ORG_A, STEP_ID)).isEqualTo(DispatchOutcome.SKIPPED);

        verifyNoInteractions(ledger, bankHoldClient);
    }
}
