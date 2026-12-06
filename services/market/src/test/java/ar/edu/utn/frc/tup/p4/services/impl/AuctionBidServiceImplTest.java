package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidStudentExcludedException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Orchestration and idempotency tests for the pending bid transaction. */
@ExtendWith(MockitoExtension.class)
class AuctionBidServiceImplTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = ar.edu.utn.frc.tup.p4.support.TestUsers.id("student-1");
    private static final String KEY = "bid-key-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-21T12:00:00");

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
        auction.setMode(AuctionMode.VISIBLE);
        auction.setFinalPhaseMinutes(5);
        auction.setEndsAt(NOW.plusMinutes(30));
        when(fingerprints.fingerprintContribution(eq(STUDENT), any(), eq(0L), any()))
                .thenReturn("f".repeat(64));
    }

    @Test
    void confirmedBidIsIncreasedWithoutCreatingOrTouchingAnotherBid() {
        AuctionBidEntity existing = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("110.00"));
        ReflectionTestUtils.setField(existing, "id", 9L);
        existing.setStatus(AuctionBidStatus.ACTIVE);
        existing.setHoldId("hold-1");
        prepareImprovement(existing);
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        assertThat(response.status()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        assertThat(response.requestedTotalAmount()).isEqualByComparingTo("130.00");
        verify(attempts).saveAndFlush(any());
        verify(bids, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).requestHold(any(), any());
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldIncreaseRequestDto> increase =
                ArgumentCaptor.forClass(BankHoldIncreaseRequestDto.class);
        verify(bankHoldClient).increaseHold(routing.capture(), increase.capture());
        assertThat(routing.getValue().aggregateId()).isEqualTo(9L);
        assertThat(increase.getValue().holdId()).isEqualTo("hold-1");
        assertThat(increase.getValue().newTotalAmount()).isEqualByComparingTo("130.00");
        verify(policy).admit(eq(auction), eq(NOW), eq(new BigDecimal("130.00")),
                eq(existing), eq(new BigDecimal("110.00")));
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "REJECTED"})
    void unresolvedOrTerminalBidIsRejectedBeforeRequestingAnIncrease(AuctionBidStatus status) {
        AuctionBidEntity existing = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("110.00"));
        existing.setStatus(status);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(existing));
        executeCallback();

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        verify(attempts, never()).saveAndFlush(any());
        verify(bids, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).increaseHold(any(), any());
        verify(bankHoldClient, never()).requestHold(any(), any());
    }

    @Test
    void increase_shouldLockTheBidBeforeAdmittingTheImprovement() {
        AuctionBidEntity existing = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("110.00"));
        existing.setStatus(AuctionBidStatus.ACTIVE);
        existing.setHoldId("hold-1");
        prepareImprovement(existing);
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        verify(bids).findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT);
        verify(bids, never()).findLiveBid(ORG_A, AUCTION_ID, STUDENT);
    }

    @Test
    void reBid_afterTheRefundSettled_createsANewRowWithItsOwnHoldOrderId() {
        AuctionBidEntity released = releasedWithdrawnBid(9L, "hold-1");
        prepareReEntry(Optional.of(released));

        var response = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        assertThat(response.status()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        ArgumentCaptor<AuctionBidEntity> saved = ArgumentCaptor.forClass(AuctionBidEntity.class);
        verify(bids).saveAndFlush(saved.capture());
        AuctionBidEntity reEntry = saved.getValue();
        assertThat(reEntry).isNotSameAs(released);
        assertThat(reEntry.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(reEntry.getAmount()).isEqualByComparingTo("130.00");
        assertThat(reEntry.getHoldOrderId()).isNotEqualTo(AUCTION_ID).isNotEqualTo(released.getHoldOrderId());
        ArgumentCaptor<BankHoldRequestDto> hold = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), hold.capture());
        assertThat(hold.getValue().orderId()).isEqualTo(reEntry.getHoldOrderId().toString())
                .isNotEqualTo(AUCTION_ID.toString());
        assertThat(hold.getValue().amount()).isEqualByComparingTo("130.00");
        verify(bankHoldClient, never()).increaseHold(any(), any());
        assertThat(released.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(released.getHoldId()).isEqualTo("hold-1");
    }

    @Test
    void reBid_isAdmittedAsAFirstBid_withoutTheOldRowAsOwnBid() {
        prepareReEntry(Optional.of(releasedWithdrawnBid(9L, "hold-1")));

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        verify(policy).admit(eq(auction), eq(NOW), eq(new BigDecimal("130.00")), isNull(), any());
    }

    @Test
    void reBid_whileTheRefundOfTheWithdrawnRowIsPending_isRejectedWithoutWriting() {
        AuctionBidEntity withdrawing = releasedWithdrawnBid(9L, "hold-1");
        withdrawing.setStatus(AuctionBidStatus.WITHDRAWN);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLatestBid(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.of(withdrawing));
        executeCallback();

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        verify(policy, never()).admit(any(), any(), any(), any(), any());
        verify(attempts, never()).saveAndFlush(any());
        verify(bids, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).requestHold(any(), any());
    }

    @Test
    void reBid_withoutTheFlag_keepsTodaysConflict_evenWithNoExclusionRow() {
        auction.setAllowRebidAfterWithdrawal(false);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLatestBid(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(releasedWithdrawnBid(9L, "hold-1")));
        executeCallback();

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        verify(policy, never()).admit(any(), any(), any(), any(), any());
        verify(attempts, never()).saveAndFlush(any());
        verify(bids, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).requestHold(any(), any());
    }

    @Test
    void firstEverBid_keepsTheAuctionIdAsHoldOrderId() {
        prepareReEntry(Optional.empty());

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        ArgumentCaptor<AuctionBidEntity> saved = ArgumentCaptor.forClass(AuctionBidEntity.class);
        verify(bids).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getHoldOrderId()).isEqualTo(AUCTION_ID);
        ArgumentCaptor<BankHoldRequestDto> hold = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), hold.capture());
        assertThat(hold.getValue().orderId()).isEqualTo(AUCTION_ID.toString());
    }

    @Test
    void reBid_twice_usesADifferentHoldOrderIdEachTime() {
        prepareReEntry(Optional.of(releasedWithdrawnBid(9L, "hold-1")));

        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));
        service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("140.00", "bid-key-2"));

        ArgumentCaptor<BankHoldRequestDto> hold = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient, times(2)).requestHold(any(SagaRouting.class), hold.capture());
        assertThat(hold.getAllValues()).extracting(BankHoldRequestDto::orderId)
                .doesNotHaveDuplicates().doesNotContain(AUCTION_ID.toString());
    }

    private AuctionBidEntity releasedWithdrawnBid(long id, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("125.00"));
        ReflectionTestUtils.setField(bid, "id", id);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.setHoldId(holdId);
        bid.withdraw(NOW.minusMinutes(5));
        bid.setStatus(AuctionBidStatus.RELEASED);
        return bid;
    }

    /** Stubs a student with no live row and the given latest row, so the next bid is a first entry. */
    private void prepareReEntry(Optional<AuctionBidEntity> latest) {
        auction.setAllowRebidAfterWithdrawal(true);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(eq(ORG_A), eq(AUCTION_ID), eq(STUDENT), any()))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLatestBid(ORG_A, AUCTION_ID, STUDENT)).thenReturn(latest);
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID), any(Collection.class)))
                .thenReturn(Optional.empty());
        when(policy.admit(any(), any(), any(), any(), any())).thenReturn(new AuctionBidAdmission(true));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(bids.saveAndFlush(any())).thenAnswer(invocation -> {
            AuctionBidEntity saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 12L);
            return saved;
        });
        executeCallback();
    }

    private void prepareImprovement(AuctionBidEntity existing) {
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(existing));
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID), any(Collection.class)))
                .thenReturn(Optional.of(new BigDecimal("110.00")));
        executeCallback();
    }

    @Test
    void sameKeyAndNormalizedBodyReplaysOriginalAttemptWithoutAnotherWrite() {
        AuctionBidAttemptEntity existing = attempt("f".repeat(64), KEY);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.of(existing));
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));

        var response = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        assertThat(response.attemptId()).isEqualTo(41L);
        assertThat(response.createdAt()).isEqualTo(NOW.minusMinutes(1));
        verify(attempts, never()).saveAndFlush(any());
    }

    @Test
    void sameKeyWithOtherBodyReturnsSharedIdempotencyConflict() {
        AuctionBidAttemptEntity existing = attempt("other".repeat(12) + "xxxx", KEY);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.of(existing));
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }

    @Test
    void newKeyWhilePendingReturnsCodedConflict() {
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        AuctionBidAttemptEntity pending = attempt("f".repeat(64), "older-key");
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.of(pending));
        executeCallback();

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);
    }

    @Test
    void concurrentSameKeyAndBodyReplaysWinningAttemptAfterSaveViolation() {
        AuctionBidAttemptEntity winner = attempt("f".repeat(64), KEY);
        AtomicBoolean saveAttempted = prepareConcurrentSaveViolation();
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenAnswer(invocation -> saveAttempted.get() ? Optional.of(winner) : Optional.empty());

        var response = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));

        assertThat(response.attemptId()).isEqualTo(41L);
        assertThat(response.createdAt()).isEqualTo(NOW.minusMinutes(1));
    }

    @Test
    void concurrentDifferentKeyReturnsAttemptInProgressAfterSaveViolation() {
        AuctionBidAttemptEntity winner = attempt("f".repeat(64), "winning-key");
        AtomicBoolean saveAttempted = prepareConcurrentSaveViolation();
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenAnswer(invocation -> saveAttempted.get() ? Optional.of(winner) : Optional.empty());

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);
    }

    @Test
    void concurrentSameKeyAndOtherBodyReturnsIdempotencyConflictAfterSaveViolation() {
        AuctionBidAttemptEntity winner = attempt("other".repeat(12) + "xxxx", KEY);
        AtomicBoolean saveAttempted = prepareConcurrentSaveViolation();
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenAnswer(invocation -> saveAttempted.get() ? Optional.of(winner) : Optional.empty());

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }

    @Test
    void firstResponseAndReplayKeepSealedPhaseAndCreatedAtAtFinalPhaseBoundary() {
        assertFirstResponseMatchesReplay(Instant.parse("2026-10-21T12:00:00Z"), true);
    }

    @Test
    void firstResponseAndReplayKeepSealedPhaseAndCreatedAtOneMicrosecondBeforeFinalPhase() {
        assertFirstResponseMatchesReplay(Instant.parse("2026-10-21T11:59:59.999999Z"), false);
    }

    @Test
    void excludedStudentIsRejectedBeforeAdmissionOrPersistence() {
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(org.mockito.Mockito.mock(
                        ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity.class)));
        executeCallback();

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidStudentExcludedException.class);
        verify(policy, never()).admit(any(), any(), any(), any(), any());
    }

    private AtomicBoolean prepareConcurrentSaveViolation() {
        AtomicBoolean saveAttempted = new AtomicBoolean();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.empty());
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID), any(Collection.class)))
                .thenReturn(Optional.empty());
        when(policy.admit(any(), any(), any(), any(), any()))
                .thenReturn(new AuctionBidAdmission(false));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> {
            saveAttempted.set(true);
            throw new DataIntegrityViolationException("concurrent winner");
        });
        executeCallback();
        return saveAttempted;
    }

    private void assertFirstResponseMatchesReplay(Instant instant, boolean expectedSealedPhase) {
        Clock fixedClock = Clock.fixed(instant, ZoneOffset.UTC);
        service = new AuctionBidServiceImpl(auctions, bids, attempts, exclusions, validation, fingerprints,
                policy, transactions, bankHoldClient, new AuctionHoldTtlPolicy(Duration.ofHours(24), Duration.ofDays(16)), fixedClock,
                withdrawalService);
        auction.setEndsAt(NOW.plusMinutes(5));
        LocalDateTime expectedCreatedAt = LocalDateTime.ofInstant(instant, ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MICROS);
        AtomicReference<AuctionBidAttemptEntity> winner = new AtomicReference<>();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG_A, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty(), Optional.empty())
                .thenAnswer(invocation -> Optional.of(winner.get()));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.empty());
        when(bids.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(eq(ORG_A), eq(AUCTION_ID), any(Collection.class)))
                .thenReturn(Optional.empty());
        when(policy.admit(any(), any(), any(), any(), any()))
                .thenReturn(new AuctionBidAdmission(expectedSealedPhase));
        when(attempts.saveAndFlush(any())).thenAnswer(invocation -> {
            AuctionBidAttemptEntity saved = invocation.getArgument(0);
            winner.set(saved);
            return saved;
        });
        AuctionBidEntity persistedBid = Mockito.mock(AuctionBidEntity.class);
        when(persistedBid.getId()).thenReturn(7L);
        when(bids.saveAndFlush(any())).thenReturn(persistedBid);
        executeCallback();
        Duration untilEndPlusMargin = Duration.between(expectedCreatedAt, NOW.plusMinutes(5)).plusHours(24);
        long expectedTtl = untilEndPlusMargin.getSeconds() + (untilEndPlusMargin.getNano() > 0 ? 1 : 0);
        assertThat(expectedTtl).isPositive();

        var first = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY));
        var replay = service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.0", KEY));

        assertThat(first.sealedPhase()).isEqualTo(expectedSealedPhase);
        assertThat(replay.sealedPhase()).isEqualTo(first.sealedPhase());
        assertThat(first.createdAt()).isEqualTo(expectedCreatedAt);
        assertThat(replay.createdAt()).isEqualTo(first.createdAt());
        assertThat(winner.get().getCreatedAt()).isEqualTo(expectedCreatedAt);
        verify(bankHoldClient, times(1)).requestHold(
                eq(new SagaRouting(OutboxEventEntity.AGGREGATE_AUCTION_BID, 7L, STUDENT,
                        STUDENT + ":" + COURSE, ORG_A)),
                eq(new BankHoldRequestDto(AUCTION_ID.toString(), STUDENT, COURSE,
                        "AUCTION_BID", new BigDecimal("130.00"), expectedTtl)));
    }

    @SuppressWarnings("unchecked")
    private void executeCallback() {
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<Object>) invocation.getArgument(0)).doInTransaction(transactionStatus));
    }

    @Test
    void auctionOfAnotherOrganizationIsNotFoundAndNothingIsWritten() {
        UUID foreign = TestOrganizations.ORG_B;
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(foreign, AUCTION_ID, STUDENT, KEY))
                .thenReturn(Optional.empty());
        when(auctions.findByOrganizationIdAndIdAndCourseId(foreign, AUCTION_ID, COURSE)).thenReturn(Optional.empty());
        executeCallback();

        assertThatThrownBy(() -> service.register(foreign, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionNotFoundException.class);
        verify(attempts, never()).saveAndFlush(any());
        verify(exclusions, never()).findByOrganizationIdAndAuctionIdAndStudentId(any(), any(), any());
    }

    @Test
    void bidExceedingHoldMaxTtlIsRejectedWithInvalidTtlMessageWithoutRequestingHold() {
        prepareReEntry(Optional.empty());
        auction.setEndsAt(NOW.plusDays(20));

        assertThatThrownBy(() -> service.register(ORG_A, COURSE, AUCTION_ID, STUDENT, request("130.00", KEY)))
                .isInstanceOf(AuctionBidAdmissionException.class)
                .hasMessage(OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE);

        verify(bankHoldClient, never()).requestHold(any(), any());
        verify(bids, never()).saveAndFlush(any());
    }

    private static AuctionBidRequestDto request(String amount, String key) {
        return new AuctionBidRequestDto(new BigDecimal(amount), key);
    }

    private static AuctionBidAttemptEntity attempt(String fingerprint, String key) {
        AuctionBidAttemptEntity attempt = org.mockito.Mockito.mock(AuctionBidAttemptEntity.class);
        lenient().when(attempt.getId()).thenReturn(41L);
        lenient().when(attempt.getAuctionId()).thenReturn(AUCTION_ID);
        lenient().when(attempt.getStatus()).thenReturn(AuctionBidAttemptStatus.PENDING);
        lenient().when(attempt.getRequestedTotalAmount()).thenReturn(new BigDecimal("130.00"));
        lenient().when(attempt.getRequestFingerprint()).thenReturn(fingerprint);
        lenient().when(attempt.getIdempotencyKey()).thenReturn(key);
        lenient().when(attempt.getCreatedAt()).thenReturn(NOW.minusMinutes(1));
        return attempt;
    }
}