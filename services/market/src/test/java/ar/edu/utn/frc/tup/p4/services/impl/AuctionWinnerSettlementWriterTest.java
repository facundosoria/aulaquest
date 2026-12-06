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
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.StartOutcome;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit coverage of the hold expiry extension sent when the winner settlement starts (US-8397). */
@DisplayName("Winner settlement start: hold expiry extension")
class AuctionWinnerSettlementWriterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 30);
    private static final UUID AUCTION_ID = UUID.fromString("00000000-0000-0000-0000-000000000831");
    private static final long BID_ID = 7L;
    private static final long STEP_ID = 9L;

    private final AuctionRepository auctions = mock(AuctionRepository.class);
    private final AuctionBidRepository bids = mock(AuctionBidRepository.class);
    private final AuctionSettlementStepRepository steps = mock(AuctionSettlementStepRepository.class);
    private final AuctionSettlementLedger ledger = mock(AuctionSettlementLedger.class);
    private final BankHoldClient bankHoldClient = mock(BankHoldClient.class);
    private final AuctionSettlementRetryPolicy retryPolicy = mock(AuctionSettlementRetryPolicy.class);
    private final AiCreditOrderService aiCreditOrderService = mock(AiCreditOrderService.class);
    private final CourseCatalogOfferRepository offerRepository = mock(CourseCatalogOfferRepository.class);
    private final AuctionBidReleaser releaser = mock(AuctionBidReleaser.class);
    private final AuctionBidsResourceSignal bidsSignal = mock(AuctionBidsResourceSignal.class);

    private AuctionWinnerSettlementWriter writer;
    private AuctionBidEntity winningBid;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        writer = new AuctionWinnerSettlementWriter(auctions, bids, steps, ledger, bankHoldClient,
                new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16)), retryPolicy, clock,
                aiCreditOrderService, offerRepository, releaser, bidsSignal);
    }

    @Test
    void start_should_extendTheHoldThenConfirm_when_theAuctionEndedNormally() {
        AuctionEntity auction = evaluating(NOW.minusSeconds(30));

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.STARTED);

        InOrder order = inOrder(bankHoldClient);
        order.verify(bankHoldClient).extendHoldsExpiry(any(SagaRouting.class),
                eq(new HoldExpiryExtendRequestDto(AUCTION_ID.toString(), "c1",
                        Instant.parse("2026-10-26T09:30:00Z"))), any(UUID.class));
        order.verify(bankHoldClient).confirmHold(any(SagaRouting.class),
                any(BankHoldConfirmRequestDto.class), any(UUID.class));
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(winningBid.getStatus()).isEqualTo(AuctionBidStatus.WINNING);
        verify(bidsSignal).changed(winningBid);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void start_should_alwaysExtendWithTheAuctionId_andWithTheBidOrderIdOnlyWhenItDiffers(boolean reEntered) {
        evaluating(NOW.minusSeconds(30), reEntered);

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.STARTED);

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
    void start_should_onlyConfirm_when_theAuctionWasClosedBeforeItsScheduledEnd() {
        evaluating(NOW.plusMinutes(60));

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.STARTED);

        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any());
        verify(bankHoldClient).confirmHold(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class),
                any(UUID.class));
    }

    @Test
    void start_aiCredits_whenReservedAndDeliverable_chargesHold() {
        AuctionEntity auction = evaluating(NOW.minusSeconds(30));
        auction.setSourceOfferId(42L);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).capacityPoolId(poolId).build();
        when(offerRepository.findById(42L)).thenReturn(Optional.of(offer));

        AiCreditOrderEntity order = AiCreditOrderEntity.builder()
                .reservationStatus(AiCreditReservationStatus.RESERVED).build();
        when(aiCreditOrderService.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(order));

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.STARTED);
        verify(bankHoldClient).confirmHold(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class), any(UUID.class));
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        verify(bidsSignal).changed(winningBid);
    }

    @Test
    void start_aiCredits_whenReservationRejected_releasesHoldAndFails() {
        AuctionEntity auction = evaluating(NOW.minusSeconds(30));
        auction.setSourceOfferId(42L);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).capacityPoolId(poolId).build();
        when(offerRepository.findById(42L)).thenReturn(Optional.of(offer));

        AiCreditOrderEntity order = AiCreditOrderEntity.builder()
                .reservationStatus(AiCreditReservationStatus.REJECTED).build();
        when(aiCreditOrderService.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(order));

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.WINNER_HOLD_UNAVAILABLE);
        verify(releaser).releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(bankHoldClient, never()).confirmHold(any(), any(), any());
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        verifyNoInteractions(bidsSignal);
    }

    @Test
    void start_aiCredits_whenReservationIsBeingCancelled_releasesHoldAndFails() {
        AuctionEntity auction = evaluating(NOW.minusSeconds(30));
        auction.setSourceOfferId(42L);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .id(42L).capacityPoolId(poolId).build();
        when(offerRepository.findById(42L)).thenReturn(Optional.of(offer));

        AiCreditOrderEntity order = AiCreditOrderEntity.builder()
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED).nextAttemptAt(NOW).build();
        when(aiCreditOrderService.findByLlmOrderId(AUCTION_ID)).thenReturn(Optional.of(order));

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.WINNER_HOLD_UNAVAILABLE);
        verify(releaser).releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(bankHoldClient, never()).confirmHold(any(), any(), any());
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
    }

    @Test
    void start_aiCredits_whenCapacityPoolMissing_releasesHoldAndFails() {
        AuctionEntity auction = evaluating(NOW.minusSeconds(30));
        auction.setSourceOfferId(42L);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50)
                .templateId("tpl-ai-credits").itemName("AI Credits").build());
        when(offerRepository.findById(42L)).thenReturn(Optional.empty());

        assertThat(writer.start(ORG_A, AUCTION_ID, 3L)).isEqualTo(StartOutcome.WINNER_HOLD_UNAVAILABLE);
        verify(releaser).releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);
        verify(bankHoldClient, never()).confirmHold(any(), any(), any());
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
    }

    private AuctionEntity evaluating(LocalDateTime endsAt) {
        return evaluating(endsAt, false);
    }

    private AuctionEntity evaluating(LocalDateTime endsAt, boolean reEntered) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        ReflectionTestUtils.setField(auction, "version", 3L);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("c1");
        auction.setStatus(AuctionStatus.EVALUATING_WINNER);
        auction.setEndsAt(endsAt);
        auction.setWinnerBidId(BID_ID);
        AuctionBidEntity bid = reEntered
                ? AuctionBidEntity.reenter(auction, "student-1", new BigDecimal("100.00"))
                : AuctionBidEntity.place(auction, "student-1", new BigDecimal("100.00"));
        winningBid = bid;
        ReflectionTestUtils.setField(bid, "id", BID_ID);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.setHoldId("hold-1");
        AuctionSettlementStepEntity step = mock(AuctionSettlementStepEntity.class);
        when(step.getId()).thenReturn(STEP_ID);
        when(step.getStatus()).thenReturn(AuctionSettlementStepStatus.PENDING);
        when(auctions.findWinnerBidIdById(AUCTION_ID)).thenReturn(Optional.of(BID_ID));
        when(bids.findByOrganizationIdAndIdForUpdate(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(auction));
        when(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LEDGER_CONFIRM, BID_ID))
                .thenReturn(Optional.of(step));
        return auction;
    }
}
