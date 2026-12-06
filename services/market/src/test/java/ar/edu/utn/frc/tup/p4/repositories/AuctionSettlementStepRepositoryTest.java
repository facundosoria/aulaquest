package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract of the settlement steps, shared by H2 and the Flyway
 * PostgreSQL subclass (US #8397, Task #12132).
 */
@DataJpaTest
@DisplayName("Auction settlement step persistence")
public class AuctionSettlementStepRepositoryTest {

    /** Fixed reference moment. */
    protected static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 21, 12, 0);

    @Autowired
    private AuctionSettlementStepRepository repository;

    @Autowired
    private AuctionBidRepository bids;

    @Autowired
    private AuctionRepository auctions;

    @Autowired
    private AuctionWinnerResolutionRepository resolutions;

    @Autowired
    private EntityManager entityManager;

    @Test
    void save_should_reloadEveryField_and_bumpTheVersionOnEachChange() {
        AuctionEntity auction = draft();
        Long bid = winner(auction, "student-a");
        UUID command = UUID.randomUUID();
        UUID answer = UUID.randomUUID();
        AuctionSettlementStepEntity step = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LEDGER_CONFIRM, bid, "hold-a", NOW));
        step.recordAttempt(command, NOW.plusMinutes(2), NOW.plusSeconds(1));
        repository.saveAndFlush(step);
        step.markConfirmed(answer, NOW.plusMinutes(1));
        repository.saveAndFlush(step);
        entityManager.clear();

        AuctionSettlementStepEntity loaded = repository.findById(step.getId()).orElseThrow();

        assertThat(loaded.getId()).isPositive();
        assertThat(loaded.getAuctionId()).isEqualTo(auction.getId());
        assertThat(loaded.getBidId()).isEqualTo(bid);
        assertThat(loaded.getStepType()).isEqualTo(AuctionSettlementStepType.LEDGER_CONFIRM);
        assertThat(loaded.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(loaded.getAttempts()).isEqualTo(1);
        assertThat(loaded.getHoldId()).isEqualTo("hold-a");
        assertThat(loaded.getCommandEventId()).isEqualTo(command);
        assertThat(loaded.getAnswerEventId()).isEqualTo(answer);
        assertThat(loaded.getConfirmedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(loaded.getNextAttemptAt()).isNull();
        assertThat(loaded.getCreatedAt()).isEqualTo(NOW);
        assertThat(loaded.getUpdatedAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(loaded.getVersion()).isEqualTo(2L);
    }

    @Test
    void save_should_rejectASecondReleaseOfTheSameBid() {
        AuctionEntity auction = draft();
        Long loser = bid(auction, "student-b");
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loser, null, NOW));

        assertThatThrownBy(() -> repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loser, null, NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void save_should_allowOneReleasePerLosingBid() {
        AuctionEntity auction = draft();
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-b"), null, NOW));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-c"), null, NOW));

        assertThat(repository.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId())).hasSize(2);
    }

    @Test
    void findDue_should_returnUnresolvedStepsDueByNow_inDueOrder() {
        AuctionEntity auction = draft();
        AuctionSettlementStepEntity later = step(auction, "student-a", NOW.minusMinutes(1));
        AuctionSettlementStepEntity sooner = step(auction, "student-b", NOW.minusMinutes(5));
        AuctionSettlementStepEntity atNow = step(auction, "student-c", NOW);
        step(auction, "student-d", NOW.plusSeconds(1));
        AuctionSettlementStepEntity confirmed = step(auction, "student-e", NOW.minusMinutes(9));
        confirmed.markConfirmed(UUID.randomUUID(), NOW);
        AuctionSettlementStepEntity noRetry = step(auction, "student-f", NOW.minusMinutes(9));
        noRetry.markFailed("REJECTED", null, null, NOW);
        repository.saveAllAndFlush(List.of(confirmed, noRetry));

        assertThat(repository.findDue(AuctionSettlementStepStatus.CONFIRMED, NOW, Limit.of(10)))
                .extracting(AuctionSettlementStepEntity::getId)
                .containsExactly(sooner.getId(), later.getId(), atNow.getId());
        assertThat(repository.findDue(AuctionSettlementStepStatus.CONFIRMED, NOW, Limit.of(1)))
                .extracting(AuctionSettlementStepEntity::getId).containsExactly(sooner.getId());
    }

    @Test
    void findPendingOlderThan_should_returnUnresolvedStepsRegisteredBeforeTheCutoff() {
        AuctionEntity auction = draft();
        AuctionSettlementStepEntity old = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-a"), null,
                NOW.minusHours(2)));
        AuctionSettlementStepEntity oldConfirmed = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-b"), null,
                NOW.minusHours(3)));
        oldConfirmed.recordAttempt(UUID.randomUUID(), null, NOW);
        oldConfirmed.markConfirmed(UUID.randomUUID(), NOW);
        repository.saveAndFlush(oldConfirmed);
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-c"), null, NOW));

        assertThat(repository.findPendingOlderThan(AuctionSettlementStepStatus.CONFIRMED, NOW.minusHours(1),
                Limit.of(10))).extracting(AuctionSettlementStepEntity::getId).containsExactly(old.getId());
    }

    @Test
    void unresolvedQueries_should_countAndAgeByType_and_ignoreConfirmedSteps() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "student-a");
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, null, NOW.minusMinutes(3)));
        AuctionSettlementStepEntity ledger = AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LEDGER_CONFIRM, winner, null, NOW.minusMinutes(9));
        ledger.recordAttempt(UUID.randomUUID(), null, NOW);
        ledger.markConfirmed(UUID.randomUUID(), NOW);
        repository.saveAndFlush(ledger);
        AuctionSettlementStepStatus confirmed = AuctionSettlementStepStatus.CONFIRMED;

        assertThat(repository.findOldestUnresolvedCreatedAt(AuctionSettlementStepType.ITEM_CREDIT, confirmed))
                .isEqualTo(NOW.minusMinutes(3));
        assertThat(repository.findOldestUnresolvedCreatedAt(AuctionSettlementStepType.LEDGER_CONFIRM, confirmed))
                .isNull();
        assertThat(repository.existsUnsettled(ORG_A, auction.getId(), EnumSet.allOf(AuctionSettlementStepType.class),
                confirmed)).isTrue();
        assertThat(repository.findByOrganizationIdAndAuctionIdAndStatusNotOrderByIdAsc(ORG_A, auction.getId(), confirmed))
                .extracting(AuctionSettlementStepEntity::getStepType)
                .containsExactly(AuctionSettlementStepType.ITEM_CREDIT);
    }

    @Test
    void findDueAfterByStatuses_should_continueAfterTheKeyWithinTheBound() {
        AuctionEntity auction = draft();
        AuctionSettlementStepEntity first = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-a"), "h",
                NOW.minusMinutes(10)));
        AuctionSettlementStepEntity second = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-b"), "h",
                NOW.minusMinutes(5)));
        AuctionSettlementStepEntity afterBound = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-c"), "h",
                NOW.plusMinutes(1)));

        assertThat(repository.findDueAfterByStatuses(Set.of(AuctionSettlementStepType.LOSER_RELEASE),
                List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.FAILED), NOW,
                first.getNextAttemptAt(), first.getId(), Limit.of(10)))
                .extracting(AuctionSettlementStepEntity::getId)
                .containsExactly(second.getId())
                .doesNotContain(first.getId(), afterBound.getId());
    }

    @Test
    void findDueByStatuses_should_returnOnlyDueStepsOfTheTypeInThoseStatuses() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "student-w");
        AuctionSettlementStepEntity pending = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-a"), "h", NOW));
        AuctionSettlementStepEntity retryable = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-b"), "h",
                NOW.minusHours(1)));
        retryable.markFailed("REJECTED", null, NOW.minusMinutes(1), NOW);
        AuctionSettlementStepEntity noRetry = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-c"), "h",
                NOW.minusHours(1)));
        noRetry.markFailed("REJECTED", null, null, NOW);
        AuctionSettlementStepEntity future = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-d"), "h",
                NOW.plusMinutes(5)));
        AuctionSettlementStepEntity inFlight = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-e"), "h",
                NOW.minusHours(1)));
        inFlight.recordAttempt(UUID.randomUUID(), NOW.minusMinutes(1), NOW);
        repository.saveAllAndFlush(List.of(retryable, noRetry, inFlight));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, "h", NOW.minusHours(2)));

        assertThat(repository.findDueByStatuses(Set.of(AuctionSettlementStepType.LOSER_RELEASE),
                List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.FAILED), NOW,
                Limit.of(10)))
                .extracting(AuctionSettlementStepEntity::getId)
                .containsExactly(retryable.getId(), pending.getId())
                .doesNotContain(noRetry.getId(), future.getId(), inFlight.getId());
    }

    @Test
    void findByOrganizationIdAndStepTypeAndBidId_should_returnTheStepOfThatBidAndType() {
        AuctionEntity auction = draft();
        Long loser = bid(auction, "student-a");
        AuctionSettlementStepEntity release = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, loser, "h", NOW));

        assertThat(repository.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, loser))
                .map(AuctionSettlementStepEntity::getId).contains(release.getId());
        assertThat(repository.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.ITEM_CREDIT, loser))
                .isEmpty();
        assertThat(repository.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_B,
                AuctionSettlementStepType.LOSER_RELEASE, loser)).isEmpty();
        assertThat(repository.findBidIdByOrganizationIdAndId(ORG_A, release.getId())).contains(loser);
        assertThat(repository.findBidIdByOrganizationIdAndId(TestOrganizations.ORG_B, release.getId())).isEmpty();
    }

    @Test
    void operationMetrics_should_ignoreCancelledWinnerSteps_butStillAlertUnresolvedReleases() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "cancelled-winner");
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LEDGER_CONFIRM, winner, "hold-w", NOW.minusMinutes(20)));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, "hold-w", NOW.minusMinutes(20)));
        AuctionSettlementStepEntity release = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "cancelled-loser"),
                "hold-l", NOW.minusMinutes(20)));
        auction.setStatus(AuctionStatus.CANCELLED);
        auctions.saveAndFlush(auction);
        var registry = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        new ar.edu.utn.frc.tup.p4.configs.AuctionSettlementMetrics(repository, registry,
                java.time.Clock.fixed(NOW.toInstant(java.time.ZoneOffset.UTC), java.time.ZoneOffset.UTC))
                .registerMetrics();

        for (AuctionSettlementStepType type : List.of(AuctionSettlementStepType.LEDGER_CONFIRM,
                AuctionSettlementStepType.ITEM_CREDIT)) {
            assertThat(registry.get("market.auctions.settlement.pending").tag("step_type", type.name())
                    .gauge().value()).isZero();
            assertThat(registry.get("market.auctions.settlement.oldest_pending_age_seconds")
                    .tag("step_type", type.name()).gauge().value()).isZero();
        }
        assertThat(registry.get("market.auctions.settlement.pending").tag("step_type", "LOSER_RELEASE")
                .gauge().value()).isEqualTo(1);
        release.recordAttempt(UUID.randomUUID(), null, NOW);
        release.markConfirmed(UUID.randomUUID(), NOW);
        repository.saveAndFlush(release);
        assertThat(registry.get("market.auctions.settlement.pending").tag("step_type", "LOSER_RELEASE")
                .gauge().value()).isZero();
    }

    @Test
    void save_should_allowOneChargePerLosingBid_besideTheWinnerSteps() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "student-w");
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, "hold-w", NOW));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LEDGER_CONFIRM, winner, "hold-w", NOW));
        Long loser = bid(auction, "student-b");
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_CHARGE, loser, "hold-b", NOW));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_CHARGE, bid(auction, "student-c"), "hold-c", NOW));
        // A cancellation registers a release beside the charge of the same bid.
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loser, "hold-b", NOW));

        assertThat(repository.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId()))
                .extracting(AuctionSettlementStepEntity::getStepType)
                .containsExactly(AuctionSettlementStepType.ITEM_CREDIT, AuctionSettlementStepType.LEDGER_CONFIRM,
                        AuctionSettlementStepType.LOSER_CHARGE, AuctionSettlementStepType.LOSER_CHARGE,
                        AuctionSettlementStepType.LOSER_RELEASE);
        assertThatThrownBy(() -> repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_CHARGE, loser, "hold-b", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void existsUnsettled_should_settleAFailedCharge_butNotAFailedRelease() {
        AuctionEntity auction = draft();
        EnumSet<AuctionSettlementStepType> every = EnumSet.allOf(AuctionSettlementStepType.class);
        Set<AuctionSettlementStepType> losers = AuctionSettlementStepType.perLosingBid();
        AuctionSettlementStepStatus confirmed = AuctionSettlementStepStatus.CONFIRMED;
        AuctionSettlementStepEntity charge = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_CHARGE, bid(auction, "student-a"), "h", NOW));

        assertThat(repository.existsUnsettled(ORG_A, auction.getId(), every, confirmed)).isTrue();
        charge.markFailed("RETRIES_EXHAUSTED: NO_ANSWER", null, null, NOW);
        repository.saveAndFlush(charge);
        assertThat(repository.existsUnsettled(ORG_A, auction.getId(), every, confirmed)).isFalse();
        assertThat(repository.existsUnsettled(ORG_A, auction.getId(), losers, confirmed)).isFalse();

        AuctionSettlementStepEntity release = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-b"), "h", NOW));
        release.markFailed("BID_HAS_NO_HOLD", null, null, NOW);
        repository.saveAndFlush(release);
        assertThat(repository.existsUnsettled(ORG_A, auction.getId(), losers, confirmed)).isTrue();
        assertThat(repository.existsUnsettled(ORG_A, auction.getId(),
                EnumSet.of(AuctionSettlementStepType.ITEM_CREDIT), confirmed)).isFalse();
        assertThat(repository.existsUnsettled(TestOrganizations.ORG_B, auction.getId(), every, confirmed)).isFalse();
    }

    @Test
    void operationMetrics_should_ignoreAFailedCharge_butAlertAPendingOne() {
        AuctionEntity auction = draft();
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_CHARGE, bid(auction, "pending-loser"), "hold-p", NOW.minusMinutes(20)));
        AuctionSettlementStepEntity failed = AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_CHARGE, bid(auction, "failed-loser"), "hold-f", NOW.minusMinutes(30));
        failed.markFailed("AUCTION_CANCELLED", null, null, NOW);
        repository.saveAndFlush(failed);
        AuctionSettlementStepStatus confirmed = AuctionSettlementStepStatus.CONFIRMED;

        assertThat(repository.countPendingForOperations(AuctionSettlementStepType.LOSER_CHARGE, confirmed))
                .isEqualTo(1);
        assertThat(repository.findOldestPendingForOperations(AuctionSettlementStepType.LOSER_CHARGE, confirmed))
                .isEqualTo(NOW.minusMinutes(20));
        auction.setStatus(AuctionStatus.CANCELLED);
        auctions.saveAndFlush(auction);
        assertThat(repository.countPendingForOperations(AuctionSettlementStepType.LOSER_CHARGE, confirmed))
                .isEqualTo(1);
    }

    @Test
    void findDueByStatuses_should_sweepReleasesAndChargesTogether() {
        AuctionEntity auction = draft();
        Long winner = winner(auction, "student-w");
        AuctionSettlementStepEntity release = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_RELEASE, bid(auction, "student-a"), "h",
                NOW.minusMinutes(2)));
        AuctionSettlementStepEntity charge = repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A,
                auction.getId(), AuctionSettlementStepType.LOSER_CHARGE, bid(auction, "student-b"), "h",
                NOW.minusMinutes(1)));
        repository.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, "h", NOW.minusHours(1)));

        assertThat(repository.findDueByStatuses(AuctionSettlementStepType.perLosingBid(),
                List.of(AuctionSettlementStepStatus.PENDING), NOW, Limit.of(10)))
                .extracting(AuctionSettlementStepEntity::getId)
                .containsExactly(release.getId(), charge.getId());
    }

    private AuctionSettlementStepEntity step(AuctionEntity auction, String studentId, LocalDateTime due) {
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, bid(auction, studentId), null, NOW.minusHours(1));
        step.recordAttempt(UUID.randomUUID(), due, NOW.minusHours(1));
        return repository.saveAndFlush(step);
    }

    /**
     * Creates the winning bid of the auction and its stored resolution.
     * @param auction persisted auction
     * @param studentId winning student
     * @return winning bid id
     */
    protected Long winner(AuctionEntity auction, String studentId) {
        Long bid = bid(auction, studentId);
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), bid, BigDecimal.TEN, NOW));
        return bid;
    }

    /**
     * Creates a bid of the auction.
     * @param auction persisted auction
     * @param studentId bidding student
     * @return bid id
     */
    protected Long bid(AuctionEntity auction, String studentId) {
        return bids.saveAndFlush(AuctionBidEntity.place(auction, studentId, BigDecimal.TEN)).getId();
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

    /**
     * Repository under test.
     * @return the repository
     */
    protected AuctionSettlementStepRepository repository() {
        return repository;
    }
}
