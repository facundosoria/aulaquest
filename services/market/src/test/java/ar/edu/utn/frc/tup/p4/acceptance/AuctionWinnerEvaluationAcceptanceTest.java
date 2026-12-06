package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * H2 acceptance of the winner evaluation selection with a controlled clock
 * (US-8397, Task-8418): only closed auctions awaiting their winner are
 * evaluated, and one cancelled, open or deserted is left untouched. The
 * scenarios that resolve a winner run on PostgreSQL, because the resolver's
 * idempotent insert uses {@code ON CONFLICT}, which H2 does not support.
 */
@SpringBootTest
@DisplayName("Winner evaluation with a controlled clock (Task-8418)")
class AuctionWinnerEvaluationAcceptanceTest {

    private static final String COURSE_ID = "T8418_EVAL";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusSeconds(20);

    @MockitoBean private Clock clock;

    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionWinnerEvaluationService evaluation;
    @Autowired private AuctionWinnerResolver resolver;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        List<UUID> ids = auctions.findAll().stream().filter(a -> COURSE_ID.equals(a.getCourseId()))
                .map(AuctionEntity::getId).toList();
        for (UUID id : ids) {
            jdbc.update("update auctions set winner_bid_id = null where id = ?", id);
            jdbc.update("delete from auction_settlement_steps where auction_id = ?", id);
            jdbc.update("delete from auction_winner_candidates where auction_id = ?", id);
            jdbc.update("delete from auction_winner_resolutions where auction_id = ?", id);
            jdbc.update("delete from auction_bids where auction_id = ?", id);
            jdbc.update("delete from auctions where id = ?", id);
        }
    }

    @Test
    @DisplayName("A cancelled auction is left untouched and gets no resolution nor steps")
    void cancelledAuction_should_beLeftUntouched() {
        AuctionEntity auction = expired();
        bid(auction, "s1", "80.00", AuctionBidStatus.ACTIVE);
        closure.closeExpiredAuctions();
        jdbc.update("update auctions set status = 'CANCELLED', version = version + 1 where id = ?", auction.getId());

        evaluation.evaluateWinners();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(stored.getWinnerBidId()).isNull();
        assertThat(stored.getFinalAmount()).isNull();
        assertThat(resolver.find(ORG_A, auction.getId())).isEmpty();
        assertThat(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId())).isEmpty();
    }

    @Test
    @DisplayName("An open auction and a deserted one are not evaluated")
    void openOrDesertedAuction_should_notBeEvaluated() {
        AuctionEntity open = expired();
        bid(open, "s1", "80.00", AuctionBidStatus.ACTIVE);
        AuctionEntity deserted = expired();
        closure.closeExpiredAuctions();
        jdbc.update("update auctions set status = 'OPEN', closed_at = null where id = ?", open.getId());

        evaluation.evaluateWinners();

        assertThat(auctions.findById(open.getId()).orElseThrow().getWinnerBidId()).isNull();
        assertThat(auctions.findById(deserted.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(resolver.find(ORG_A, open.getId())).isEmpty();
        assertThat(resolver.find(ORG_A, deserted.getId())).isEmpty();
    }

    private Long bid(AuctionEntity auction, String studentId, String amount, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal(amount));
        bid.setStatus(status);
        return bids.saveAndFlush(bid).getId();
    }

    private AuctionEntity expired() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8418-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(END.minusMinutes(60));
        auction.setEndsAt(END);
        return auctions.saveAndFlush(auction);
    }
}
