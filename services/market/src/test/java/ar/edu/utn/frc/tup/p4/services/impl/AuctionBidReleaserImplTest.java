package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** One release per holding bidder of a cancelled auction (US-8398 T01, DEC-014, DEC-038). */
@ExtendWith(MockitoExtension.class)
class AuctionBidReleaserImplTest {

    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final String COURSE_ID = "course-1";

    @Mock private AuctionBidRepository bids;
    @Mock private BankHoldClient holdClient;

    private AuctionBidReleaserImpl releaser;
    private AuctionEntity auction;

    @BeforeEach
    void setUp() {
        releaser = new AuctionBidReleaserImpl(bids, holdClient);
        auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
    }

    @Test
    void releasesEachGrantedHoldOnceAsItsOwnBidAggregate() {
        AuctionBidEntity active = bid(11L, "student-a", AuctionBidStatus.ACTIVE, "hold-a");
        AuctionBidEntity outbid = bid(12L, "student-b", AuctionBidStatus.OUTBID, "hold-b");
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(TestOrganizations.ORG_A, AUCTION_ID,
                EnumSet.of(AuctionBidStatus.ACTIVE, AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING)))
                .thenReturn(List.of(active, outbid));

        int released = releaser.releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED);

        assertThat(released).isEqualTo(2);
        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldReleaseRequestDto> request = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(holdClient, times(2)).releaseHold(routing.capture(), request.capture());
        assertThat(routing.getAllValues()).extracting(SagaRouting::aggregateType)
                .containsOnly(OutboxEventEntity.AGGREGATE_AUCTION_BID);
        assertThat(routing.getAllValues()).extracting(SagaRouting::aggregateId).containsExactly(11L, 12L);
        assertThat(routing.getAllValues()).extracting(SagaRouting::organizationId)
                .containsOnly(TestOrganizations.ORG_A);
        assertThat(routing.getAllValues()).extracting(SagaRouting::messageKey)
                .containsExactly("student-a:" + COURSE_ID, "student-b:" + COURSE_ID);
        assertThat(request.getAllValues()).extracting(BankHoldReleaseRequestDto::holdId)
                .containsExactly("hold-a", "hold-b");
        assertThat(request.getAllValues()).extracting(BankHoldReleaseRequestDto::releaseReason)
                .containsOnly(BankHoldReleaseReason.AUCTION_CANCELLED);
        assertThat(request.getAllValues()).extracting(BankHoldReleaseRequestDto::correlationId).containsOnlyNulls();
    }

    @Test
    void bidWithoutAGrantedHoldIdHasNothingToRelease() {
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(any(), any(), any()))
                .thenReturn(List.of(bid(13L, "student-c", AuctionBidStatus.ACTIVE, " ")));

        assertThat(releaser.releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED)).isZero();
        verify(holdClient, never()).releaseHold(any(), any());
    }

    @Test
    void auctionWithoutHoldingBidsReleasesNothing() {
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(any(), any(), any())).thenReturn(List.of());

        assertThat(releaser.releaseBidHolds(auction, BankHoldReleaseReason.AUCTION_CANCELLED)).isZero();
        verify(holdClient, never()).releaseHold(any(), any());
    }

    @Test
    void auctionAndReasonAreRequired() {
        assertThatThrownBy(() -> releaser.releaseBidHolds(null, BankHoldReleaseReason.AUCTION_CANCELLED))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> releaser.releaseBidHolds(auction, null))
                .isInstanceOf(NullPointerException.class);
    }

    private AuctionBidEntity bid(Long id, String studentId, AuctionBidStatus status, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, BigDecimal.TEN);
        ReflectionTestUtils.setField(bid, "id", id);
        bid.setStatus(status);
        bid.setHoldId(holdId);
        return bid;
    }
}
