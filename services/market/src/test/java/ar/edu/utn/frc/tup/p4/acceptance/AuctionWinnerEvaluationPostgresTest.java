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
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.AuctionTieBreakRule;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerEvaluationMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerEvaluationWriter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * Winner evaluation on PostgreSQL 16 with the real {@code auctions.version}
 * lock, the resolution primary key and the ledger row lock (Task-8418): two
 * concurrent evaluations leave one result, a tie is drawn once, a cancellation
 * committed in between wins, and an evaluation writes only the auction, its
 * resolution and its settlement steps, never an outbox row.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Task-8418: winner evaluation races and invariants on PostgreSQL")
class AuctionWinnerEvaluationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String COURSE_ID = "T8418_PG";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusSeconds(15);

    @MockitoBean private Clock clock;
    @MockitoBean private AuctionTieBreakRule tieBreak;

    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionWinnerEvaluationService evaluation;
    @Autowired private AuctionWinnerEvaluationWriter writer;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MeterRegistry registry;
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

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(tieBreak.name()).thenReturn("SERVER_DIE_DEC_014");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("update auctions set winner_bid_id = null where course_id = ?", COURSE_ID);
        jdbc.update("delete from auction_settlement_steps where auction_id in "
                + "(select id from auctions where course_id = ?)", COURSE_ID);
        jdbc.update("delete from auction_winner_candidates where auction_id in "
                + "(select id from auctions where course_id = ?)", COURSE_ID);
        jdbc.update("delete from auction_winner_resolutions where auction_id in "
                + "(select id from auctions where course_id = ?)", COURSE_ID);
        jdbc.update("delete from auction_bids where course_id = ?", COURSE_ID);
        jdbc.update("delete from auctions where course_id = ?", COURSE_ID);
    }

    @Test
    @DisplayName("Two transactions that both loaded the row: one evaluates, the other loses the version lock")
    void twoTransactions_should_evaluateOnce_when_bothLoadedTheRowBeforeEitherWrote() throws Exception {
        AuctionEntity auction = closedWithBids();
        CyclicBarrier bothLoaded = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> race(tx, auction, bothLoaded));
        CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> race(tx, auction, bothLoaded));
        List<Object> results = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));

        assertThat(results).filteredOn(AuctionWinnerEvaluationWriter.Outcome.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(OptimisticLockingFailureException.class::isInstance).hasSize(1);
        assertEvaluatedOnce(auction);
    }

    @Test
    @DisplayName("Two concurrent sweeps, as from two instances, leave one result and neither fails")
    void twoSweeps_should_leaveOneResult_withoutFailing() throws Exception {
        AuctionEntity auction = closedWithBids();
        double failedBefore = processed("FAILED");
        double evaluatedBefore = processed("EVALUATED");
        double conflictBefore = processed("CONFLICT");

        CompletableFuture<Void> first = CompletableFuture.runAsync(evaluation::evaluateWinners);
        CompletableFuture<Void> second = CompletableFuture.runAsync(evaluation::evaluateWinners);
        CompletableFuture.allOf(first, second).get(30, TimeUnit.SECONDS);

        // The service swallows RuntimeException and counts it FAILED, so the end state alone would hide
        // a deadlock or unique violation: the loser may only lose the version lock (CONFLICT) or skip.
        assertThat(processed("FAILED") - failedBefore).isZero();
        assertThat(processed("EVALUATED") - evaluatedBefore).isEqualTo(1.0);
        assertThat(processed("CONFLICT") - conflictBefore).isBetween(0.0, 1.0);
        assertEvaluatedOnce(auction);
    }

    @Test
    @DisplayName("A single top bid wins; every other confirmed bid is registered as a loser, nothing else")
    void singleTopBid_should_beStored_and_everyOtherConfirmedBidRegisteredAsLoser() {
        AuctionEntity auction = expired();
        Long winner = bid(auction, "s1", "80.00", AuctionBidStatus.WINNING);
        Long outbid = bid(auction, "s2", "50.00", AuctionBidStatus.OUTBID);
        Long active = bid(auction, "s3", "30.00", AuctionBidStatus.ACTIVE);
        bid(auction, "s4", "200.00", AuctionBidStatus.RELEASED);
        bid(auction, "s5", "300.00", AuctionBidStatus.REJECTED);
        bid(auction, "s6", "400.00", AuctionBidStatus.HOLD_REQUESTED);
        closure.closeExpiredAuctions();
        double evaluatedBefore = processed("EVALUATED");

        evaluation.evaluateWinners();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(stored.getWinnerBidId()).isEqualTo(winner);
        assertThat(stored.getFinalAmount()).isEqualByComparingTo("80.00");
        assertThat(jdbc.queryForList("select step_type, bid_id from auction_settlement_steps "
                + "where auction_id = ? order by step_type, bid_id", auction.getId()))
                .extracting(row -> row.get("step_type") + ":" + row.get("bid_id"))
                .containsExactlyInAnyOrder("ITEM_CREDIT:" + winner, "LEDGER_CONFIRM:" + winner,
                        "LOSER_RELEASE:" + outbid, "LOSER_RELEASE:" + active);
        assertThat(jdbc.queryForObject("select settlement_registered_at is not null from "
                + "auction_winner_resolutions where auction_id = ?", Boolean.class, auction.getId())).isTrue();
        assertThat(jdbc.queryForList("select status from auction_bids where auction_id = ? order by id",
                String.class, auction.getId())).containsExactly("WINNING", "OUTBID", "ACTIVE", "RELEASED",
                "REJECTED", "HOLD_REQUESTED");
        assertThat(processed("EVALUATED")).isEqualTo(evaluatedBefore + 1);
    }

    @Test
    @DisplayName("Rerunning the sweep never changes the winner, the steps nor the version")
    void rerun_should_changeNothing() {
        AuctionEntity auction = closedWithBids();
        evaluation.evaluateWinners();
        AuctionEntity afterFirst = auctions.findById(auction.getId()).orElseThrow();

        evaluation.evaluateWinners();
        evaluation.evaluateWinners();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getWinnerBidId()).isEqualTo(afterFirst.getWinnerBidId());
        assertThat(stored.getVersion()).isEqualTo(afterFirst.getVersion());
        assertThat(count("auction_winner_resolutions", auction.getId())).isEqualTo(1);
        assertThat(count("auction_settlement_steps", auction.getId())).isEqualTo(4);
    }

    @Test
    @DisplayName("A tie is drawn once even when a later evaluation would draw another face")
    void tie_should_beDrawnOnce_acrossSweeps() {
        AuctionEntity auction = expired();
        bid(auction, "s1", "90.00", AuctionBidStatus.ACTIVE);
        Long second = bid(auction, "s2", "90.00", AuctionBidStatus.ACTIVE);
        bid(auction, "s3", "10.00", AuctionBidStatus.OUTBID);
        when(tieBreak.draw(anyList())).thenReturn(1);
        closure.closeExpiredAuctions();

        evaluation.evaluateWinners();
        when(tieBreak.draw(anyList())).thenReturn(0);
        evaluation.evaluateWinners();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getWinnerBidId()).isEqualTo(second);
        assertThat(count("auction_winner_resolutions", auction.getId())).isEqualTo(1);
        assertThat(count("auction_settlement_steps", auction.getId())).isEqualTo(4);
        assertThat(stored.getVersion()).isEqualTo(2L);
    }

    @Test
    @DisplayName("A cancellation committed after the sweep read the row wins: the auction stays untouched")
    void cancellation_should_win_when_itCommittedAfterTheSweepReadTheRow() {
        AuctionEntity auction = closedWithBids();
        jdbc.update("update auctions set status = 'CANCELLED', version = version + 1 where id = ?", auction.getId());

        AuctionWinnerEvaluationWriter.Outcome outcome = writer.evaluate(ORG_A, auction.getId(), auction.getVersion() + 1);
        evaluation.evaluateWinners();

        assertThat(outcome).isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);
        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(stored.getWinnerBidId()).isNull();
        assertThat(count("auction_winner_resolutions", auction.getId())).isZero();
        assertThat(count("auction_settlement_steps", auction.getId())).isZero();
    }

    @Test
    @DisplayName("An evaluation writes only the auction, its resolution and its steps: no outbox, no bid change")
    void evaluation_should_writeNoOtherTable() {
        AuctionEntity auction = closedWithBids();
        Map<String, Long> before = rowCounts();
        List<String> bidStatuses = jdbc.queryForList(
                "select status from auction_bids where auction_id = ? order by id", String.class, auction.getId());

        evaluation.evaluateWinners();

        Map<String, Long> after = rowCounts();
        Map<String, Long> changed = new LinkedHashMap<>();
        after.forEach((table, rows) -> {
            if (!rows.equals(before.get(table))) {
                changed.put(table, rows - before.get(table));
            }
        });
        assertThat(changed).containsOnlyKeys("auction_winner_resolutions", "auction_winner_candidates",
                "auction_settlement_steps");
        assertThat(changed).containsEntry("auction_winner_resolutions", 1L)
                .containsEntry("auction_winner_candidates", 1L).containsEntry("auction_settlement_steps", 4L);
        assertThat(jdbc.queryForList("select status from auction_bids where auction_id = ? order by id",
                String.class, auction.getId())).isEqualTo(bidStatuses);
    }

    private Object race(TransactionTemplate tx, AuctionEntity auction, CyclicBarrier bothLoaded) {
        try {
            return tx.execute(status -> {
                auctions.findById(auction.getId()).orElseThrow();
                await(bothLoaded);
                return writer.evaluate(ORG_A, auction.getId(), auction.getVersion());
            });
        } catch (OptimisticLockingFailureException lost) {
            return lost;
        }
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void assertEvaluatedOnce(AuctionEntity closed) {
        AuctionEntity stored = auctions.findById(closed.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(stored.getWinnerBidId()).isNotNull();
        assertThat(stored.getFinalAmount()).isEqualByComparingTo("80.00");
        assertThat(stored.getVersion()).isEqualTo(closed.getVersion() + 1);
        assertThat(count("auction_winner_resolutions", closed.getId())).isEqualTo(1);
        assertThat(count("auction_settlement_steps", closed.getId())).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from auction_settlement_steps where auction_id = ? "
                + "and step_type = 'LOSER_RELEASE'", Long.class, closed.getId())).isEqualTo(2L);
    }

    private double processed(String outcome) {
        return registry.get(AuctionWinnerEvaluationMetrics.PROCESSED_METRIC)
                .tag(AuctionWinnerEvaluationMetrics.OUTCOME_TAG, outcome).counter().count();
    }

    private long count(String table, UUID auctionId) {
        return jdbc.queryForObject("select count(*) from " + table + " where auction_id = ?", Long.class,
                auctionId);
    }

    private Map<String, Long> rowCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String table : jdbc.queryForList("""
                select table_name from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE' order by table_name
                """, String.class)) {
            counts.put(table, jdbc.queryForObject("select count(*) from \"" + table + "\"", Long.class));
        }
        return counts;
    }

    /** An expired auction with one top bid and two lower confirmed ones, already closed. */
    private AuctionEntity closedWithBids() {
        AuctionEntity auction = expired();
        bid(auction, "s1", "80.00", AuctionBidStatus.WINNING);
        bid(auction, "s2", "50.00", AuctionBidStatus.OUTBID);
        bid(auction, "s3", "30.00", AuctionBidStatus.ACTIVE);
        bid(auction, "s4", "500.00", AuctionBidStatus.RELEASED);
        closure.closeExpiredAuctions();
        return auctions.findById(auction.getId()).orElseThrow();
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
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(60);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8418-pg-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(END.minusMinutes(60));
        auction.setEndsAt(END);
        return auctions.saveAndFlush(auction);
    }
}
