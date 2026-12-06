package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionBidStandings;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionBidsResourceSignal;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Tests the auction bid hold lifecycle handled by #8412. */
@DisplayName("Auction bid hold answers are applied")
@ExtendWith(MockitoExtension.class)
class AuctionBidHoldEventHandlerImplTest {

    private static final Long BID_ID = 7L;
    private static final UUID AUCTION_ID = UUID.fromString("28663552-88c7-4536-9bd4-a5d4a9aa6856");
    private static final String COURSE_ID = "course-1";
    private static final String STUDENT_ID = ar.edu.utn.frc.tup.p4.support.TestUsers.id("student-1");
    private static final String HOLD_ID = "hold-1";
    private static final String FINGERPRINT = "a".repeat(64);
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-10-21T12:00:00");

    @Mock
    private AuctionBidRepository bids;

    @Mock
    private AuctionBidAttemptRepository attempts;

    @Mock
    private AuctionBidRevisionRepository revisions;

    @Mock
    private AuctionRepository auctions;

    @Mock
    private TransactionTemplate transactions;

    @Mock
    private BankHoldClient holdClient;

    @Mock
    private AuctionNoticePublisher notices;

    @Mock
    private ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository settlementSteps;

    @Mock
    private ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher resourceChangedPublisher;

    private AuctionBidsResourceSignal bidsSignal;

    private AuctionBidHoldEventHandler handler;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    private final Logger logger = (Logger) LoggerFactory.getLogger(AuctionBidHoldEventHandlerImpl.class);
    private Level originalLevel;

