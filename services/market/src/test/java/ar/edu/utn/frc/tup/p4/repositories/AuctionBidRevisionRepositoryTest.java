package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests for {@link AuctionBidRevisionRepository}. */
@DataJpaTest
@DisplayName("AuctionBidRevisionRepository persistence tests")
class AuctionBidRevisionRepositoryTest {

    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 21, 12, 0);

    @Autowired
    private AuctionBidRevisionRepository revisionRepository;

    @Autowired
    private AuctionBidRepository bidRepository;

    @Autowired
    private AuctionRepository auctionRepository;

    @Autowired
    private AuctionBidAttemptRepository attemptRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("findByBidIdOrderByRevisionSequenceAsc returns ordered revisions")
    void findByBidIdOrderByRevisionSequenceAsc_should_returnOrderedRevisions() {
        AuctionEntity auction = createAuction();
        AuctionBidEntity bid = createBid(auction, "student-1", "100.00", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity attempt1 = createAttempt(auction, "student-1", "req-1");
        AuctionBidAttemptEntity attempt2 = createAttempt(auction, "student-1", "req-2");

        createRevision(bid, auction, attempt1, 1L, "100.00", BASE_TIME);
        createRevision(bid, auction, attempt2, 2L, "150.00", BASE_TIME.plusMinutes(5));

        List<AuctionBidRevisionEntity> revisions = revisionRepository.findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(
                auction.getOrganizationId(), bid.getId());

        assertThat(revisions).hasSize(2);
        assertThat(revisions.get(0).getRevisionSequence()).isEqualTo(1L);
        assertThat(revisions.get(1).getRevisionSequence()).isEqualTo(2L);
        assertThat(revisions.get(0).getConfirmedTotalAmount()).isEqualByComparingTo("100.00");
        assertThat(revisions.get(1).getConfirmedTotalAmount()).isEqualByComparingTo("150.00");
    }

    @Test
    @DisplayName("countByOrganizationIdAndBidId returns total revisions for a bid")
    void countByBidId_should_returnCount() {
        AuctionEntity auction = createAuction();
        AuctionBidEntity bid = createBid(auction, "student-1", "100.00", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity attempt = createAttempt(auction, "student-1", "req-1");

        assertThat(revisionRepository.countByOrganizationIdAndBidId(auction.getOrganizationId(), bid.getId())).isZero();

        createRevision(bid, auction, attempt, 1L, "100.00", BASE_TIME);

        assertThat(revisionRepository.countByOrganizationIdAndBidId(auction.getOrganizationId(), bid.getId())).isEqualTo(1L);
    }

    @Test
    @DisplayName("findFirstByBidIdOrderByRevisionSequenceAsc returns earliest revision")
    void findFirstByBidIdOrderByRevisionSequenceAsc_should_returnEarliestRevision() {
        AuctionEntity auction = createAuction();
        AuctionBidEntity bid = createBid(auction, "student-1", "100.00", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity attempt1 = createAttempt(auction, "student-1", "req-1");
        AuctionBidAttemptEntity attempt2 = createAttempt(auction, "student-1", "req-2");

        createRevision(bid, auction, attempt1, 1L, "100.00", BASE_TIME);
        createRevision(bid, auction, attempt2, 2L, "150.00", BASE_TIME.plusMinutes(5));

        Optional<AuctionBidRevisionEntity> first = revisionRepository.findFirstByBidIdOrderByRevisionSequenceAsc(bid.getId());

        assertThat(first).isPresent();
        assertThat(first.get().getRevisionSequence()).isEqualTo(1L);
        assertThat(first.get().getConfirmedTotalAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("findMaxLiveAmountByAuctionIdConfirmedUntil returns max confirmed amount of live bids before cutoff")
    void findMaxLiveAmountByAuctionIdConfirmedUntil_should_returnMaxAmountBeforeCutoff() {
        AuctionEntity auction = createAuction();

        // Bid 1: ACTIVE (live), revision at BASE_TIME with 200.00
        AuctionBidEntity bid1 = createBid(auction, "student-1", "200.00", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity attempt1 = createAttempt(auction, "student-1", "req-1");
        createRevision(bid1, auction, attempt1, 1L, "200.00", BASE_TIME);

        // Bid 2: WINNING (live), revision at BASE_TIME.plusMinutes(10) with 350.00
        AuctionBidEntity bid2 = createBid(auction, "student-2", "350.00", AuctionBidStatus.WINNING);
        AuctionBidAttemptEntity attempt2 = createAttempt(auction, "student-2", "req-2");
        createRevision(bid2, auction, attempt2, 1L, "350.00", BASE_TIME.plusMinutes(10));

        // Bid 3: RELEASED (not live), revision at BASE_TIME with 500.00
        AuctionBidEntity bid3 = createBid(auction, "student-3", "500.00", AuctionBidStatus.RELEASED);
        AuctionBidAttemptEntity attempt3 = createAttempt(auction, "student-3", "req-3");
        createRevision(bid3, auction, attempt3, 1L, "500.00", BASE_TIME);

        // Bid 4: ACTIVE (live), revision AFTER cutoff with 900.00
        AuctionBidEntity bid4 = createBid(auction, "student-4", "900.00", AuctionBidStatus.ACTIVE);
        AuctionBidAttemptEntity attempt4 = createAttempt(auction, "student-4", "req-4");
        createRevision(bid4, auction, attempt4, 1L, "900.00", BASE_TIME.plusHours(1));

        LocalDateTime cutoff = BASE_TIME.plusMinutes(20);
        List<AuctionBidStatus> liveStatuses = List.of(AuctionBidStatus.ACTIVE, AuctionBidStatus.WINNING, AuctionBidStatus.OUTBID);

        Optional<BigDecimal> maxAmount = revisionRepository.findMaxLiveAmountByAuctionIdConfirmedUntil(
                auction.getId(), cutoff, liveStatuses);

        assertThat(maxAmount).isPresent();
        assertThat(maxAmount.get()).isEqualByComparingTo("350.00");
    }

    @Test
    @DisplayName("findMaxLiveAmountByAuctionIdConfirmedUntil returns empty when no revisions match")
    void findMaxLiveAmountByAuctionIdConfirmedUntil_should_returnEmpty_whenNoMatch() {
        AuctionEntity auction = createAuction();
        AuctionBidEntity bid = createBid(auction, "student-1", "100.00", AuctionBidStatus.RELEASED);
        AuctionBidAttemptEntity attempt = createAttempt(auction, "student-1", "req-1");
        createRevision(bid, auction, attempt, 1L, "100.00", BASE_TIME);

        Optional<BigDecimal> maxAmount = revisionRepository.findMaxLiveAmountByAuctionIdConfirmedUntil(
                auction.getId(), BASE_TIME.minusHours(1), List.of(AuctionBidStatus.ACTIVE));

        assertThat(maxAmount).isEmpty();
    }

    @Test
    @DisplayName("pageAuctionHistory pages every revision newest first, with its bid state and latest sequence")
    void pageAuctionHistory_should_listEveryRevisionNewestFirst() {
        AuctionEntity auction = createAuction();
        AuctionEntity other = createAuction();
        AuctionBidEntity raised = createBid(auction, "student-1", "150.00", AuctionBidStatus.ACTIVE);
        createRevision(raised, auction, createAttempt(auction, "student-1", "h-1"), 1L, "100.00", BASE_TIME);
        createRevision(raised, auction, createAttempt(auction, "student-1", "h-2"), 2L, "150.00",
                BASE_TIME.plusMinutes(10));
        AuctionBidEntity released = createBid(auction, "student-2", "120.00", AuctionBidStatus.RELEASED);
        createRevision(released, auction, createAttempt(auction, "student-2", "h-3"), 1L, "120.00",
                BASE_TIME.plusMinutes(5));
        AuctionBidEntity foreign = createBid(other, "student-1", "500.00", AuctionBidStatus.ACTIVE);
        createRevision(foreign, other, createAttempt(other, "student-1", "h-4"), 1L, "500.00", BASE_TIME);

        var page = revisionRepository.pageAuctionHistory(TestOrganizations.ORG_A, auction.getId(),
                org.springframework.data.domain.PageRequest.of(0, 2));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(AuctionBidHistoryView::getStudentId)
                .containsExactly("student-1", "student-2");
        AuctionBidHistoryView newest = page.getContent().get(0);
        assertThat(newest.getAmount()).isEqualByComparingTo("150.00");
        assertThat(newest.getPlacedAt()).isEqualTo(BASE_TIME.plusMinutes(10));
        assertThat(newest.getRevisionSequence()).isEqualTo(2L);
        assertThat(newest.getLatestSequence()).isEqualTo(2L);
        assertThat(newest.getBidStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(page.getContent().get(1).getBidStatus()).isEqualTo(AuctionBidStatus.RELEASED);

        var last = revisionRepository.pageAuctionHistory(TestOrganizations.ORG_A, auction.getId(),
                org.springframework.data.domain.PageRequest.of(1, 2)).getContent();
        assertThat(last).singleElement().satisfies(row -> {
            assertThat(row.getRevisionSequence()).isEqualTo(1L);
            assertThat(row.getLatestSequence()).isEqualTo(2L);
        });
        assertThat(revisionRepository.pageAuctionHistory(TestOrganizations.ORG_B, auction.getId(),
                org.springframework.data.domain.PageRequest.of(0, 2)).getTotalElements()).isZero();
    }

    private AuctionEntity createAuction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId("course-1");
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        return auctionRepository.saveAndFlush(auction);
    }

    private AuctionBidEntity createBid(AuctionEntity auction, String student, String amount, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        bid.setStatus(status);
        return bidRepository.saveAndFlush(bid);
    }

    private AuctionBidAttemptEntity createAttempt(AuctionEntity auction, String student, String key) {
        return attemptRepository.saveAndFlush(AuctionBidAttemptEntity.pending(
                auction.getOrganizationId(), auction.getId(), student, BigDecimal.TEN, key, "h".repeat(64)));
    }

    private void createRevision(AuctionBidEntity bid, AuctionEntity auction, AuctionBidAttemptEntity attempt,
                                Long sequence, String amount, LocalDateTime confirmedAt) {
        attempt.confirmWith(bid.getId());
        attemptRepository.saveAndFlush(attempt);
        revisionRepository.saveAndFlush(AuctionBidRevisionEntity.confirmed(
                auction.getOrganizationId(), bid.getId(), auction.getId(), attempt.getId(), sequence, new BigDecimal(amount), confirmedAt));
        entityManager.clear();
    }
}
