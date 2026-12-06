package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Status wins over the clock in the standings of an auction closed before its scheduled end (US-8397). */
@DisplayName("Auction standings after a manual close")
class AuctionBidStandingsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 30);

    @Test
    void refresh_should_leaveEveryBidUntouched_when_theAuctionWasClosedBeforeItsScheduledEnd() {
        AuctionBidRepository bids = mock(AuctionBidRepository.class);
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(NOW.minusHours(1));
        auction.setEndsAt(NOW.plusHours(2));
        auction.setFinalPhaseMinutes(5);
        auction.closeEarlyForWinnerEvaluation(NOW);

        assertThat(new AuctionBidStandings(bids).refresh(auction, NOW)).isEqualTo(List.of());

        verifyNoInteractions(bids);
    }
}
