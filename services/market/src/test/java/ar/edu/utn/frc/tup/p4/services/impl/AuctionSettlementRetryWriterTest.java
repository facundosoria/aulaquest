package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.RetryOutcome;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit coverage of the hold expiry extension sent again by the charge retry (US-8397). */
@DisplayName("Settlement retry: hold expiry extension")
class AuctionSettlementRetryWriterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 30);
    private static final UUID AUCTION_ID = UUID.fromString("00000000-0000-0000-0000-000000000832");
    private static final long BID_ID = 7L;
    private static final long STEP_ID = 9L;

    private final AuctionRepository auctions = mock(AuctionRepository.class);
    private final AuctionBidRepository bids = mock(AuctionBidRepository.class);
    private final AuctionSettlementStepRepository steps = mock(AuctionSettlementStepRepository.class);
    private final AuctionSettlementLedger ledger = mock(AuctionSettlementLedger.class);
    private final BankHoldClient bankHoldClient = mock(BankHoldClient.class);
    private final AuctionItemDeliveryDispatcher itemDelivery = mock(AuctionItemDeliveryDispatcher.class);
    private final AuctionSettlementRetryPolicy retryPolicy = mock(AuctionSettlementRetryPolicy.class);
    private final AuctionSettlementCommandReplay commandReplay = mock(AuctionSettlementCommandReplay.class);
    private final AiCreditOrderService aiCreditOrderService = mock(AiCreditOrderService.class);
    private final CourseCatalogOfferRepository offerRepository = mock(CourseCatalogOfferRepository.class);
    private final AuctionBidReleaser releaser = mock(AuctionBidReleaser.class);
    private final AuctionSettlementCloser closer = mock(AuctionSettlementCloser.class);

    private AuctionSettlementRetryWriter writer;
    private AuctionBidEntity winningBid;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        writer = new AuctionSettlementRetryWriter(auctions, bids, steps, ledger, bankHoldClient, itemDelivery,
                new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16)), retryPolicy, clock, commandReplay,
                aiCreditOrderService, offerRepository, releaser, closer);
        when(retryPolicy.getMaxAttempts()).thenReturn(5);
    }

    @Test
    void retry_should_extendTheHoldThenConfirm_when_theAuctionEndedNormally() {
        givenConfirmingLedger(NOW.minusMinutes(10));

        assertThat(writer.retry(ORG_A, STEP_ID)).isEqualTo(RetryOutcome.RETRIED);

        InOrder order = inOrder(bankHoldClient);
        order.verify(bankHoldClient).extendHoldsExpiry(any(SagaRouting.class),
                eq(new HoldExpiryExtendRequestDto(AUCTION_ID.toString(), "c1",
                        Instant.parse("2026-10-26T09:30:00Z"))), any(UUID.class));
        order.verify(bankHoldClient).confirmHold(any(SagaRouting.class),
                any(BankHoldConfirmRequestDto.class), any(UUID.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void retry_should_alwaysExtendWithTheAuctionId_andWithTheBidOrderIdOnlyWhenItDiffers(boolean reEntered) {
        givenConfirmingLedger(NOW.minusMinutes(10), reEntered);

        assertThat(writer.retry(ORG_A, STEP_ID)).isEqualTo(RetryOutcome.RETRIED);

        org.mockito.ArgumentCaptor<HoldExpiryExtendRequestDto> sent =
                org.mockito.ArgumentCaptor.forClass(HoldExpiryExtendRequestDto.class);
        verify(bankHoldClient, org.mockito.Mockito.times(reEntered ? 2 : 1))
                .extendHoldsExpiry(any(SagaRouting.class), sent.capture(), any(UUID.class));
        assertThat(sent.getAllValues()).extracting(HoldExpiryExtendRequestDto::orderId)
                .containsExactlyElementsOf(reEntered
                        ? java.util.List.of(AUCTION_ID.toString(), winningBid.getHoldOrderId().toString())
                        : java.util.List.of(AUCTION_ID.toString()));
        assertThat(sent.getAllValues()).extracting(HoldExpiryExtendRequestDto::newExpiresAt)
                .containsOnly(Instant.parse("2026-10-26T09:30:00Z"));
        assertThat(winningBid.getHoldOrderId().equals(AUCTION_ID)).isEqualTo(!reEntered);
    }

    @Test
    void retry_should_onlyConfirm_when_theAuctionWasClosedBeforeItsScheduledEnd() {
        givenConfirmingLedger(NOW.plusMinutes(60));

        assertThat(writer.retry(ORG_A, STEP_ID)).isEqualTo(RetryOutcome.RETRIED);

        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
        verify(bankHoldClient).confirmHold(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class),
                any(UUID.class));
    }

    @Test
    void retry_aiCredits_resendDelivery_requestsDeliveryAndConfirmsAndCloses() {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("c1");
        auction.setStatus(AuctionStatus.CREDITING_ITEM);
        auction.setEndsAt(NOW.minusMinutes(10));
        auction.setWinnerBidId(BID_ID);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-1", new BigDecimal("100.00"));
        ReflectionTestUtils.setField(bid, "id", BID_ID);
        bid.setStatus(AuctionBidStatus.WINNING);
        bid.setHoldId("hold-1");
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        when(step.getId()).thenReturn(STEP_ID);
        when(step.getAuctionId()).thenReturn(AUCTION_ID);
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.ITEM_CREDIT);
        when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.FAILED);
        when(step.getNextAttemptAt()).thenReturn(NOW.minusSeconds(1));
        when(step.hasAttemptsLeft(5)).thenReturn(true);
        when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction));

        assertThat(writer.retry(ORG_A, STEP_ID)).isEqualTo(RetryOutcome.RETRIED);

        verify(aiCreditOrderService).scheduleDelivery(AUCTION_ID, "hold-1",
                new ar.edu.utn.frc.tup.p4.models.AiCreditCharge(AUCTION_ID.toString(), new BigDecimal("100.00")));
        verify(ledger).markConfirmed(ORG_A, STEP_ID, null);
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.RELEASING_LOSERS);
        verify(closer).closeIfSettled(AUCTION_ID);
    }

    private void givenConfirmingLedger(LocalDateTime endsAt) {
        givenConfirmingLedger(endsAt, false);
    }

    private void givenConfirmingLedger(LocalDateTime endsAt, boolean reEntered) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("c1");
        auction.setStatus(AuctionStatus.CONFIRMING_LEDGER);
        auction.setEndsAt(endsAt);
        auction.setWinnerBidId(BID_ID);
        AuctionBidEntity bid = reEntered
                ? AuctionBidEntity.reenter(auction, "student-1", new BigDecimal("100.00"))
                : AuctionBidEntity.place(auction, "student-1", new BigDecimal("100.00"));
        winningBid = bid;
        ReflectionTestUtils.setField(bid, "id", BID_ID);
        bid.setStatus(AuctionBidStatus.WINNING);
        bid.setHoldId("hold-1");
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        when(step.getId()).thenReturn(STEP_ID);
        when(step.getAuctionId()).thenReturn(AUCTION_ID);
        when(step.getStepType()).thenReturn(AuctionSettlementStepType.LEDGER_CONFIRM);
        when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.FAILED);
        when(step.getNextAttemptAt()).thenReturn(NOW.minusSeconds(1));
        when(step.hasAttemptsLeft(5)).thenReturn(true);
        when(steps.findBidIdByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(BID_ID));
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(steps.findByOrganizationIdAndId(ORG_A, STEP_ID)).thenReturn(Optional.of(step));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction));
    }
}
