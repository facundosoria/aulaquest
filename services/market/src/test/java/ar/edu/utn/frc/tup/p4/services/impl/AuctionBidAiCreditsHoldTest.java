package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The hold of a bid on an AI credits lot carries {@code offer_id} and
 * {@code credits_quantity} (tpi-market#375, part 2), so Accounting can refund
 * an undelivered lot later; every other hold stays as it was.
 */
@ExtendWith(MockitoExtension.class)
class AuctionBidAiCreditsHoldTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = TestUsers.id("student-1");
    private static final String KEY = "bid-key-1";
    private static final UUID AUCTION_ID = UUID.fromString("0b7f6a51-3b1e-4f53-9d6c-0b38c2f2a9e1");
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-21T12:00:00");
    private static final long SOURCE_OFFER_ID = 42L;
    private static final int CREDITS = 50;

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionBidAttemptRepository attempts;
    @Mock private AuctionBidExclusionRepository exclusions;
    @Mock private PurchaseValidationService validation;
    @Mock private RequestFingerprintService fingerprints;
    @Mock private AuctionBidAdmissionPolicy policy;
    @Mock private TransactionTemplate transactions;
    @Mock private BankHoldClient bankHoldClient;
    @Mock private TransactionStatus transactionStatus;
    @Mock private AuctionBidWithdrawalService withdrawalService;

    private AuctionBidServiceImpl service;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        service = new AuctionBidServiceImpl(auctions, bids, attempts, exclusions, validation, fingerprints,
                policy, transactions, bankHoldClient, new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16)),
                Clock.fixed(Instant.parse("2026-10-21T12:00:00Z"), ZoneOffset.UTC), withdrawalService);
        auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setCourseId(COURSE);
        auction.setMode(AuctionMode.BLIND);
        auction.setFinalPhaseMinutes(5);
        auction.setEndsAt(NOW.plusMinutes(30));
    }

    @Test
    @DisplayName("first bid on an AI credits lot: the hold carries the source offer and the lot credits")
    void firstBid_onAiCreditsLot_carriesOfferAndCredits() {
        aiCreditsLot(SOURCE_OFFER_ID, CREDITS);
        prepareFirstEntry(Optional.empty());

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00"));

        BankHoldRequestDto hold = capturedHold();
        assertThat(hold.orderId()).isEqualTo(AUCTION_ID.toString());
        assertThat(hold.orderType()).isEqualTo("AUCTION_BID");
        assertThat(hold.offerId()).isEqualTo("42");
        assertThat(hold.creditsQuantity()).isEqualTo(CREDITS);
        assertThat(hold.amount()).isEqualByComparingTo("130.00");
        assertThat(hold.ttlSeconds()).isPositive();
    }

    @Test
    @DisplayName("re-entry on an AI credits lot: the new hold also carries offer and credits, with its own order id")
    void reEntry_onAiCreditsLot_carriesOfferAndCreditsWithItsOwnOrderId() {
        aiCreditsLot(SOURCE_OFFER_ID, CREDITS);
        auction.setAllowRebidAfterWithdrawal(true);
        prepareFirstEntry(Optional.of(releasedWithdrawnBid()));

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("150.00"));

        BankHoldRequestDto hold = capturedHold();
        assertThat(hold.orderId()).isNotEqualTo(AUCTION_ID.toString());
        assertThat(hold.offerId()).isEqualTo("42");
        assertThat(hold.creditsQuantity()).isEqualTo(CREDITS);
    }

    @Test
    @DisplayName("the offer id travels as a canonical decimal, also for large ids")
    void largeOfferId_travelsAsCanonicalDecimal() {
        aiCreditsLot(9_007_199_254_740_993L, 10);
        prepareFirstEntry(Optional.empty());

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00"));

        BankHoldRequestDto hold = capturedHold();
        assertThat(hold.offerId()).isEqualTo("9007199254740993");
        assertThat(hold.creditsQuantity()).isEqualTo(10);
    }

    @ParameterizedTest(name = "{0} lot: no purchase reference")
    @EnumSource(value = ItemType.class, names = "AI_CREDITS", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("a lot of any other item type keeps the hold without offer_id or credits_quantity")
    void otherItemTypes_keepTheHoldWithoutPurchaseReference(ItemType type) {
        auction.setSourceOfferId(SOURCE_OFFER_ID);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().itemType(type).build());
        prepareFirstEntry(Optional.empty());

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00"));

        BankHoldRequestDto hold = capturedHold();
        assertThat(hold.offerId()).isNull();
        assertThat(hold.creditsQuantity()).isNull();
    }

    @Test
    @DisplayName("an AI credits lot without a source offer sends no reference (its settlement fails unreserved)")
    void aiCreditsLotWithoutSourceOffer_sendsNoReference() {
        auction.setItemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.AI_CREDITS)
                .creditsQuantity(CREDITS).build());
        prepareFirstEntry(Optional.empty());

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00"));

        BankHoldRequestDto hold = capturedHold();
        assertThat(hold.offerId()).isNull();
        assertThat(hold.creditsQuantity()).isNull();
    }

    @Test
    @DisplayName("a confirmed bid raise on an AI credits lot is an increase: no new hold, no reference")
    void raise_onAiCreditsLot_isAnIncreaseWithoutNewHold() {
        aiCreditsLot(SOURCE_OFFER_ID, CREDITS);
        AuctionBidEntity own = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("120.00"));
        ReflectionTestUtils.setField(own, "id", 5L);
        own.setStatus(AuctionBidStatus.ACTIVE);
        own.setHoldId("hold-own");
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT,
                AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.of(own));
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID),
                any(Collection.class))).thenReturn(Optional.of(new BigDecimal("120.00")));
        when(policy.admit(any(), any(), any(), any(), any())).thenReturn(new AuctionBidAdmission(true));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(fingerprints.fingerprintContribution(eq(STUDENT), any(), eq(0L), any())).thenReturn("f".repeat(64));
        executeCallback();

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("140.00"));

        verify(bankHoldClient, never()).requestHold(any(), any());
        verify(bankHoldClient).increaseHold(any(SagaRouting.class),
                eq(new BankHoldIncreaseRequestDto("hold-own", new BigDecimal("140.00"))));
    }

    @Test
    @DisplayName("reference helper: AI credits lot with offer and credits")
    void helper_aiCreditsLot_returnsReference() {
        aiCreditsLot(7L, 30);

        assertThat(AuctionBidServiceImpl.aiCreditsLotReference(auction))
                .contains(new AuctionBidServiceImpl.AiCreditsLotReference("7", 30));
    }

    @Test
    @DisplayName("reference helper: no snapshot means no reference")
    void helper_withoutSnapshot_returnsEmpty() {
        auction.setSourceOfferId(SOURCE_OFFER_ID);

        assertThat(AuctionBidServiceImpl.aiCreditsLotReference(auction)).isEmpty();
    }

    @Test
    @DisplayName("reference helper: AI credits snapshot without credits means no reference")
    void helper_withoutCredits_returnsEmpty() {
        auction.setSourceOfferId(SOURCE_OFFER_ID);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.AI_CREDITS).build());

        assertThat(AuctionBidServiceImpl.aiCreditsLotReference(auction)).isEmpty();
    }

    @ParameterizedTest(name = "credits {0}: no reference")
    @ValueSource(ints = {0, -10})
    @DisplayName("reference helper: non-positive credits mean no reference (the hold DTO would reject them)")
    void helper_nonPositiveCredits_returnsEmpty(int credits) {
        aiCreditsLot(SOURCE_OFFER_ID, credits);

        assertThat(AuctionBidServiceImpl.aiCreditsLotReference(auction)).isEmpty();
    }

    @ParameterizedTest(name = "offer {0}: no reference")
    @ValueSource(longs = {0L, -1L})
    @DisplayName("reference helper: non-positive source offer means no reference")
    void helper_nonPositiveOffer_returnsEmpty(long offerId) {
        aiCreditsLot(offerId, CREDITS);

        assertThat(AuctionBidServiceImpl.aiCreditsLotReference(auction)).isEmpty();
    }

    private void aiCreditsLot(long offerId, int credits) {
        auction.setSourceOfferId(offerId);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.AI_CREDITS)
                .creditsQuantity(credits).build());
    }

    private BankHoldRequestDto capturedHold() {
        ArgumentCaptor<BankHoldRequestDto> hold = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), hold.capture());
        return hold.getValue();
    }

    private AuctionBidEntity releasedWithdrawnBid() {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("125.00"));
        ReflectionTestUtils.setField(bid, "id", 9L);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.setHoldId("hold-1");
        bid.withdraw(NOW.minusMinutes(5));
        bid.setStatus(AuctionBidStatus.RELEASED);
        return bid;
    }

    private void prepareFirstEntry(Optional<AuctionBidEntity> latest) {
        when(fingerprints.fingerprintContribution(eq(STUDENT), any(), eq(0L), any())).thenReturn("f".repeat(64));
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(eq(ORG_A), eq(AUCTION_ID),
                eq(STUDENT), any())).thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT,
                AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLatestBid(ORG_A, AUCTION_ID, STUDENT)).thenReturn(latest);
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID),
                any(Collection.class))).thenReturn(Optional.empty());
        when(policy.admit(any(), any(), any(), any(), any())).thenReturn(new AuctionBidAdmission(true));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(bids.saveAndFlush(any())).thenAnswer(invocation -> {
            AuctionBidEntity saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 12L);
            return saved;
        });
        executeCallback();
    }

    @SuppressWarnings("unchecked")
    private void executeCallback() {
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<Object>) invocation.getArgument(0)).doInTransaction(transactionStatus));
    }

    private static AuctionBidRequestDto request(String amount) {
        return new AuctionBidRequestDto(new BigDecimal(amount), KEY);
    }
}
