package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Auction winner resolution evidence")
class AuctionWinnerResolutionEntityTest {

    private static final UUID AUCTION = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final BigDecimal TOP = new BigDecimal("150.00");

    @Test
    void direct_should_recordTheSingleTopBid_withoutDraw() {
        AuctionWinnerResolutionEntity resolution = AuctionWinnerResolutionEntity.direct(ORG_A, AUCTION, 7L, TOP, NOW);

        assertThat(resolution.getAuctionId()).isEqualTo(AUCTION);
        assertThat(resolution.getWinningBidId()).isEqualTo(7L);
        assertThat(resolution.getTopAmount()).isEqualByComparingTo("150");
        assertThat(resolution.getCandidateBidIds()).containsExactly(7L);
        assertThat(resolution.getCandidateBidIds()).containsExactly(7L);
        assertThat(resolution.getCandidateCount()).isEqualTo(1);
        assertThat(resolution.getRule()).isEqualTo(AuctionWinnerResolutionEntity.SINGLE_TOP_BID_RULE);
        assertThat(resolution.getDrawnValue()).isNull();
        assertThat(resolution.getResolvedAt()).isEqualTo(NOW);
        assertThat(resolution.isNew()).isTrue();
        assertThat(resolution.getId()).isEqualTo(AUCTION);
    }

    @Test
    void drawn_should_recordCandidatesInOrder_and_theWinnerAtTheDrawnFace() {
        AuctionWinnerResolutionEntity resolution = AuctionWinnerResolutionEntity.drawn(ORG_A,
                AUCTION, List.of(3L, 7L, 9L), TOP, "SERVER_DIE_DEC_014", 1, NOW);

        assertThat(resolution.getWinningBidId()).isEqualTo(7L);
        assertThat(resolution.getCandidateBidIds()).containsExactly(3L, 7L, 9L);
        assertThat(resolution.getCandidateBidIds()).containsExactly(3L, 7L, 9L);
        assertThat(resolution.getCandidateCount()).isEqualTo(3);
        assertThat(resolution.getRule()).isEqualTo("SERVER_DIE_DEC_014");
        assertThat(resolution.getDrawnValue()).isEqualTo(1);
    }

    @Test
    void drawn_should_reject_when_theEvidenceIsInconsistent() {
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(3L), TOP, "R", 0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(7L, 3L), TOP, "R", 0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(3L, 3L), TOP, "R", 0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(3L, 7L), TOP, "R", 2, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, List.of(3L, 7L), TOP, " ", 0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.drawn(ORG_A, AUCTION, null, TOP, "R", 0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void direct_should_reject_when_aRequiredValueIsMissing() {
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.direct(ORG_A, null, 7L, TOP, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.direct(ORG_A, AUCTION, null, TOP, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.direct(ORG_A, AUCTION, 7L, BigDecimal.ZERO, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionWinnerResolutionEntity.direct(ORG_A, AUCTION, 7L, TOP, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
