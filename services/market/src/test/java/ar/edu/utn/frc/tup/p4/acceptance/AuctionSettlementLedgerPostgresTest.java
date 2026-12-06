package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * US #8397 Task #12132 settlement ledger on PostgreSQL 16: registration of
 * the whole step set is atomic and serialized per auction from the stored
 * winner resolution, the closing guard needs that registration, a late
 * rejection never reopens a confirmed step, and progress on one step leaves
 * the others untouched.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Auction settlement ledger on PostgreSQL")
class AuctionSettlementLedgerPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    @DisplayName("Concurrent registrations of one auction run one after the other and keep one step set")
    void concurrentRegistrations_should_keepOneStepSet() throws Exception {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        Long loser = bid(auction, "student-b");
        resolve(auction, winner);
        CyclicBarrier bothStarted = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Supplier<List<Long>> register = () -> tx.execute(status -> {
            await(bothStarted);
            return ledger.registerSettlement(ORG_A, auction.getId(), List.of(loser)).stream()
                    .map(AuctionSettlementStepEntity::getId).toList();
        });

        CompletableFuture<List<Long>> first = CompletableFuture.supplyAsync(register);
        CompletableFuture<List<Long>> second = CompletableFuture.supplyAsync(register);

        assertThat(first.get(30, TimeUnit.SECONDS)).hasSize(3).isEqualTo(second.get(30, TimeUnit.SECONDS));
        assertThat(rows(auction.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("Two registrations that preloaded the resolution: the second returns the stored set")
    void registrations_should_returnTheStoredSet_when_bothPreloadedTheResolution() throws Exception {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        Long loser = bid(auction, "student-b");
        resolve(auction, winner);
        CyclicBarrier bothPreloaded = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Supplier<List<Long>> register = () -> tx.execute(status -> {
            resolutions.findById(auction.getId()).orElseThrow();
            await(bothPreloaded);
            return ledger.registerSettlement(ORG_A, auction.getId(), List.of(loser)).stream()
                    .map(AuctionSettlementStepEntity::getId).toList();
        });

        CompletableFuture<List<Long>> first = CompletableFuture.supplyAsync(register);
        CompletableFuture<List<Long>> second = CompletableFuture.supplyAsync(register);

        assertThat(first.get(30, TimeUnit.SECONDS)).hasSize(3).isEqualTo(second.get(30, TimeUnit.SECONDS));
        assertThat(rows(auction.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("Concurrent registrations with opposite roles: the second sees the first set and is rejected")
    void concurrentRegistrations_withDifferentLosers_should_rejectTheSecond() throws Exception {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        Long loserB = bid(auction, "student-b");
        Long loserC = bid(auction, "student-c");
        resolve(auction, winner);
        CyclicBarrier bothStarted = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> attempt(tx, bothStarted,
                auction.getId(), List.of(loserB)));
        CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> attempt(tx, bothStarted,
                auction.getId(), List.of(loserC)));

        List<Object> results = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));

        assertThat(results).filteredOn(IllegalStateException.class::isInstance).hasSize(1);
        assertThat(rows(auction.getId())).isEqualTo(3);
        assertThatThrownBy(() -> ledger.registerSettlement(ORG_A, auction.getId(), List.of(winner)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A winner step for a bid other than the resolved winner is rejected by the schema")
    void winnerStep_should_beRejected_when_itNamesABidOtherThanTheResolvedWinner() {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        Long other = bid(auction, "student-b");
        resolve(auction, winner);
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(), AuctionSettlementStepType.ITEM_CREDIT,
                winner, null, LocalDateTime.now()));

        assertThatThrownBy(() -> steps.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LEDGER_CONFIRM, other, null, LocalDateTime.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("A crash during registration leaves nothing registered, and the guard stays closed")
    void crashDuringRegistration_should_leaveNoPartialStepSet() {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        Long loser = bid(auction, "student-b");
        resolve(auction, winner);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            ledger.registerSettlement(ORG_A, auction.getId(), List.of(loser));
            throw new IllegalStateException("crash after the inserts");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(rows(auction.getId())).isZero();
        assertThat(resolutions.findById(auction.getId()).orElseThrow().getSettlementRegisteredAt()).isNull();
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
        assertThat(ledger.registerSettlement(ORG_A, auction.getId(), List.of(loser))).hasSize(3);
    }

    @Test
    @DisplayName("Confirmed steps without a completed registration never open the closing guard")
    void allResolved_should_stayFalse_when_stepsWereNeverRegisteredAsAWholeSet() {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
        resolve(auction, winner);
        AuctionSettlementStepEntity credit = steps.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner, null, LocalDateTime.now()));
        confirm(credit.getId());

        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
    }

    @Test
    @DisplayName("The guard opens only once the winner steps and every loser release are confirmed")
    void allResolved_should_requireEveryRegisteredStepConfirmed() {
        AuctionEntity auction = auction();
        Long winner = bid(auction, "student-a");
        resolve(auction, winner);
        List<AuctionSettlementStepEntity> set = ledger.registerSettlement(ORG_A, auction.getId(),
                List.of(bid(auction, "student-b"), bid(auction, "student-c")));

        set.stream().filter(step -> !step.getStepType().isPerLosingBid()).forEach(step -> confirm(step.getId()));
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
        confirm(set.get(2).getId());
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
        confirm(set.get(3).getId());
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isTrue();
    }

    @Test
    @DisplayName("A late rejection racing the confirmation loses on the version and never reopens the step")
    void lateRejection_should_neverReopenAConfirmedStep() throws Exception {
        AuctionEntity auction = auction();
        resolve(auction, bid(auction, "student-a"));
        AuctionSettlementStepEntity step = ledger.registerSettlement(ORG_A, auction.getId(), List.of()).get(1);
        ledger.recordAttempt(ORG_A, step.getId(), UUID.randomUUID(), null);
        CyclicBarrier bothLoaded = new CyclicBarrier(2);
        CyclicBarrier confirmedFirst = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        CompletableFuture<Boolean> confirm = CompletableFuture.supplyAsync(() -> tx.execute(status -> {
            steps.findById(step.getId()).orElseThrow();
            await(bothLoaded);
            return ledger.markConfirmed(ORG_A, step.getId(), UUID.randomUUID());
        })).whenComplete((result, error) -> await(confirmedFirst));
        CompletableFuture<Object> reject = CompletableFuture.supplyAsync(() -> {
            try {
                return tx.execute(status -> {
                    steps.findById(step.getId()).orElseThrow();
                    await(bothLoaded);
                    await(confirmedFirst);
                    return ledger.markFailed(ORG_A, step.getId(), "HOLD_REJECTED", UUID.randomUUID(), null);
                });
            } catch (OptimisticLockingFailureException lost) {
                return lost;
            }
        });

        assertThat(confirm.get(30, TimeUnit.SECONDS)).isTrue();
        assertThat(reject.get(30, TimeUnit.SECONDS)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(ledger.markFailed(ORG_A, step.getId(), "HOLD_REJECTED", UUID.randomUUID(), null)).isFalse();
        AuctionSettlementStepEntity stored = steps.findById(step.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(stored.getLastError()).isNull();
    }

    @Test
    @DisplayName("Recording an attempt or an error on one step leaves the other steps byte-identical")
    void progressOnOneStep_should_leaveTheOtherStepsUntouched() {
        AuctionEntity auction = auction();
        resolve(auction, bid(auction, "student-a"));
        List<AuctionSettlementStepEntity> set = ledger.registerSettlement(ORG_A, auction.getId(),
                List.of(bid(auction, "student-b")));
        AuctionSettlementStepEntity credit = set.getFirst();
        List<Map<String, Object>> othersBefore = others(auction.getId(), credit.getId());

        ledger.recordAttempt(ORG_A, credit.getId(), UUID.randomUUID(), null);
        ledger.markFailed(ORG_A, credit.getId(), "ITEM_CREDIT_FAILED", UUID.randomUUID(), null);

        assertThat(others(auction.getId(), credit.getId())).isEqualTo(othersBefore);
        assertThat(ledger.findUnresolved(ORG_A, auction.getId())).hasSize(3);
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
    }

    private Object attempt(TransactionTemplate tx, CyclicBarrier barrier, UUID auctionId, List<Long> losers) {
        try {
            return tx.execute(status -> {
                await(barrier);
                return ledger.registerSettlement(ORG_A, auctionId, losers);
            });
        } catch (IllegalStateException rejected) {
            return rejected;
        }
    }

    private void confirm(Long stepId) {
        ledger.recordAttempt(ORG_A, stepId, UUID.randomUUID(), null);
        ledger.markConfirmed(ORG_A, stepId, UUID.randomUUID());
    }

    private void resolve(AuctionEntity auction, Long winner) {
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), winner, BigDecimal.TEN,
                LocalDateTime.now()));
    }

    private List<Map<String, Object>> others(UUID auctionId, Long excluded) {
        return jdbc.queryForList("select * from auction_settlement_steps where auction_id = ? and id <> ? order by id",
                auctionId, excluded);
    }

    private Integer rows(UUID auctionId) {
        return jdbc.queryForObject("select count(*) from auction_settlement_steps where auction_id = ?",
                Integer.class, auctionId);
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Long bid(AuctionEntity auction, String studentId) {
        return bids.saveAndFlush(AuctionBidEntity.place(auction, studentId, BigDecimal.TEN)).getId();
    }

    private AuctionEntity auction() {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId("T12132_LEDGER");
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        return auctions.saveAndFlush(auction);
    }
}
