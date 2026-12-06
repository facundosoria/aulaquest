package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAdmissionException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionBidAttemptInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Voluntary withdrawal of a confirmed auction bid (US-8395, Task-8413). */
@ExtendWith(MockitoExtension.class)
class AuctionBidWithdrawalServiceTest {

    private static final String COURSE = "course-1";
    private static final String STUDENT = "student-1";
    private static final String KEY = "bid-key-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-21T12:00:00");

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionBidAttemptRepository attempts;
    @Mock private AuctionBidExclusionRepository exclusions;
    @Mock private PurchaseValidationService validation;
    @Mock private BankHoldClient bankHoldClient;
    @Mock private TransactionTemplate transactions;
    @Mock private TransactionStatus transactionStatus;
    @Mock private AuctionBidsResourceSignal bidsSignal;

    private AuctionBidWithdrawalService service;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        service = new AuctionBidWithdrawalService(auctions, bids, attempts, exclusions, validation,
                bankHoldClient, transactions,
                Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC), bidsSignal);
        auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(COURSE);
        auction.setMode(AuctionMode.BLIND);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(NOW.minusMinutes(10));
        auction.setEndsAt(NOW.plusMinutes(30));
    }

    @SuppressWarnings("unchecked")
    private void executeCallback() {
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<Object>) invocation.getArgument(0)).doInTransaction(transactionStatus));
    }

    @Test
    void withdraw_shouldExcludeReleaseAndMoveTheConfirmedBidToWithdrawn() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(response.bidId()).isEqualTo(9L);
        assertThat(response.auctionId()).isEqualTo(AUCTION_ID);
        assertThat(response.status()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(response.amount()).isEqualByComparingTo("110.00");
        assertThat(response.refundPending()).isTrue();
        assertThat(response.withdrawnAt()).isEqualTo(NOW);

        ArgumentCaptor<AuctionBidExclusionEntity> exclusion =
                ArgumentCaptor.forClass(AuctionBidExclusionEntity.class);
        verify(exclusions).saveAndFlush(exclusion.capture());
        assertThat(exclusion.getValue().getAuctionId()).isEqualTo(AUCTION_ID);
        assertThat(exclusion.getValue().getStudentId()).isEqualTo(STUDENT);
        assertThat(exclusion.getValue().getReason()).isEqualTo(AuctionBidExclusionReason.WITHDRAWN);
        assertThat(exclusion.getValue().getExcludedAt()).isEqualTo(NOW);

        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldReleaseRequestDto> release =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(routing.capture(), release.capture());
        assertThat(routing.getValue()).isEqualTo(SagaRouting.auctionBid(9L, STUDENT, COURSE, ORG_A));
        assertThat(release.getValue().holdId()).isEqualTo("hold-1");
        assertThat(release.getValue().releaseReason()).isEqualTo(BankHoldReleaseReason.AUCTION_BID_WITHDRAWN);
        verify(bankHoldClient, never()).requestHold(any(), any());
        verify(bankHoldClient, never()).increaseHold(any(), any());
        verify(attempts, never()).saveAndFlush(any());
        InOrder signalled = inOrder(bids, bidsSignal);
        signalled.verify(bids).saveAndFlush(bid);
        signalled.verify(bidsSignal).changed(bid);
        verifyNoMoreInteractions(bidsSignal);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void withdraw_shouldExcludeTheStudentOnlyWhenTheAuctionDoesNotAllowARebid(boolean allowRebid) {
        auction = openBlindAuction();
        auction.setAllowRebidAfterWithdrawal(allowRebid);
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        lenient().when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.empty());

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.status()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(response.refundPending()).isTrue();
        assertThat(bid.getWithdrawnAt()).isEqualTo(NOW);
        verify(bankHoldClient).releaseHold(any(), any());
        if (allowRebid) {
            verify(exclusions, never()).saveAndFlush(any());
            verify(exclusions, never()).findByOrganizationIdAndAuctionIdAndStudentId(any(), any(), any());
        } else {
            verify(exclusions).saveAndFlush(any(AuctionBidExclusionEntity.class));
        }
    }

    @Test
    void withdraw_shouldWithdrawTheLiveReEntry_andReleaseItsOwnHold() {
        auction = openBlindAuction();
        auction.setAllowRebidAfterWithdrawal(true);
        AuctionBidEntity reEntry = AuctionBidEntity.reenter(auction, STUDENT, new BigDecimal("140.00"));
        ReflectionTestUtils.setField(reEntry, "id", 12L);
        reEntry.setStatus(AuctionBidStatus.ACTIVE);
        reEntry.setHoldId("hold-2");
        stubWithdrawalLookup(reEntry);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.bidId()).isEqualTo(12L);
        assertThat(response.amount()).isEqualByComparingTo("140.00");
        assertThat(reEntry.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldReleaseRequestDto> release = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(routing.capture(), release.capture());
        assertThat(routing.getValue()).isEqualTo(SagaRouting.auctionBid(12L, STUDENT, COURSE, ORG_A));
        assertThat(release.getValue().holdId()).isEqualTo("hold-2");
    }

    @Test
    void withdraw_shouldReplayTheLatestWithdrawnRow_whenThereIsNoLiveRow() {
        auction = openBlindAuction();
        auction.setAllowRebidAfterWithdrawal(true);
        auction.setEndsAt(NOW.minusMinutes(5));
        AuctionBidEntity latest = AuctionBidEntity.reenter(auction, STUDENT, new BigDecimal("140.00"));
        ReflectionTestUtils.setField(latest, "id", 12L);
        latest.setStatus(AuctionBidStatus.ACTIVE);
        latest.withdraw(NOW.minusMinutes(2));
        stubWithdrawalLookup(latest);

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.bidId()).isEqualTo(12L);
        assertThat(response.status()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(response.refundPending()).isTrue();
        assertThat(response.withdrawnAt()).isEqualTo(NOW.minusMinutes(2));
        verify(exclusions, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(bids, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "REJECTED"})
    void withdraw_shouldRejectALiveReEntryThatIsNotConfirmedYet(AuctionBidStatus status) {
        auction = openBlindAuction();
        auction.setAllowRebidAfterWithdrawal(true);
        AuctionBidEntity reEntry = AuctionBidEntity.reenter(auction, STUDENT, new BigDecimal("140.00"));
        reEntry.setStatus(status);
        stubWithdrawalLookup(reEntry);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_NOT_WITHDRAWABLE);

        assertThat(reEntry.getStatus()).isEqualTo(status);
        assertNothingWasWritten();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID"})
    void withdraw_shouldReleaseAnOutbidBidToo(AuctionBidStatus status) {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(status);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        verify(bankHoldClient).releaseHold(any(), any());
    }

    @Test
    void withdraw_shouldRejectAVisibleAuction_withItsOwnModeCode() {
        auction = openVisibleAuction();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        executeCallback();

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_MODE_NOT_ALLOWED);

        verify(auctions, never()).findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE);
        verify(bids, never()).findLiveBidForUpdate(any(), any(), any());
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldRejectALosingBidsPayAuction_withoutLockingOrWriting() {
        auction = openBlindAuction();
        auction.setLosingBidsPay(true);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        executeCallback();

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY);

        verify(auctions, never()).findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE);
        verify(bids, never()).findLiveBidForUpdate(any(), any(), any());
        assertNothingWasWritten();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "CANCELLED", "EVALUATING_WINNER", "CLOSED"})
    void withdraw_shouldRejectAnAuctionThatIsNotOpen(AuctionStatus status) {
        auction = openBlindAuction();
        auction.setStatus(status);
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_CLOSED);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldRejectAnAuctionAtTheEndsAtBoundary() {
        auction = openBlindAuction();
        auction.setEndsAt(NOW);
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_CLOSED);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldRejectAnExpiredAuction() {
        auction = openBlindAuction();
        auction.setEndsAt(NOW.minusSeconds(1));
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.OUTBID);
        stubWithdrawalLookup(bid);

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_CLOSED);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldRejectAnAuctionThatHasNotStarted() {
        auction = openBlindAuction();
        auction.setStartsAt(NOW.plusMinutes(5));
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_WITHDRAWAL_CLOSED);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertNothingWasWritten();
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"HOLD_REQUESTED", "WINNING", "RELEASED", "REJECTED"})
    void withdraw_shouldRejectABidThatIsNotWithdrawable(AuctionBidStatus status) {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(status);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_NOT_WITHDRAWABLE);

        assertThat(bid.getStatus()).isEqualTo(status);
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldRejectAStudentWithoutABid() {
        auction = openBlindAuction();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());
        executeCallback();

        assertWithdrawalRejected(MarketErrorCode.MARKET_AUCTION_BID_NOT_WITHDRAWABLE);

        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldBlockWhileAnAttemptIsPending() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        AuctionBidAttemptEntity pending = AuctionBidAttemptEntity.pending(ORG_A, AUCTION_ID, STUDENT,
                new BigDecimal("110.00"), KEY, "f".repeat(64));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOf(AuctionBidAttemptInProgressException.class);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertNothingWasWritten();
    }

    @Test
    void withdraw_shouldReplayAnAlreadyWithdrawnBidWithoutAnotherEffect() {
        auction = openBlindAuction();
        auction.setEndsAt(NOW.minusMinutes(5));
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        bid.withdraw(NOW.minusMinutes(1));
        stubWithdrawalLookup(bid);

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.status()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(response.bidId()).isEqualTo(9L);
        assertThat(response.withdrawnAt()).as("the persisted instant, not the current one")
                .isEqualTo(NOW.minusMinutes(1));
        verify(exclusions, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(attempts, never()).saveAndFlush(any());
        verifyNoInteractions(bidsSignal);
    }

    @Test
    void withdraw_shouldReplay_whenTheRefundAlreadySettled() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        bid.withdraw(NOW.minusMinutes(3));
        bid.setStatus(AuctionBidStatus.RELEASED);
        stubWithdrawalLookup(bid);

        AuctionBidWithdrawalResponseDto response = service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(response.status()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(response.refundPending()).isFalse();
        assertThat(response.withdrawnAt()).isEqualTo(NOW.minusMinutes(3));
        verify(exclusions, never()).findByOrganizationIdAndAuctionIdAndStudentId(any(), any(), any());
        verify(exclusions, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verifyNoInteractions(bidsSignal);
    }

    @Test
    void withdraw_shouldLockTheAuctionBeforeTheBid() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        InOrder inOrder = inOrder(auctions, bids);
        inOrder.verify(auctions).findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE);
        inOrder.verify(bids).findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT);
    }

    @Test
    void withdraw_shouldReadTheWindowOnlyAfterTakingBothLocks() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        Clock mockClock = mock(Clock.class);
        when(mockClock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(mockClock.getZone()).thenReturn(ZoneOffset.UTC);
        service = new AuctionBidWithdrawalService(auctions, bids, attempts, exclusions, validation,
                bankHoldClient, transactions, mockClock, bidsSignal);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        InOrder inOrder = inOrder(auctions, bids, mockClock);
        inOrder.verify(auctions).findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE);
        inOrder.verify(bids).findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT);
        inOrder.verify(mockClock).instant();
    }

    @Test
    void withdraw_shouldNotWriteASecondExclusionForAnAlreadyExcludedStudent() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(Optional.of(AuctionBidExclusionEntity.exclude(ORG_A, AUCTION_ID, STUDENT,
                        AuctionBidExclusionReason.UNENROLLED, NOW.minusDays(1))));

        service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(bid.getWithdrawnAt()).as("the replay marker survives the pre-existing exclusion")
                .isEqualTo(NOW);
        verify(exclusions, never()).saveAndFlush(any());
        verify(bankHoldClient).releaseHold(any(), any());
    }

    @Test
    void withdraw_shouldNormalizeTheStudentIdBeforeLookingTheBidUp() {
        auction = openBlindAuction();
        AuctionBidEntity bid = confirmedBid(AuctionBidStatus.ACTIVE);
        stubWithdrawalLookup(bid);
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A, AUCTION_ID, STUDENT, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.empty());
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.empty());

        service.withdraw(ORG_A, COURSE, AUCTION_ID, "  " + STUDENT + "  ");

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        verify(validation).validateStudentCanPurchase(COURSE, STUDENT);
    }

    private void assertWithdrawalRejected(MarketErrorCode code) {
        assertThatThrownBy(() -> service.withdraw(ORG_A, COURSE, AUCTION_ID, STUDENT))
                .isInstanceOfSatisfying(AuctionBidAdmissionException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(code);
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
    }

    private void assertNothingWasWritten() {
        verify(exclusions, never()).saveAndFlush(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(bids, never()).saveAndFlush(any());
        verifyNoInteractions(bidsSignal);
    }

    /**
     * Stubs what the real queries return for the bid: the live lookup answers only a bid that was not
     * withdrawn, and the latest lookup always answers it (the replay path).
     */
    private void stubWithdrawalLookup(AuctionBidEntity bid) {
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, AUCTION_ID, COURSE)).thenReturn(Optional.of(auction));
        when(bids.findLiveBidForUpdate(ORG_A, AUCTION_ID, STUDENT))
                .thenReturn(bid.getWithdrawnAt() == null ? Optional.of(bid) : Optional.empty());
        lenient().when(bids.findLatestBid(ORG_A, AUCTION_ID, STUDENT)).thenReturn(Optional.of(bid));
        executeCallback();
    }

    private AuctionEntity openBlindAuction() {
        AuctionEntity blind = new AuctionEntity();
        ReflectionTestUtils.setField(blind, "id", AUCTION_ID);
        blind.setOrganizationId(ORG_A);
        blind.setCourseId(COURSE);
        blind.setMode(AuctionMode.BLIND);
        blind.setStatus(AuctionStatus.OPEN);
        blind.setStartsAt(NOW.minusMinutes(10));
        blind.setEndsAt(NOW.plusMinutes(30));
        return blind;
    }

    private AuctionEntity openVisibleAuction() {
        AuctionEntity visible = openBlindAuction();
        visible.setMode(AuctionMode.VISIBLE);
        visible.setFinalPhaseMinutes(5);
        visible.setEndsAt(NOW.plusMinutes(2));
        return visible;
    }

    private AuctionBidEntity confirmedBid(AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, STUDENT, new BigDecimal("110.00"));
        ReflectionTestUtils.setField(bid, "id", 9L);
        bid.setStatus(status);
        bid.setHoldId("hold-1");
        return bid;
    }
}
