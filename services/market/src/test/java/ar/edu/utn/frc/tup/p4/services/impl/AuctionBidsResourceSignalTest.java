package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit test for {@link AuctionBidsResourceSignal} (tpi-market#445).
 */
@DisplayName("AuctionBidsResourceSignal: market.auction-bids for the auction of the bid")
class AuctionBidsResourceSignalTest {

    @Test
    @DisplayName("changed: course staff, scope {course_id, auction_id}, the bid as aggregate and the course as key")
    void changed_publishesTheAuctionScope() {
        ResourceChangedPublisher publisher = mock(ResourceChangedPublisher.class);
        UUID auctionId = UUID.randomUUID();
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", auctionId);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("cohort-a");
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-1", new BigDecimal("110.00"));
        ReflectionTestUtils.setField(bid, "id", 9L);

        new AuctionBidsResourceSignal(publisher).changed(bid);

        verify(publisher).publish(ORG_A, "cohort-a", 9L, new ResourceChangedPayloadDto("market.auction-bids",
                Map.of("course_id", "cohort-a", "auction_id", auctionId.toString()), "course_staff"));
    }

    @ParameterizedTest(name = "released from {0}")
    @EnumSource(value = AuctionBidStatus.class, names = {"WINNING", "HOLD_REQUESTED", "ACTIVE", "OUTBID", "WITHDRAWN"})
    @DisplayName("released: only a winner taken back to active changes the table")
    void released_signalsOnlyTheFormerWinner(AuctionBidStatus previous) {
        ResourceChangedPublisher publisher = mock(ResourceChangedPublisher.class);
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("cohort-a");
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-1", new BigDecimal("110.00"));
        ReflectionTestUtils.setField(bid, "id", 9L);

        new AuctionBidsResourceSignal(publisher).released(bid, previous);

        verify(publisher, times(previous == AuctionBidStatus.WINNING ? 1 : 0)).publish(any(), any(), any(), any());
    }
}
