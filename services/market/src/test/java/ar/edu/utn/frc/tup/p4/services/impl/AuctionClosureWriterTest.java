package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionClosePendingBidsException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionVersionConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage of the closing transaction of one auction (Task-8417): the
 * outcome depends only on confirmed bids, and an auction that is no longer
 * the expired open one the sweep read is left untouched.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Closing of one expired auction (Task-8417)")
class AuctionClosureWriterTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);

    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionBidAttemptRepository attempts;
    @Mock private AuctionNoticePublisher notices;

    private AuctionClosureWriter writer;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-25T09:07:00Z"), ZoneOffset.UTC);
        writer = new AuctionClosureWriter(auctions, bids, attempts, clock, notices);
    }

    @Test
    void close_should_markDeserted_and_recordTheMoment_when_noBidIsConfirmed() {
        AuctionEntity auction = open(NOW.minusSeconds(30), 2L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));
        when(bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())).thenReturn(false);

        AuctionClosureWriter.Closure closure = writer.close(auction.getId(), 2L);

        assertThat(closure.outcome()).isEqualTo(AuctionClosureWriter.Outcome.DESERTED);
        assertThat(closure.lag()).isEqualTo(Duration.ofSeconds(30));
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        verify(notices).closed(auction);
        assertThat(auction.getClosedAt()).isEqualTo(NOW);
        verify(auctions).saveAndFlush(auction);
    }

    @Test
    void close_should_moveToWinnerEvaluation_when_aBidIsConfirmed() {
        AuctionEntity auction = open(NOW, 0L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));
        when(bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())).thenReturn(true);

        AuctionClosureWriter.Closure closure = writer.close(auction.getId(), 0L);

        assertThat(closure.outcome()).isEqualTo(AuctionClosureWriter.Outcome.EVALUATING_WINNER);
        assertThat(closure.lag()).isZero();
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        verifyNoInteractions(notices);
        assertThat(auction.getClosedAt()).isEqualTo(NOW);
        verify(auctions).saveAndFlush(auction);
    }

    @Test
    void close_shouldReadTheConfirmedBidsOnlyUnderTheAuctionLock() {
        AuctionEntity auction = open(NOW.minusSeconds(10), 3L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));
        when(bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())).thenReturn(true);

        writer.close(auction.getId(), 3L);

        InOrder inOrder = inOrder(auctions, bids);
        inOrder.verify(auctions).findByIdForUpdate(auction.getId());
        inOrder.verify(bids).existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed());
        verify(auctions, never()).findById(auction.getId());
    }

    @Test
    void close_should_skip_when_theAuctionNoLongerExists() {
        UUID id = UUID.randomUUID();
        when(auctions.findByIdForUpdate(id)).thenReturn(Optional.empty());

        assertThat(writer.close(id, 0L).outcome()).isEqualTo(AuctionClosureWriter.Outcome.SKIPPED);

        verifyNoInteractions(bids);
        verify(auctions, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    void close_should_skip_when_theAuctionIsNoLongerOpen(AuctionStatus status) {
        AuctionEntity auction = open(NOW.minusMinutes(1), 1L);
        auction.setStatus(status);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));

        assertThat(writer.close(auction.getId(), 1L).outcome()).isEqualTo(AuctionClosureWriter.Outcome.SKIPPED);

        assertThat(auction.getStatus()).isEqualTo(status);
        assertThat(auction.getClosedAt()).isNull();
        verifyNoInteractions(bids);
        verify(auctions, never()).saveAndFlush(any());
    }

    @Test
    void close_should_skip_when_theVersionChangedSinceTheSweepReadIt() {
        AuctionEntity auction = open(NOW.minusMinutes(1), 4L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));

        assertThat(writer.close(auction.getId(), 3L).outcome()).isEqualTo(AuctionClosureWriter.Outcome.SKIPPED);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        verifyNoInteractions(bids);
    }

    @Test
    void close_should_skip_when_theEndWasMovedAhead() {
        AuctionEntity auction = open(NOW.plusNanos(1000), 0L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));

        assertThat(writer.close(auction.getId(), 0L).outcome()).isEqualTo(AuctionClosureWriter.Outcome.SKIPPED);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.getClosedAt()).isNull();
        verify(auctions, never()).saveAndFlush(any());
    }

    @Test
    void closeManually_should_moveToWinnerEvaluation_andKeepTheScheduledEnd_when_aBidIsConfirmed() {
        AuctionEntity auction = open(NOW.plusMinutes(30), 2L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));
        when(bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())).thenReturn(true);

        AuctionResponseDto response = writer.closeManually(ORG_A, "c1", auction.getId(), 2L);

        assertThat(response.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(auction.getClosedAt()).isEqualTo(NOW);
        assertThat(auction.getEndsAt()).isEqualTo(NOW.plusMinutes(30));
        verify(auctions).saveAndFlush(auction);
        verifyNoInteractions(notices);
    }

    @Test
    void closeManually_should_markDeserted_andNotify_when_noBidIsConfirmed() {
        AuctionEntity auction = open(NOW.plusMinutes(30), 0L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));
        when(bids.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed())).thenReturn(false);

        AuctionResponseDto response = writer.closeManually(ORG_A, "c1", auction.getId(), 0L);

        assertThat(response.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(auction.getClosedAt()).isEqualTo(NOW);
        assertThat(auction.getEndsAt()).isEqualTo(NOW.plusMinutes(30));
        verify(notices).closed(auction);
    }

    @Test
    void closeManually_should_keepAnEndAlreadyReached() {
        AuctionEntity auction = open(NOW.minusMinutes(2), 0L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));

        writer.closeManually(ORG_A, "c1", auction.getId(), 0L);

        assertThat(auction.getEndsAt()).isEqualTo(NOW.minusMinutes(2));
    }

    @Test
    void closeManually_should_readTheConfirmedBidsOnlyUnderTheAuctionLock() {
        AuctionEntity auction = open(NOW.plusMinutes(5), 1L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));

        writer.closeManually(ORG_A, "c1", auction.getId(), 1L);

        InOrder inOrder = inOrder(auctions, bids);
        inOrder.verify(auctions).findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1");
        inOrder.verify(bids).existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed());
    }

    @Test
    void closeManually_should_refuseWithoutChanges_when_aBidRequestIsStillPending() {
        AuctionEntity auction = open(NOW.plusMinutes(5), 1L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));
        when(attempts.existsByOrganizationIdAndAuctionIdAndStatus(ORG_A, auction.getId(),
                AuctionBidAttemptStatus.PENDING)).thenReturn(true);

        assertThatThrownBy(() -> writer.closeManually(ORG_A, "c1", auction.getId(), 1L))
                .isInstanceOf(AuctionClosePendingBidsException.class)
                .extracting("code").isEqualTo(
                        ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode.MARKET_AUCTION_CLOSE_PENDING_BIDS);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auction.getClosedAt()).isNull();
        verify(auctions, never()).saveAndFlush(any());
        verifyNoInteractions(bids, notices);
    }

    @Test
    void close_should_notWaitForPendingRequests_when_theSweepClosesAnExpiredAuction() {
        AuctionEntity auction = open(NOW.minusSeconds(30), 2L);
        when(auctions.findByIdForUpdate(auction.getId())).thenReturn(Optional.of(auction));

        writer.close(auction.getId(), 2L);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        verifyNoInteractions(attempts);
    }

    @Test
    void closeManually_should_answerNotFound_when_theAuctionIsNotInTheCourse() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, id, "c1"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> writer.closeManually(ORG_A, "c1", id, 0L))
                .isInstanceOf(AuctionNotFoundException.class);

        verifyNoInteractions(bids);
    }

    @Test
    void closeManually_should_conflict_when_theVersionIsStale() {
        AuctionEntity auction = open(NOW.plusMinutes(5), 4L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));

        assertThatThrownBy(() -> writer.closeManually(ORG_A, "c1", auction.getId(), 3L))
                .isInstanceOf(AuctionVersionConflictException.class);

        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        verify(auctions, never()).saveAndFlush(any());
    }

    @Test
    void closeManually_should_mapALostUpdateToAVersionConflict() {
        AuctionEntity auction = open(NOW.plusMinutes(5), 0L);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));
        when(auctions.saveAndFlush(auction)).thenThrow(new OptimisticLockingFailureException("lost"));

        assertThatThrownBy(() -> writer.closeManually(ORG_A, "c1", auction.getId(), 0L))
                .isInstanceOf(AuctionVersionConflictException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    void closeManually_should_conflict_when_theAuctionIsNotOpen(AuctionStatus status) {
        AuctionEntity auction = open(NOW.plusMinutes(5), 1L);
        auction.setStatus(status);
        when(auctions.findByOrganizationIdAndIdAndCourseIdForUpdate(ORG_A, auction.getId(), "c1"))
                .thenReturn(Optional.of(auction));

        assertThatThrownBy(() -> writer.closeManually(ORG_A, "c1", auction.getId(), 1L))
                .isInstanceOf(AuctionStateConflictException.class);

        assertThat(auction.getStatus()).isEqualTo(status);
        assertThat(auction.getClosedAt()).isNull();
        verifyNoInteractions(bids);
        verify(auctions, never()).saveAndFlush(any());
    }

    private static AuctionEntity open(LocalDateTime endsAt, long version) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(auction, "version", version);
        auction.setOrganizationId(ORG_A);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(endsAt.minusHours(1));
        auction.setEndsAt(endsAt);
        return auction;
    }
}
