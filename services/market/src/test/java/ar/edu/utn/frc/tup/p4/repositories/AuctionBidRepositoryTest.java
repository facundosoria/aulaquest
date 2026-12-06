package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidRevisionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidExclusionReason;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract of the auction bid, shared by H2 and the Flyway
 * PostgreSQL subclass (US #11436 T01, DEC-038).
 */
@DataJpaTest
@DisplayName("Auction bid persistence with a Long saga identity")
public class AuctionBidRepositoryTest {

    private static final UUID ORG = TestOrganizations.ORG_A;

    private static final UUID OTHER = TestOrganizations.ORG_B;

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);

    @Autowired
    private AuctionBidRepository repository;

    @Autowired
    private AuctionBidAttemptRepository attempts;

    @Autowired
    private AuctionBidRevisionRepository revisions;

    @Autowired
    private AuctionBidExclusionRepository exclusions;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private EntityManager entityManager;

    @Test
    void save_should_assignLongId_and_reloadEveryField() {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-a", new BigDecimal("120.00"));
        bid.setHoldId("hold-1");
        bid.setHoldExpiresAt(NOW.plusDays(1));

        AuctionBidEntity loaded = reload(bid);

        assertThat(loaded.getId()).isPositive();
        assertThat(loaded.getAuctionId()).isEqualTo(auction.getId());
        assertThat(loaded.getCourseId()).isEqualTo("cohort-a");
        assertThat(loaded.getStudentId()).isEqualTo("student-a");
        assertThat(loaded.getAmount()).isEqualByComparingTo("120");
        assertThat(loaded.getHoldId()).isEqualTo("hold-1");
        assertThat(loaded.getHoldExpiresAt()).isEqualTo(NOW.plusDays(1));
        assertThat(loaded.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
    }

    @Test
    void status_should_persistEveryState() {
        AuctionEntity auction = draft();
        for (AuctionBidStatus status : AuctionBidStatus.values()) {
            AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-" + status, BigDecimal.TEN);
            bid.setStatus(status);
            assertThat(reload(bid).getStatus()).isEqualTo(status);
        }
    }

    @Test
    void findLiveBid_should_returnOnlyThatStudentsBid() {
        AuctionEntity auction = draft();
        AuctionEntity other = draft();
        Long mine = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN)).getId();
        reload(AuctionBidEntity.place(auction, "student-b", BigDecimal.TEN));
        reload(AuctionBidEntity.place(other, "student-a", BigDecimal.TEN));

        assertThat(repository.findLiveBid(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(mine);
        assertThat(repository.findLiveBid(ORG, auction.getId(), "student-c")).isEmpty();
    }

    @Test
    void findLiveBidForUpdate_should_returnOnlyThatStudentsBid() {
        AuctionEntity auction = draft();
        AuctionEntity other = draft();
        Long mine = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN)).getId();
        reload(AuctionBidEntity.place(auction, "student-b", BigDecimal.TEN));
        reload(AuctionBidEntity.place(other, "student-a", BigDecimal.TEN));

        assertThat(repository.findLiveBidForUpdate(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(mine);
        assertThat(repository.findLiveBidForUpdate(ORG, auction.getId(), "student-c")).isEmpty();
        assertThat(repository.findLiveBidForUpdate(OTHER, auction.getId(), "student-a")).isEmpty();
    }

    @Test
    void liveAndLatestLookups_should_separateAWithdrawnRowFromItsReEntry() {
        AuctionEntity auction = draft();
        Long withdrawn = reload(withdrawnBid(auction, "student-a")).getId();
        Long reEntry = reload(AuctionBidEntity.reenter(auction, "student-a", new BigDecimal("30.00"))).getId();

        assertThat(repository.findLiveBid(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(reEntry);
        assertThat(repository.findLiveBidForUpdate(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(reEntry);
        assertThat(repository.findLatestBid(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(reEntry);
        assertThat(reEntry).isGreaterThan(withdrawn);
    }

    @Test
    void liveLookups_should_findNothing_andLatestShouldFindTheWithdrawnRow_whenTheStudentNeverBidAgain() {
        AuctionEntity auction = draft();
        Long withdrawn = reload(withdrawnBid(auction, "student-a")).getId();

        assertThat(repository.findLiveBid(ORG, auction.getId(), "student-a")).isEmpty();
        assertThat(repository.findLiveBidForUpdate(ORG, auction.getId(), "student-a")).isEmpty();
        assertThat(repository.findLatestBid(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(withdrawn);
        assertThat(repository.findLatestBid(OTHER, auction.getId(), "student-a")).isEmpty();
        assertThat(repository.findLatestBid(ORG, auction.getId(), "student-c")).isEmpty();
    }

    @Test
    void findLatestBid_should_returnTheHighestIdOfThreeEntries() {
        AuctionEntity auction = draft();
        reload(withdrawnBid(auction, "student-a"));
        AuctionBidEntity secondEntry = AuctionBidEntity.reenter(auction, "student-a", BigDecimal.TEN);
        secondEntry.setStatus(AuctionBidStatus.ACTIVE);
        secondEntry.withdraw(NOW);
        secondEntry.setStatus(AuctionBidStatus.RELEASED);
        reload(secondEntry);
        Long third = reload(AuctionBidEntity.reenter(auction, "student-a", BigDecimal.TEN)).getId();

        assertThat(repository.findLatestBid(ORG, auction.getId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(third);
    }

    @Test
    void holdOrderId_should_beTheAuctionIdOnTheFirstEntry_andARandomOneOnEveryReEntry() {
        AuctionEntity auction = draft();
        AuctionBidEntity first = reload(withdrawnBid(auction, "student-a"));
        AuctionBidEntity secondEntry = AuctionBidEntity.reenter(auction, "student-a", BigDecimal.TEN);
        secondEntry.setStatus(AuctionBidStatus.ACTIVE);
        secondEntry.withdraw(NOW);
        secondEntry.setStatus(AuctionBidStatus.RELEASED);
        AuctionBidEntity second = reload(secondEntry);
        AuctionBidEntity third = reload(AuctionBidEntity.reenter(auction, "student-a", BigDecimal.TEN));

        assertThat(first.getHoldOrderId()).isEqualTo(auction.getId());
        assertThat(second.getHoldOrderId()).isNotEqualTo(auction.getId());
        assertThat(third.getHoldOrderId()).isNotEqualTo(auction.getId()).isNotEqualTo(second.getHoldOrderId());
        assertThat(repository.findByHoldOrderIdAndStudentId(second.getHoldOrderId(), "student-a"))
                .map(AuctionBidEntity::getId).contains(second.getId());
        assertThat(repository.findByHoldOrderIdAndStudentId(second.getHoldOrderId(), "student-b")).isEmpty();
        assertThat(repository.findByHoldOrderIdAndStudentId(UUID.randomUUID(), "student-a")).isEmpty();
    }

    @Test
    void findRankingRows_should_showTheReEntryOnly_andLeaveTheWithdrawnRowOut() {
        AuctionEntity auction = draft();
        reload(withdrawnBid(auction, "student-a"));
        AuctionBidEntity reEntry = AuctionBidEntity.reenter(auction, "student-a", new BigDecimal("30.00"));
        reEntry.setStatus(AuctionBidStatus.ACTIVE);
        Long reEntryId = reload(reEntry).getId();
        AuctionBidEntity rival = AuctionBidEntity.place(auction, "student-b", new BigDecimal("20.00"));
        rival.setStatus(AuctionBidStatus.ACTIVE);
        Long rivalId = reload(rival).getId();

        List<AuctionRankingRow> rows = repository.findRankingRows(ORG, auction.getId(),
                AuctionBidStatus.confirmed());

        assertThat(rows).extracting(AuctionRankingRow::getBidId).containsExactlyInAnyOrder(reEntryId, rivalId);
        AuctionRankingRow reEntryRow = rows.stream().filter(row -> row.getBidId().equals(reEntryId))
                .findFirst().orElseThrow();
        assertThat(reEntryRow.getAmount()).isEqualByComparingTo("30");
    }

    @Test
    void findByOrganizationIdAndIdForUpdate_should_notSeeTheBidOfAnotherOrganization() {
        Long id = reload(AuctionBidEntity.place(draft(), "student-a", BigDecimal.TEN)).getId();

        assertThat(repository.findByOrganizationIdAndIdForUpdate(ORG, id)).isPresent();
        assertThat(repository.findByOrganizationIdAndIdForUpdate(OTHER, id)).isEmpty();
    }

    @Test
    void findByHoldId_should_returnTheBidHoldingIt() {
        AuctionBidEntity bid = AuctionBidEntity.place(draft(), "student-a", BigDecimal.TEN);
        bid.setHoldId("hold-7");
        Long id = reload(bid).getId();

        assertThat(repository.findByHoldId("hold-7")).map(AuctionBidEntity::getId).contains(id);
        assertThat(repository.findByHoldId("hold-unknown")).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(AuctionBidStatus.class)
    void existsByAuctionIdAndStatusIn_should_countOnlyConfirmedBidsOfThatAuction(AuctionBidStatus status) {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN);
        bid.setStatus(status);
        reload(bid);
        AuctionBidEntity elsewhere = AuctionBidEntity.place(draft(), "student-a", BigDecimal.TEN);
        elsewhere.setStatus(AuctionBidStatus.ACTIVE);
        reload(elsewhere);

        assertThat(repository.existsByAuctionIdAndStatusIn(auction.getId(), AuctionBidStatus.confirmed()))
                .isEqualTo(status.isConfirmed());
    }

    @Test
    void existsByAuctionIdAndStatusIn_should_beFalse_when_theAuctionHasNoBids() {
        assertThat(repository.existsByAuctionIdAndStatusIn(draft().getId(), AuctionBidStatus.confirmed()))
                .isFalse();
    }

    @Test
    void save_should_rejectTwoRowsOfTheSameStudent_withTheSameHoldOrderId() {
        AuctionEntity auction = draft();
        repository.saveAndFlush(withdrawnBid(auction, "student-a"));

        assertThatThrownBy(() -> repository.saveAndFlush(
                AuctionBidEntity.place(auction, "student-a", BigDecimal.ONE)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void save_should_allowTheFirstEntryOrderId_toBeSharedByDifferentStudents() {
        AuctionEntity auction = draft();
        repository.saveAndFlush(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN));

        AuctionBidEntity other = repository.saveAndFlush(
                AuctionBidEntity.place(auction, "student-b", BigDecimal.TEN));

        assertThat(other.getHoldOrderId()).isEqualTo(auction.getId());
    }

    @Test
    void save_should_allowASecondRow_when_theFirstOneWasWithdrawn() {
        AuctionEntity auction = draft();
        repository.saveAndFlush(withdrawnBid(auction, "student-a"));

        AuctionBidEntity second = repository.saveAndFlush(
                AuctionBidEntity.reenter(auction, "student-a", BigDecimal.ONE));

        assertThat(second.getId()).isPositive();
        assertThat(repository.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(ORG, auction.getId(),
                List.of(AuctionBidStatus.RELEASED, AuctionBidStatus.HOLD_REQUESTED))).hasSize(2);
    }

    @Test
    void save_should_rejectSecondBid_when_sameHoldId_but_allowManyWithoutHold() {
        AuctionEntity auction = draft();
        AuctionBidEntity first = AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN);
        first.setHoldId("hold-dup");
        repository.saveAndFlush(first);
        repository.saveAndFlush(AuctionBidEntity.place(auction, "student-b", BigDecimal.TEN));
        repository.saveAndFlush(AuctionBidEntity.place(auction, "student-c", BigDecimal.TEN));
        AuctionBidEntity second = AuctionBidEntity.place(auction, "student-d", BigDecimal.TEN);
        second.setHoldId("hold-dup");

        assertThatThrownBy(() -> repository.saveAndFlush(second))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void attempt_should_reloadEveryField_andAllowBidLinkAfterCreation() {
        AuctionEntity auction = draft();
        AuctionBidAttemptEntity attempt = AuctionBidAttemptEntity.pending(ORG, auction.getId(), "student-a",
                new BigDecimal("120.00"), "request-1", "a".repeat(64));
        Long attemptId = attempts.saveAndFlush(attempt).getId();

        AuctionBidEntity bid = reload(AuctionBidEntity.place(auction, "student-a", new BigDecimal("120.00")));
        attempt.confirmWith(bid.getId());
        attempts.saveAndFlush(attempt);
        entityManager.clear();

        AuctionBidAttemptEntity loaded = attempts.findById(attemptId).orElseThrow();
        assertThat(loaded.getAuctionId()).isEqualTo(auction.getId());
        assertThat(loaded.getStudentId()).isEqualTo("student-a");
        assertThat(loaded.getBidId()).isEqualTo(bid.getId());
        assertThat(loaded.getRequestedTotalAmount()).isEqualByComparingTo("120");
        assertThat(loaded.getIdempotencyKey()).isEqualTo("request-1");
        assertThat(loaded.getRequestFingerprint()).isEqualTo("a".repeat(64));
        assertThat(loaded.getStatus()).isEqualTo(AuctionBidAttemptStatus.CONFIRMED);
        assertThat(loaded.getVersion()).isEqualTo(1L);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
    }

    @Test
    void attempt_shouldPersistCallerSuppliedCreationTimestamp() {
        AuctionEntity auction = draft();
        LocalDateTime suppliedCreatedAt = NOW.plusNanos(123_000);
        AuctionBidAttemptEntity attempt = AuctionBidAttemptEntity.pending(ORG, auction.getId(), "student-a",
                new BigDecimal("120.00"), "request-1", "a".repeat(64), suppliedCreatedAt);

        Long attemptId = attempts.saveAndFlush(attempt).getId();
        entityManager.clear();

        assertThat(attempts.findById(attemptId).orElseThrow().getCreatedAt()).isEqualTo(suppliedCreatedAt);
    }

    @Test
    void attempt_should_rejectDuplicateIdempotencyKey_forSameAuctionAndStudent() {
        AuctionEntity auction = draft();
        attempts.saveAndFlush(AuctionBidAttemptEntity.pending(ORG, auction.getId(), "student-a", BigDecimal.TEN,
                "request-1", "a".repeat(64)));

        assertThatThrownBy(() -> attempts.saveAndFlush(AuctionBidAttemptEntity.pending(ORG, auction.getId(),
                "student-a", BigDecimal.ONE, "request-1", "b".repeat(64))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void attempt_should_persistRejection_withoutCreatingABidLink() {
        AuctionBidAttemptEntity attempt = AuctionBidAttemptEntity.pending(ORG, draft().getId(), "student-a",
                BigDecimal.TEN, "request-1", "a".repeat(64));
        attempt.reject();

        Long id = attempts.saveAndFlush(attempt).getId();
        entityManager.clear();

        AuctionBidAttemptEntity loaded = attempts.findById(id).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(AuctionBidAttemptStatus.REJECTED);
        assertThat(loaded.getBidId()).isNull();
    }

    @Test
    void revision_should_reloadEveryField_andRejectDuplicateSequence() {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN));
        AuctionBidAttemptEntity firstAttempt = savedAttempt(auction, "student-a", "request-1");
        firstAttempt.confirmWith(bid.getId());
        attempts.saveAndFlush(firstAttempt);
        AuctionBidRevisionEntity revision = AuctionBidRevisionEntity.confirmed(ORG, bid.getId(), auction.getId(),
                firstAttempt.getId(), 1L, BigDecimal.TEN, NOW);
        Long revisionId = revisions.saveAndFlush(revision).getId();
        entityManager.clear();

        AuctionBidRevisionEntity loaded = revisions.findById(revisionId).orElseThrow();
        assertThat(loaded.getBidId()).isEqualTo(bid.getId());
        assertThat(loaded.getAuctionId()).isEqualTo(auction.getId());
        assertThat(loaded.getOriginatingAttemptId()).isEqualTo(firstAttempt.getId());
        assertThat(loaded.getRevisionSequence()).isEqualTo(1L);
        assertThat(loaded.getConfirmedTotalAmount()).isEqualByComparingTo("10");
        assertThat(loaded.getConfirmedAt()).isEqualTo(NOW);

        AuctionBidAttemptEntity secondAttempt = savedAttempt(auction, "student-a", "request-2");
        assertThatThrownBy(() -> revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(ORG, bid.getId(),
                auction.getId(), secondAttempt.getId(), 1L, BigDecimal.ONE, NOW.plusMinutes(1))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void revision_should_rejectDuplicateOriginatingAttempt() {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN));
        AuctionBidAttemptEntity attempt = savedAttempt(auction, "student-a", "request-1");
        revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(ORG, bid.getId(), auction.getId(), attempt.getId(),
                1L, BigDecimal.TEN, NOW));

        assertThatThrownBy(() -> revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(ORG, bid.getId(),
                auction.getId(), attempt.getId(), 2L, new BigDecimal("20.00"), NOW.plusMinutes(1))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void exclusion_should_reloadEveryField_andRejectDuplicateStudent() {
        AuctionEntity auction = draft();
        AuctionBidExclusionEntity exclusion = AuctionBidExclusionEntity.exclude(ORG, auction.getId(), "student-a",
                AuctionBidExclusionReason.UNENROLLED, NOW);
        Long exclusionId = exclusions.saveAndFlush(exclusion).getId();
        entityManager.clear();

        AuctionBidExclusionEntity loaded = exclusions.findById(exclusionId).orElseThrow();
        assertThat(loaded.getAuctionId()).isEqualTo(auction.getId());
        assertThat(loaded.getStudentId()).isEqualTo("student-a");
        assertThat(loaded.getReason()).isEqualTo(AuctionBidExclusionReason.UNENROLLED);
        assertThat(loaded.getExcludedAt()).isEqualTo(NOW);

        assertThatThrownBy(() -> exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(ORG, auction.getId(),
                "student-a", AuctionBidExclusionReason.UNENROLLED, NOW.plusMinutes(1))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void amountFactories_should_rejectZeroAndNegativeTotals() {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN));
        AuctionBidAttemptEntity attempt = savedAttempt(auction, "student-a", "request-1");

        assertThatThrownBy(() -> AuctionBidAttemptEntity.pending(ORG, auction.getId(), "student-b", BigDecimal.ZERO,
                "request-2", "b".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionBidRevisionEntity.confirmed(ORG, bid.getId(), auction.getId(), attempt.getId(),
                1L, BigDecimal.ONE.negate(), NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void finders_should_notSeeRowsOfAnotherOrganization() {
        AuctionEntity auction = draft();
        AuctionBidEntity bid = reload(AuctionBidEntity.place(auction, "student-a", BigDecimal.TEN));
        bid.setStatus(AuctionBidStatus.ACTIVE);
        repository.saveAndFlush(bid);
        AuctionBidAttemptEntity attempt = savedAttempt(auction, "student-a", "request-1");
        attempt.confirmWith(bid.getId());
        attempts.saveAndFlush(attempt);
        revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(ORG, bid.getId(), auction.getId(),
                attempt.getId(), 1L, BigDecimal.TEN, NOW));
        exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(ORG, auction.getId(), "student-a",
                AuctionBidExclusionReason.UNENROLLED, NOW));
        entityManager.clear();

        assertThat(repository.findLatestBid(ORG, auction.getId(), "student-a")).isPresent();
        assertThat(repository.findLatestBid(OTHER, auction.getId(), "student-a")).isEmpty();
        assertThat(repository.findLiveBid(ORG, auction.getId(), "student-a")).isPresent();
        assertThat(repository.findLiveBid(OTHER, auction.getId(), "student-a")).isEmpty();
        assertThat(repository.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(ORG, auction.getId(),
                AuctionBidStatus.confirmed())).isPresent();
        assertThat(repository.findMaxAmountByOrganizationIdAndAuctionIdAndStatusIn(OTHER, auction.getId(),
                AuctionBidStatus.confirmed())).isEmpty();
        assertThat(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(ORG, auction.getId(),
                "student-a", "request-1")).isPresent();
        assertThat(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndIdempotencyKey(OTHER, auction.getId(),
                "student-a", "request-1")).isEmpty();
        assertThat(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(OTHER, auction.getId(),
                "student-a", AuctionBidAttemptStatus.CONFIRMED)).isEmpty();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(ORG, auction.getId(), "student-a"))
                .isPresent();
        assertThat(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(OTHER, auction.getId(), "student-a"))
                .isEmpty();
        assertThat(revisions.findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(ORG, bid.getId())).hasSize(1);
        assertThat(revisions.findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(OTHER, bid.getId()))
                .isEmpty();
    }

    @Test
    void factories_should_requireTheOrganization() {
        assertThatThrownBy(() -> AuctionBidAttemptEntity.pending(null, UUID.randomUUID(), "student-a",
                BigDecimal.TEN, "request-1", "a".repeat(64))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionBidRevisionEntity.confirmed(null, 1L, UUID.randomUUID(), 1L, 1L,
                BigDecimal.TEN, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuctionBidExclusionEntity.exclude(null, UUID.randomUUID(), "student-a",
                AuctionBidExclusionReason.UNENROLLED, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Grouped best confirmed amount per auction (US-8396 T01 / Task-8415). Kept in its own
     * group, with one distinct student per bid of an auction (unique per auction and student).
     */
    @Nested
    @DisplayName("best amount per auction")
    class BestAmounts {

        @Test
        void findBestAmounts_should_returnTheHighestConfirmedAmount_ignoringUncountedStatuses() {
            AuctionEntity auction = draft();
            bid(auction, "s-1", "100", AuctionBidStatus.ACTIVE);
            bid(auction, "s-2", "150", AuctionBidStatus.OUTBID);
            bid(auction, "s-3", "180", AuctionBidStatus.WINNING);
            bid(auction, "s-4", "500", AuctionBidStatus.HOLD_REQUESTED);
            bid(auction, "s-5", "400", AuctionBidStatus.REJECTED);
            bid(auction, "s-6", "300", AuctionBidStatus.RELEASED);

            List<AuctionBestBidView> rows = repository.findBestAmounts(ORG,
                    List.of(auction.getId()), AuctionBidStatus.confirmed());

            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getAuctionId()).isEqualTo(auction.getId());
            assertThat(rows.get(0).getAmount()).isEqualByComparingTo("180");
        }

        @Test
        void findBestAmounts_should_groupByAuction_inOneCall() {
            AuctionEntity first = draft();
            AuctionEntity second = draft();
            bid(first, "s-1", "100", AuctionBidStatus.ACTIVE);
            bid(second, "s-1", "400", AuctionBidStatus.ACTIVE);
            bid(second, "s-2", "450", AuctionBidStatus.OUTBID);

            List<AuctionBestBidView> rows = repository.findBestAmounts(ORG,
                    List.of(first.getId(), second.getId()), AuctionBidStatus.confirmed());

            assertThat(rows).hasSize(2);
            assertThat(amountOf(rows, first.getId())).isEqualByComparingTo("100");
            assertThat(amountOf(rows, second.getId())).isEqualByComparingTo("450");
        }

        @Test
        void findBestAmounts_should_notReturnAnAuction_when_itIsNotInTheRequestedIds() {
            AuctionEntity requested = draft();
            AuctionEntity other = draft();
            bid(requested, "s-1", "100", AuctionBidStatus.ACTIVE);
            bid(other, "s-1", "900", AuctionBidStatus.ACTIVE);

            List<AuctionBestBidView> rows = repository.findBestAmounts(ORG,
                    List.of(requested.getId()), AuctionBidStatus.confirmed());

            assertThat(rows).extracting(AuctionBestBidView::getAuctionId).containsExactly(requested.getId());
        }

        @Test
        void findBestAmounts_should_notSeeTheBidsOfAnotherOrganization() {
            AuctionEntity auction = draft();
            bid(auction, "s-1", "100", AuctionBidStatus.ACTIVE);

            assertThat(repository.findBestAmounts(OTHER, List.of(auction.getId()), AuctionBidStatus.confirmed()))
                    .isEmpty();
        }

        @Test
        void findBestAmounts_should_omitTheAuction_when_everyBidIsUncounted() {
            AuctionEntity auction = draft();
            bid(auction, "s-1", "500", AuctionBidStatus.HOLD_REQUESTED);
            bid(auction, "s-2", "400", AuctionBidStatus.REJECTED);
            bid(auction, "s-3", "300", AuctionBidStatus.RELEASED);

            assertThat(repository.findBestAmounts(ORG, List.of(auction.getId()), AuctionBidStatus.confirmed()))
                    .isEmpty();
        }

        @Test
        void findBestAmounts_should_returnTheMaximum_notTheLatestNorTheFirst() {
            AuctionEntity auction = draft();
            bid(auction, "s-1", "200", AuctionBidStatus.ACTIVE);
            bid(auction, "s-2", "350", AuctionBidStatus.ACTIVE);
            bid(auction, "s-3", "275", AuctionBidStatus.ACTIVE);

            List<AuctionBestBidView> rows = repository.findBestAmounts(ORG,
                    List.of(auction.getId()), AuctionBidStatus.confirmed());

            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getAmount()).isEqualByComparingTo("350");
        }

        private void bid(AuctionEntity auction, String student, String amount, AuctionBidStatus status) {
            AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
            bid.setStatus(status);
            repository.saveAndFlush(bid);
            entityManager.clear();
        }

        private BigDecimal amountOf(List<AuctionBestBidView> rows, UUID auctionId) {
            return rows.stream().filter(row -> row.getAuctionId().equals(auctionId))
                    .map(AuctionBestBidView::getAmount).findFirst().orElseThrow();
        }
    }

    /**
     * Frozen best of the final phase (US-8396 T01 / Task-8415): the highest confirmed total among the
     * revisions confirmed strictly before the cutoff, which here is {@link #NOW}. Each revision belongs to a
     * distinct student (unique bid per auction and student, one pending attempt per student on PostgreSQL).
     */
    @Nested
    @DisplayName("frozen best per auction")
    class FrozenBest {

        @Test
        void findMaxConfirmed_should_returnTheHighestTotalBeforeTheCutoff_regardlessOfInsertionOrder() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "300", NOW.minusMinutes(20), AuctionBidStatus.ACTIVE);
            revision(auction, "s-2", "600", NOW.plusMinutes(5), AuctionBidStatus.ACTIVE);
            revision(auction, "s-3", "120", NOW.minusMinutes(30), AuctionBidStatus.OUTBID);
            revision(auction, "s-4", "210", NOW.minusMinutes(10), AuctionBidStatus.OUTBID);

            assertFrozenBest(auction, "300");
        }

        @Test
        void findMaxConfirmed_should_excludeARevisionConfirmedExactlyAtTheCutoff() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "500", NOW, AuctionBidStatus.ACTIVE);
            revision(auction, "s-2", "200", NOW.minusMinutes(1), AuctionBidStatus.ACTIVE);

            assertFrozenBest(auction, "200");
        }

        @Test
        void findMaxConfirmed_should_includeARevisionConfirmedOneMicrosecondBeforeTheCutoff() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "500", NOW.minusNanos(1_000), AuctionBidStatus.ACTIVE);
            revision(auction, "s-2", "200", NOW.minusMinutes(1), AuctionBidStatus.ACTIVE);

            assertFrozenBest(auction, "500");
        }

        @Test
        void findMaxConfirmed_should_ignoreTheRevisionsOfOtherAuctions() {
            AuctionEntity auction = draft();
            AuctionEntity other = draft();
            revision(auction, "s-1", "200", NOW.minusMinutes(5), AuctionBidStatus.ACTIVE);
            revision(other, "s-1", "900", NOW.minusMinutes(5), AuctionBidStatus.ACTIVE);

            assertFrozenBest(auction, "200");
            assertFrozenBest(other, "900");
        }

        @Test
        void findMaxConfirmed_should_beEmpty_when_theAuctionHasNoRevision() {
            assertThat(frozenBest(draft())).isEmpty();
        }

        @Test
        void findMaxConfirmed_should_beEmpty_when_everyRevisionIsAtOrAfterTheCutoff() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "500", NOW, AuctionBidStatus.ACTIVE);
            revision(auction, "s-2", "700", NOW.plusMinutes(1), AuctionBidStatus.ACTIVE);

            assertThat(frozenBest(auction)).isEmpty();
        }

        @Test
        void findMaxConfirmed_should_keepCountingARevision_whoseBidWasReleasedAndWhoseBidderWasExcluded() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "400", NOW.minusMinutes(5), AuctionBidStatus.RELEASED);
            exclusions.saveAndFlush(AuctionBidExclusionEntity.exclude(auction.getOrganizationId(), auction.getId(), "s-1",
                    AuctionBidExclusionReason.UNENROLLED, NOW.plusMinutes(1)));
            revision(auction, "s-2", "200", NOW.minusMinutes(6), AuctionBidStatus.ACTIVE);
            entityManager.clear();

            assertFrozenBest(auction, "400");
        }

        @Test
        void findMaxConfirmed_should_notCountARevisionConfirmedAfterTheCutoff_forABidSentBeforeIt() {
            AuctionEntity auction = draft();
            revision(auction, "s-1", "500", NOW.minusMinutes(10), NOW.plusSeconds(1), AuctionBidStatus.ACTIVE);
            revision(auction, "s-2", "200", NOW.minusMinutes(9), NOW.minusMinutes(8), AuctionBidStatus.ACTIVE);

            assertFrozenBest(auction, "200");
        }

        private void assertFrozenBest(AuctionEntity auction, String expected) {
            assertThat(frozenBest(auction)).get(InstanceOfAssertFactories.BIG_DECIMAL).isEqualByComparingTo(expected);
        }

        private Optional<BigDecimal> frozenBest(AuctionEntity auction) {
            return revisions.findMaxConfirmedTotalAmountByAuctionIdAndConfirmedAtBefore(auction.getId(), NOW);
        }

        private void revision(AuctionEntity auction, String student, String amount, LocalDateTime confirmedAt,
                              AuctionBidStatus status) {
            revision(auction, student, amount, confirmedAt.minusMinutes(1), confirmedAt, status);
        }

        private void revision(AuctionEntity auction, String student, String amount, LocalDateTime sentAt,
                              LocalDateTime confirmedAt, AuctionBidStatus status) {
            AuctionBidEntity placed = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
            placed.setStatus(status);
            AuctionBidEntity bid = reload(placed);
            AuctionBidAttemptEntity attempt = attempts.saveAndFlush(AuctionBidAttemptEntity.pending(
                    auction.getOrganizationId(), auction.getId(), student, new BigDecimal(amount),
                    "request-" + student, "c".repeat(64), sentAt));
            attempt.confirmWith(bid.getId());
            attempts.saveAndFlush(attempt);
            revisions.saveAndFlush(AuctionBidRevisionEntity.confirmed(auction.getOrganizationId(), bid.getId(),
                    auction.getId(), attempt.getId(), 1L, new BigDecimal(amount), confirmedAt));
            entityManager.clear();
        }
    }

    private AuctionBidEntity reload(AuctionBidEntity bid) {
        Long id = repository.saveAndFlush(bid).getId();
        entityManager.clear();
        return repository.findById(id).orElseThrow();
    }

    private static AuctionBidEntity withdrawnBid(AuctionEntity auction, String student) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, BigDecimal.TEN);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.withdraw(NOW);
        bid.setStatus(AuctionBidStatus.RELEASED);
        return bid;
    }

    private AuctionEntity draft() {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId("cohort-a");
        auction.setCreatedBy("professor-a");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        return auctions.saveAndFlush(auction);
    }

    private AuctionBidAttemptEntity savedAttempt(AuctionEntity auction, String studentId, String key) {
        return attempts.saveAndFlush(AuctionBidAttemptEntity.pending(ORG, auction.getId(), studentId, BigDecimal.TEN,
                key, "c".repeat(64)));
    }
}