    @BeforeEach
    void attach() {
        bidsSignal = org.mockito.Mockito.spy(new AuctionBidsResourceSignal(resourceChangedPublisher));
        handler = new AuctionBidHoldEventHandlerImpl(bids, attempts, revisions, auctions, transactions,
                Clock.fixed(Instant.parse("2026-10-21T12:00:00Z"), ZoneOffset.UTC), new AuctionBidStandings(bids), holdClient, notices,
                settlementSteps, bidsSignal);
        // The audited revision feeds the AUCTION_OUTBID dedupe key (Task-11471).
        org.mockito.Mockito.lenient().when(revisions.save(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        // Increase answers lock the auction first; open and unexpired unless a test says otherwise.
        org.mockito.Mockito.lenient().when(auctions.findByIdForUpdate(AUCTION_ID))
                .thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30))));
        originalLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(logs);
        logger.setLevel(originalLevel);
    }

    @Test
    void granted_shouldActivateBidConfirmAttemptAndWriteTheFirstRevision() {
        executeTransactionsInline();
        when(auctions.findByIdForUpdate(AUCTION_ID))
                .thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30))));
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        Instant expiresAt = Instant.parse("2026-11-20T11:00:00Z");
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, expiresAt));

        assertThat(bid.getHoldId()).isEqualTo(HOLD_ID);
        assertThat(bid.getHoldExpiresAt()).isEqualTo(LocalDateTime.of(2026, 11, 20, 11, 0));
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.CONFIRMED);
        assertThat(attempt.getBidId()).isEqualTo(BID_ID);
        AuctionBidRevisionEntity revision = capturedRevision();
        assertThat(revision.getBidId()).isEqualTo(BID_ID);
        assertThat(revision.getAuctionId()).isEqualTo(AUCTION_ID);
        assertThat(revision.getOriginatingAttemptId()).isEqualTo(41L);
        assertThat(revision.getRevisionSequence()).isEqualTo(1L);
        assertThat(revision.getConfirmedTotalAmount()).isEqualByComparingTo("110.00");
        assertThat(revision.getConfirmedAt()).isEqualTo(NOW);
        verify(bidsSignal).changed(bid);
    }

    @Test
    void grantedWithoutPendingAttempt_shouldNotWriteAnotherRevision() {
        executeTransactionsInline();
        when(auctions.findByIdForUpdate(AUCTION_ID))
                .thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30))));
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.HOLD_REQUESTED, null);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.empty());

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, Instant.EPOCH));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verify(revisions, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "OPEN")
    void lateGrant_shouldRejectPendingAttemptWithoutActivatingBid(AuctionStatus status) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        AuctionEntity auction = auction(AuctionMode.VISIBLE, NOW.plusMinutes(30));
        auction.setStatus(status);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findByIdForUpdate(AUCTION_ID)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, Instant.EPOCH));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(bid.getHoldId()).isEqualTo(HOLD_ID);
        verifyNoInteractions(revisions);
        BankHoldReleaseReason reason = status == AuctionStatus.CANCELLED
                ? BankHoldReleaseReason.AUCTION_CANCELLED : BankHoldReleaseReason.AUCTION_LOST;
        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, Instant.EPOCH));
        verify(holdClient, times(1)).releaseHold(
                SagaRouting.auctionBid(BID_ID, STUDENT_ID, COURSE_ID, ORG_A),
                new BankHoldReleaseRequestDto(null, HOLD_ID, reason));
        handler.applyHoldReleased(BID_ID, HOLD_ID);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
    }

    @Test
    void grantAfterManualClose_shouldReturnHoldEvenThoughTheScheduledEndIsAhead() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        AuctionEntity auction = auction(AuctionMode.VISIBLE, NOW.plusMinutes(30));
        auction.closeEarlyForWinnerEvaluation(NOW.minusMinutes(1));
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findByIdForUpdate(AUCTION_ID)).thenReturn(Optional.of(auction));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, Instant.EPOCH));

        assertThat(auction.getEndsAt()).isEqualTo(NOW.plusMinutes(30));
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        verify(holdClient).releaseHold(SagaRouting.auctionBid(BID_ID, STUDENT_ID, COURSE_ID, ORG_A),
                new BankHoldReleaseRequestDto(null, HOLD_ID, BankHoldReleaseReason.AUCTION_LOST));
        verifyNoInteractions(revisions);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0})
    void grantAtOrAfterDeadline_shouldReturnHoldEvenBeforeClosureSweep(long offsetSeconds) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findByIdForUpdate(AUCTION_ID))
                .thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusSeconds(offsetSeconds))));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", HOLD_ID, Instant.EPOCH));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        verify(holdClient).releaseHold(SagaRouting.auctionBid(BID_ID, STUDENT_ID, COURSE_ID, ORG_A),
                new BankHoldReleaseRequestDto(null, HOLD_ID, BankHoldReleaseReason.AUCTION_LOST));
        verifyNoInteractions(revisions);
    }

    @Test
    void rejected_shouldRejectBidAndPendingAttempt() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.HOLD_REQUESTED, null);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "no coins"));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.REJECTED);
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(attempt.getBidId()).isNull();
        verify(revisions, never()).save(any());
        verify(bidsSignal, never()).changed(any());
    }

    @Test
    void holdResult_shouldIgnoreBidOutsideHoldRequested() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        handler.applyHoldResult(BID_ID,
                new BankHoldResultDto.Granted("corr-2", "replacement-hold", Instant.EPOCH));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(bid.getHoldId()).isEqualTo(HOLD_ID);
        assertThat(bid.getHoldExpiresAt()).isNull();
        verifyNoInteractions(attempts);
        assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("bidId=7", "status=ACTIVE");
        });
    }

    @Test
    void holdResult_shouldIgnoreAndLogMissingBid() {
        executeTransactionsInline();
        when(bids.findById(BID_ID)).thenReturn(Optional.empty());

        handler.applyHoldResult(BID_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "no coins"));

        verifyNoInteractions(attempts);
        assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("bidId=7 not found");
        });
    }

    @Test
    void increaseIncreased_shouldApplyTheTotalConfirmTheAttemptAndAppendARevision() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(bid.getAmount()).isEqualByComparingTo("130.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.CONFIRMED);
        assertThat(attempt.getBidId()).isEqualTo(BID_ID);
        AuctionBidRevisionEntity revision = capturedRevision();
        assertThat(revision.getRevisionSequence()).isEqualTo(1L);
        assertThat(revision.getConfirmedTotalAmount()).isEqualByComparingTo("130.00");
        assertThat(revision.getOriginatingAttemptId()).isEqualTo(41L);
        assertThat(revision.getConfirmedAt()).isEqualTo(NOW);
        verify(bidsSignal).changed(bid);
    }

    @Test
    void secondIncrease_shouldAppendTheNextRevisionSequence() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity first = pendingAttempt(41L);
        AuctionBidAttemptEntity second = pendingAttempt(42L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING))
                .thenReturn(Optional.of(first), Optional.of(second));
        when(revisions.countByOrganizationIdAndBidId(ORG_A, BID_ID)).thenReturn(0L, 1L);

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));
        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("150.00")));

        assertThat(bid.getAmount()).isEqualByComparingTo("150.00");
        assertThat(second.getStatus()).isEqualTo(AuctionBidAttemptStatus.CONFIRMED);
        ArgumentCaptor<AuctionBidRevisionEntity> captor = ArgumentCaptor.forClass(AuctionBidRevisionEntity.class);
        verify(revisions, times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(AuctionBidRevisionEntity::getRevisionSequence, AuctionBidRevisionEntity::getConfirmedTotalAmount)
                .containsExactly(
                        tuple(1L, new BigDecimal("130.00")),
                        tuple(2L, new BigDecimal("150.00")));
    }

    @Test
    void increaseRejected_shouldRejectTheAttemptAndKeepTheConfirmedTotal() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_FUNDS", "no coins"));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(attempt.getBidId()).isNull();
        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verify(revisions, never()).save(any());
        verify(bidsSignal, never()).changed(any());
    }

    @Test
    void increaseOfAnotherHold_shouldChangeNothing() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased("another-hold", new BigDecimal("130.00")));

        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        verify(revisions, never()).save(any());
    }

    @Test
    void increaseAfterRelease_shouldRejectTheAttemptAndKeepTheAmount() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.RELEASED, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(revisions, never()).save(any());
    }

    @Test
    void increaseBeforeTheClose_shouldStillBeApplied() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(bid.getAmount()).isEqualByComparingTo("130.00");
        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.CONFIRMED);
        assertThat(logs.list).noneMatch(event -> event.getFormattedMessage().contains("late_increase"));
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "OPEN")
    void increaseAfterTheClose_shouldRejectTheAttemptAndLeaveTheStandingsUntouched(AuctionStatus status) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        AuctionEntity closed = auction(AuctionMode.VISIBLE, NOW.plusMinutes(30));
        closed.setStatus(status);
        when(auctions.findByIdForUpdate(AUCTION_ID)).thenReturn(Optional.of(closed));
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verifyNoInteractions(revisions, notices, holdClient);
        assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).contains("settlement.bid.late_increase",
                    "bidId=7", "auctionStatus=" + status, "accountingTotal=130.00", "confirmedTotal=110.00");
        });
    }

    @Test
    void increaseAfterTheScheduledEnd_shouldRejectTheAttemptEvenIfTheSweepHasNotRunYet() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(auctions.findByIdForUpdate(AUCTION_ID))
                .thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.minusSeconds(1))));
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        verify(revisions, never()).save(any());
    }

    @Test
    void increaseAfterWithdrawal_shouldRejectTheAttemptAndKeepTheBidWithdrawn() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.WITHDRAWN, HOLD_ID);
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(attempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        verify(revisions, never()).save(any());
    }

    @Test
    void holdResult_shouldNeverReactivateAWithdrawnBid() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.WITHDRAWN, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        handler.applyHoldResult(BID_ID,
                new BankHoldResultDto.Granted("corr-2", "replacement-hold", Instant.EPOCH));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        assertThat(bid.getHoldId()).isEqualTo(HOLD_ID);
        verifyNoInteractions(attempts);
    }

    @Test
    void increaseWithoutPendingAttempt_shouldChangeNothing() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.empty());

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(bid.getAmount()).isEqualByComparingTo("110.00");
        verify(revisions, never()).save(any());
    }

    @Test
    void increaseAboveTheOtherBid_shouldOutbidItAndKeepItselfActive() {
        executeTransactionsInline();
        AuctionBidEntity improved = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidEntity behind = bid(8L, "120.00", AuctionBidStatus.ACTIVE, "hold-2");
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(improved));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30))));
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(eq(ORG_A), eq(AUCTION_ID), any()))
                .thenReturn(List.of(improved, behind));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(behind.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
        verify(bidsSignal).changed(improved);
        verifyNoMoreInteractions(bidsSignal);
    }

    @Test
    void increaseBelowTheBestBid_shouldOutbidItselfAndKeepTheBestActive() {
        executeTransactionsInline();
        AuctionBidEntity improved = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidEntity ahead = bid(9L, "200.00", AuctionBidStatus.ACTIVE, "hold-3");
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(improved));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30))));
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(eq(ORG_A), eq(AUCTION_ID), any()))
                .thenReturn(List.of(improved, ahead));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
        assertThat(ahead.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
    }

    @Test
    void increaseInBlindMode_shouldNeverRevealComparisons() {
        executeTransactionsInline();
        AuctionBidEntity improved = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidEntity behind = bid(8L, "120.00", AuctionBidStatus.ACTIVE, "hold-2");
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(improved));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction(AuctionMode.BLIND, NOW.plusMinutes(30))));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(behind.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verify(bids, never()).findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(eq(ORG_A), any(), any());
    }

    @Test
    void increaseInSealedFinalPhaseAndAfterTheEnd_shouldNeverRevealComparisons() {
        executeTransactionsInline();
        AuctionBidEntity improved = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidEntity behind = bid(8L, "120.00", AuctionBidStatus.ACTIVE, "hold-2");
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(improved));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW.plusMinutes(2))));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(behind.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verify(bids, never()).findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(eq(ORG_A), any(), any());
    }

    @Test
    void increaseAfterEndsAtWithoutFinalPhase_shouldNeverRevealComparisons() {
        executeTransactionsInline();
        AuctionBidEntity improved = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        AuctionBidEntity behind = bid(8L, "120.00", AuctionBidStatus.ACTIVE, "hold-2");
        AuctionBidAttemptEntity attempt = pendingAttempt(41L);
        AuctionEntity ended = auction(AuctionMode.VISIBLE, NOW.minusMinutes(1));
        ended.setFinalPhaseMinutes(null);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(improved));
        when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(attempt));
        when(auctions.findByOrganizationIdAndId(ORG_A, AUCTION_ID)).thenReturn(Optional.of(ended));

        handler.applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("130.00")));

        assertThat(improved.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(behind.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        verify(bids, never()).findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(eq(ORG_A), any(), any());
    }

    @ParameterizedTest(name = "{0} transitions {1} to RELEASED")
    @MethodSource("allowedHoldEndCases")
    void holdEnd_shouldReleaseAllowedStatusWithMatchingHoldId(String outcome, AuctionBidStatus initialStatus) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", initialStatus, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        applyHoldEnd(outcome, HOLD_ID);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(bidsSignal, never()).changed(any());
    }

    @ParameterizedTest(name = "{0} preserves disallowed status {1}")
    @MethodSource("disallowedHoldEndCases")
    void holdEnd_shouldPreserveDisallowedStatus(String outcome, AuctionBidStatus initialStatus) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", initialStatus, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        applyHoldEnd(outcome, HOLD_ID);

        assertThat(bid.getStatus()).isEqualTo(initialStatus);
        verify(bidsSignal, never()).changed(any());
    }

    @ParameterizedTest(name = "{0} ignores a mismatched hold id")
    @ValueSource(strings = {"released", "expired"})
    void holdEnd_shouldIgnoreMismatchedHoldId(String outcome) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        applyHoldEnd(outcome, "another-hold");

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("mismatched holdId", "bidId=7", "another-hold");
        });
    }

    @Test
    void confirmResult_shouldRemainInformational() {
        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Confirmed(BigDecimal.TEN));

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("confirmation received", "bidId=7")
                    .doesNotContain("10", "debitedAmount", "result=");
        });
    }

    // ---- DEC-048 (losing_bids_pay): the confirm of a losing bid's charge ----

    private void chargeOf(AuctionBidEntity bid, boolean confirmed) {
        ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity charge =
                ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity.pending(ORG_A, AUCTION_ID,
                        ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE, bid.getId(),
                        HOLD_ID, NOW);
        charge.recordAttempt(UUID.randomUUID(), NOW.plusMinutes(5), NOW);
        if (confirmed) {
            charge.markConfirmed(UUID.randomUUID(), NOW);
        } else {
            charge.markFailed("HOLD_EXPIRED", UUID.randomUUID(), null, NOW);
        }
        when(settlementSteps.findByOrganizationIdAndStepTypeAndBidId(ORG_A,
                ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE, bid.getId()))
                .thenReturn(Optional.of(charge));
    }

    @ParameterizedTest(name = "a confirmed charge moves {0} to CHARGED")
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID"})
    @DisplayName("confirmResult: a losing bid whose charge was confirmed is CHARGED")
    void confirmResult_shouldChargeTheLosingBid_whenItsChargeIsConfirmed(AuctionBidStatus initialStatus) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "40.00", initialStatus, HOLD_ID);
        when(bids.findByOrganizationIdAndId(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        chargeOf(bid, true);

        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Confirmed(new BigDecimal("40.00")));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.CHARGED);
        assertThat(bid.getStatus().isConfirmed()).isFalse();
        verify(bidsSignal, never()).changed(any());
    }

    @Test
    @DisplayName("confirmResult: the winner's confirm keeps it WINNING")
    void confirmResult_shouldKeepTheWinner() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50.00", AuctionBidStatus.WINNING, HOLD_ID);
        when(bids.findByOrganizationIdAndId(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        org.mockito.Mockito.lenient().when(settlementSteps.findByOrganizationIdAndStepTypeAndBidId(ORG_A,
                ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.LOSER_CHARGE, BID_ID))
                .thenReturn(Optional.empty());

        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Confirmed(new BigDecimal("50.00")));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.WINNING);
    }

    @Test
    @DisplayName("confirmResult: a confirm that did not confirm the charge leaves the bid as it is")
    void confirmResult_shouldNotCharge_whenTheChargeIsNotConfirmed() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "40.00", AuctionBidStatus.OUTBID, HOLD_ID);
        when(bids.findByOrganizationIdAndId(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        chargeOf(bid, false);

        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Confirmed(new BigDecimal("40.00")));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
    }

    @Test
    @DisplayName("confirmResult: a charge rejected because the hold expired releases the losing bid")
    void confirmResult_shouldReleaseTheLosingBid_whenItsChargeFailedOnAnExpiredHold() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "40.00", AuctionBidStatus.OUTBID, HOLD_ID);
        when(bids.findByOrganizationIdAndId(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        chargeOf(bid, false);

        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Failed("HOLD_EXPIRED", "gone"));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
    }

    @Test
    void increaseIncreased_forTheWithdrawnOldRow_shouldNotTouchThePendingAttemptOfTheReEntry() {
        assertLateIncreaseLeavesTheReEntryAlone(new BankHoldIncreaseResultDto.Increased(HOLD_ID,
                new BigDecimal("130.00")));
    }

    @Test
    void increaseRejected_forTheWithdrawnOldRow_shouldNotTouchThePendingAttemptOfTheReEntry() {
        assertLateIncreaseLeavesTheReEntryAlone(new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", null));
    }

    private void assertLateIncreaseLeavesTheReEntryAlone(BankHoldIncreaseResultDto lateAnswer) {
        executeTransactionsInline();
        AuctionBidEntity old = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        old.withdraw(NOW.minusMinutes(5));
        old.setStatus(AuctionBidStatus.RELEASED);
        AuctionBidAttemptEntity reEntryAttempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(old));
        org.mockito.Mockito.lenient().when(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(ORG_A,
                AUCTION_ID, STUDENT_ID, AuctionBidAttemptStatus.PENDING)).thenReturn(Optional.of(reEntryAttempt));

        handler.applyIncreaseResult(BID_ID, lateAnswer);

        assertThat(reEntryAttempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        assertThat(old.getAmount()).isEqualByComparingTo("110.00");
        assertThat(old.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(revisions, never()).save(any());
    }

    @Test
    void holdRejected_forTheReleasedOldRow_shouldNotRejectTheOldRowOrThePendingAttemptOfTheReEntry() {
        executeTransactionsInline();
        AuctionBidEntity old = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        old.withdraw(NOW.minusMinutes(5));
        old.setStatus(AuctionBidStatus.RELEASED);
        AuctionBidAttemptEntity reEntryAttempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(old));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "late"));

        assertThat(old.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(reEntryAttempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        verify(attempts, never()).findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(any(), any(), any(), any());
    }

    @Test
    void granted_forTheReleasedOldRow_shouldNotActivateItOrConfirmThePendingAttemptOfTheReEntry() {
        executeTransactionsInline();
        AuctionBidEntity old = bid(BID_ID, "110.00", AuctionBidStatus.ACTIVE, HOLD_ID);
        old.withdraw(NOW.minusMinutes(5));
        old.setStatus(AuctionBidStatus.RELEASED);
        AuctionBidAttemptEntity reEntryAttempt = pendingAttempt(41L);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(old));

        handler.applyHoldResult(BID_ID, new BankHoldResultDto.Granted("corr-1", "hold-late", Instant.EPOCH));

        assertThat(old.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(old.getHoldId()).isEqualTo(HOLD_ID);
        assertThat(reEntryAttempt.getStatus()).isEqualTo(AuctionBidAttemptStatus.PENDING);
        verify(revisions, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID"})
    void holdExpired_forTheReEntry_shouldReleaseItThroughTheExistingPath(AuctionBidStatus status) {
        executeTransactionsInline();
        AuctionBidEntity reEntry = bid(BID_ID, "130.00", status, "hold-2");
        when(bids.findById(BID_ID)).thenReturn(Optional.of(reEntry));

        handler.applyHoldExpired(BID_ID, "hold-2");

        assertThat(reEntry.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(reEntry.getHoldId()).isEqualTo("hold-2");
    }

    @Test
    @DisplayName("confirmResult: a charge rejected for another reason leaves the bid as it is")
    void confirmResult_shouldKeepTheLosingBid_whenItsChargeFailedForAnotherReason() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "40.00", AuctionBidStatus.OUTBID, HOLD_ID);
        when(bids.findByOrganizationIdAndId(ORG_A, BID_ID)).thenReturn(Optional.of(bid));
        chargeOf(bid, false);

        handler.applyConfirmResult(ORG_A, BID_ID, new BankHoldConfirmResultDto.Failed("INVALID_HOLD_STATE", null));

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
    }

    @Test
    @DisplayName("holdEnd: a CHARGED bid stays CHARGED")
    void holdEnd_shouldKeepACharge() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "40.00", AuctionBidStatus.CHARGED, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        handler.applyHoldExpired(BID_ID, HOLD_ID);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.CHARGED);
    }

    private AuctionBidRevisionEntity capturedRevision() {
        ArgumentCaptor<AuctionBidRevisionEntity> captor = ArgumentCaptor.forClass(AuctionBidRevisionEntity.class);
        verify(revisions).save(captor.capture());
        return captor.getValue();
    }

    private static Stream<Arguments> allowedHoldEndCases() {
        return holdEndCases(AuctionBidStatus.HOLD_REQUESTED, AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID,
                AuctionBidStatus.WITHDRAWN);
    }

    private static Stream<Arguments> disallowedHoldEndCases() {
        return holdEndCases(AuctionBidStatus.WINNING, AuctionBidStatus.RELEASED, AuctionBidStatus.REJECTED);
    }

    private static Stream<Arguments> holdEndCases(AuctionBidStatus... statuses) {
        return Stream.of("released", "expired")
                .flatMap(outcome -> Stream.of(statuses).map(status -> Arguments.of(outcome, status)));
    }

    private static AuctionBidAttemptEntity pendingAttempt(long attemptId) {
        AuctionBidAttemptEntity attempt = AuctionBidAttemptEntity.pending(ORG_A,
                AUCTION_ID, STUDENT_ID, BigDecimal.TEN, "idempotency-" + attemptId, FINGERPRINT);
        ReflectionTestUtils.setField(attempt, "id", attemptId);
        return attempt;
    }

    // ---- GitHub #357 / Task #14266: holds Accounting already released for a cancelled auction ----

    @ParameterizedTest(name = "{0} of a WINNING bid of a cancelled auction releases it")
    @ValueSource(strings = {"released", "expired"})
    void holdEnd_shouldReleaseTheWinningBid_whenTheAuctionIsCancelled(String outcome) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.WINNING, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(cancelledAuction()));

        applyHoldEnd(outcome, HOLD_ID);

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(bidsSignal).changed(bid);
    }

    @ParameterizedTest(name = "INVALID_HOLD_STATE for a {0} bid of a cancelled auction is applied as released")
    @EnumSource(value = AuctionBidStatus.class, names = {"ACTIVE", "OUTBID", "WINNING"})
    void releaseRejected_shouldRelease_whenAccountingAlreadyReleasedACancelledAuctionsHold(AuctionBidStatus status) {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", status, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(cancelledAuction()));

        assertThat(handler.applyReleaseRejected(BID_ID, HOLD_ID, "INVALID_HOLD_STATE")).isTrue();

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        verify(bidsSignal, times(status == AuctionBidStatus.WINNING ? 1 : 0)).changed(bid);
    }

    @Test
    void releaseRejected_shouldAcknowledge_whenTheBidIsAlreadyReleased() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.RELEASED, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(cancelledAuction()));

        assertThat(handler.applyReleaseRejected(BID_ID, HOLD_ID, "INVALID_HOLD_STATE")).isTrue();

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
    }

    @Test
    void releaseRejected_shouldNotApply_whenTheAuctionIsNotCancelled() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.OUTBID, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));
        when(auctions.findById(AUCTION_ID)).thenReturn(Optional.of(auction(AuctionMode.VISIBLE, NOW)));

        assertThat(handler.applyReleaseRejected(BID_ID, HOLD_ID, "INVALID_HOLD_STATE")).isFalse();

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
    }

    @Test
    void releaseRejected_shouldNotApply_whenTheHoldIsAnotherOne() {
        executeTransactionsInline();
        AuctionBidEntity bid = bid(BID_ID, "50", AuctionBidStatus.OUTBID, HOLD_ID);
        when(bids.findById(BID_ID)).thenReturn(Optional.of(bid));

        assertThat(handler.applyReleaseRejected(BID_ID, "another-hold", "INVALID_HOLD_STATE")).isFalse();

        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
    }

    @Test
    void releaseRejected_shouldNotApply_whenTheReasonIsAnotherOne() {
        assertThat(handler.applyReleaseRejected(BID_ID, HOLD_ID, "HOLD_NOT_FOUND")).isFalse();

        verifyNoInteractions(bids, transactions);
    }

    private static AuctionEntity cancelledAuction() {
        AuctionEntity auction = auction(AuctionMode.VISIBLE, NOW);
        auction.setStatus(AuctionStatus.CANCELLED);
        return auction;
    }

    private static AuctionEntity auction(AuctionMode mode, LocalDateTime endsAt) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        auction.setCourseId(COURSE_ID);
        auction.setMode(mode);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setEndsAt(endsAt);
        auction.setFinalPhaseMinutes(5);
        return auction;
    }

    private AuctionBidEntity bid(long id, String amount, AuctionBidStatus status, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction(AuctionMode.VISIBLE, NOW.plusMinutes(30)),
                STUDENT_ID, new BigDecimal(amount));
        ReflectionTestUtils.setField(bid, "id", id);
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bid;
    }

    private void applyHoldEnd(String outcome, String holdId) {
        if ("released".equals(outcome)) {
            handler.applyHoldReleased(BID_ID, holdId);
        } else {
            handler.applyHoldExpired(BID_ID, holdId);
        }
    }

    private void executeTransactionsInline() {
        doAnswer(invocation -> {
            ((Consumer<org.springframework.transaction.TransactionStatus>) invocation.getArgument(0)).accept(null);
            return null;
        }).when(transactions).executeWithoutResult(any());
    }
}
