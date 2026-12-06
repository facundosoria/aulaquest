package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract of the winner resolution, shared by H2 and the Flyway
 * PostgreSQL subclass (US #8397, Task #12132).
 */
@DataJpaTest
@DisplayName("Auction winner resolution persistence: one record per auction")
public class AuctionWinnerResolutionRepositoryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);
    private static final BigDecimal TOP = new BigDecimal("150.00");

    @Autowired
    private AuctionWinnerResolutionRepository repository;

    @Autowired
    private AuctionBidRepository bids;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private EntityManager entityManager;

    @Test
    void save_should_reloadEveryFieldOfTheDraw() {
        AuctionEntity auction = draft();
        Long first = bid(auction, "student-a");
        Long second = bid(auction, "student-b");

        repository.saveAndFlush(AuctionWinnerResolutionEntity.drawn(ORG_A, auction.getId(), List.of(first, second), TOP,
                "SERVER_DIE_DEC_014", 1, NOW));
        entityManager.clear();
        AuctionWinnerResolutionEntity loaded = repository.findById(auction.getId()).orElseThrow();

        assertThat(loaded.isNew()).isFalse();
        assertThat(loaded.getWinningBidId()).isEqualTo(second);
        assertThat(loaded.getCandidateBidIds()).containsExactly(first, second);
        assertThat(loaded.getCandidateCount()).isEqualTo(2);
        assertThat(loaded.getTopAmount()).isEqualByComparingTo("150");
        assertThat(loaded.getRule()).isEqualTo("SERVER_DIE_DEC_014");
        assertThat(loaded.getDrawnValue()).isEqualTo(1);
        assertThat(loaded.getResolvedAt()).isEqualTo(NOW);
    }

    @Test
    void save_should_rejectASecondResolution_when_theAuctionIsAlreadyResolved() {
        AuctionEntity auction = draft();
        Long first = bid(auction, "student-a");
        Long second = bid(auction, "student-b");
        repository.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), first, TOP, NOW));
        entityManager.clear();

        assertThatThrownBy(() -> repository.saveAndFlush(
                AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), second, TOP, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /**
     * Creates a bid of the auction.
     * @param auction persisted auction
     * @param studentId bidding student
     * @return bid id
     */
    protected Long bid(AuctionEntity auction, String studentId) {
        return bids.saveAndFlush(AuctionBidEntity.place(auction, studentId, TOP)).getId();
    }

    /**
     * Creates a draft auction.
     * @return persisted auction
     */
    protected AuctionEntity draft() {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId("cohort-a");
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("professor-a");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        return auctions.saveAndFlush(auction);
    }
}
