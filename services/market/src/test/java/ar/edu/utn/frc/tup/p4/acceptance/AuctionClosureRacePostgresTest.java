package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionClosureWriter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Closing races on PostgreSQL 16 and the real {@code auctions.version} lock
 * (Task-8417): two instances closing the same auction change it once, a
 * professor's cancellation that came first wins over the closing, and a
 * closing records one final notice without emitting an Accounting command.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Task-8417: closing races and invariants on PostgreSQL")
class AuctionClosureRacePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String COURSE_ID = "T8417_RACE";
    private static final String TEMPLATE_ID = "t8417-race-shield";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusSeconds(15);

    @MockitoBean private Clock clock;

    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionClosureWriter writer;
    @Autowired private AuctionRepository auctions;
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

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from auctions where course_id = ?", COURSE_ID);
    }

    @Test
    @DisplayName("Two transactions that both loaded the row: one closes, the other gets the optimistic lock failure")
    void twoTransactions_should_closeOnce_when_bothLoadedTheOpenRowBeforeEitherWrote() throws Exception {
        AuctionEntity expired = expired();
        CyclicBarrier bothLoaded = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> race(tx, expired, bothLoaded));
        CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> race(tx, expired, bothLoaded));
        List<Object> results = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));

        assertThat(results).filteredOn(AuctionClosureWriter.Closure.class::isInstance).hasSize(1)
                .first().extracting("outcome").isEqualTo(AuctionClosureWriter.Outcome.DESERTED);
        assertThat(results).filteredOn(OptimisticLockingFailureException.class::isInstance).hasSize(1);
        assertClosedOnce(expired);
    }

    @Test
    @DisplayName("Two concurrent sweeps, as from two instances, change the auction once and neither fails")
    void twoSweeps_should_closeOnce_withoutFailing() throws Exception {
        AuctionEntity expired = expired();

        CompletableFuture<Void> first = CompletableFuture.runAsync(closure::closeExpiredAuctions);
        CompletableFuture<Void> second = CompletableFuture.runAsync(closure::closeExpiredAuctions);
        CompletableFuture.allOf(first, second).get(30, TimeUnit.SECONDS);

        assertClosedOnce(expired);
    }

    @Test
    @DisplayName("A cancellation committed first wins: the sweep leaves the auction cancelled")
    void sweep_should_leaveTheAuctionCancelled_when_theCancellationCommittedFirst() {
        AuctionEntity expired = expired();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> cancel(expired.getId()));

        closure.closeExpiredAuctions();

        assertCancelled(expired);
    }

    @Test
    @DisplayName("A sweep blocked behind an uncommitted cancellation loses on the version lock and does not fail")
    void sweep_should_loseWithoutFailing_when_itsWriteBlocksBehindAnUncommittedCancellation() throws Exception {
        AuctionEntity expired = expired();
        CountDownLatch cancelFlushed = new CountDownLatch(1);
        CountDownLatch releaseCancel = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CompletableFuture<Void> cancellation = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            cancel(expired.getId());
            cancelFlushed.countDown();
            await(releaseCancel);
        }));
        assertThat(cancelFlushed.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> sweep = CompletableFuture.runAsync(closure::closeExpiredAuctions);
        waitForALockWaiter();
        releaseCancel.countDown();

        cancellation.get(30, TimeUnit.SECONDS);
        sweep.get(30, TimeUnit.SECONDS);
        assertCancelled(expired);
    }

    @Test
    @DisplayName("A deserted closing writes one final notice and no Accounting command")
    void closing_should_writeOnlyTheAuctionAndFinalNotice() {
        AuctionEntity expired = expired();
        Map<String, Long> before = rowCounts();

        closure.closeExpiredAuctions();

        assertClosedOnce(expired);
        before.compute("auction_notices", (table, count) -> count + 1);
        before.compute("outbox_events", (table, count) -> count + 1);
        assertThat(rowCounts()).isEqualTo(before);
        assertThat(jdbc.queryForObject("""
                select count(*) from outbox_events
                where aggregate_type = 'AUCTION_NOTICE' and event_type = 'AUCTION_CLOSED'
                  and payload::jsonb -> 'payload' ->> 'auction_id' = ?
                """, Long.class, expired.getId().toString())).isEqualTo(1L);
        closure.closeExpiredAuctions();
        assertThat(rowCounts()).isEqualTo(before);
    }

    private Object race(TransactionTemplate tx, AuctionEntity expired, CyclicBarrier bothLoaded) {
        try {
            return tx.execute(status -> {
                auctions.findById(expired.getId()).orElseThrow();
                await(bothLoaded);
                return writer.close(expired.getId(), expired.getVersion());
            });
        } catch (OptimisticLockingFailureException lost) {
            return lost;
        }
    }

    private void cancel(UUID id) {
        AuctionEntity auction = auctions.findById(id).orElseThrow();
        auction.transitionTo(AuctionStatus.CANCELLED);
        auctions.saveAndFlush(auction);
    }

    private void waitForALockWaiter() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            Integer waiting = jdbc.queryForObject(
                    "select count(*) from pg_stat_activity where wait_event_type = 'Lock'", Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("The sweep never blocked behind the uncommitted cancellation");
    }

    private static void await(Object gate) {
        try {
            if (gate instanceof CyclicBarrier barrier) {
                barrier.await(10, TimeUnit.SECONDS);
            } else {
                assertThat(((CountDownLatch) gate).await(20, TimeUnit.SECONDS)).isTrue();
            }
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void assertClosedOnce(AuctionEntity original) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(stored.getVersion()).isEqualTo(original.getVersion() + 1);
        assertThat(stored.getClosedAt()).isEqualTo(NOW);
        assertThat(stored.getEndsAt()).isEqualTo(END);
        assertThat(stored.getItemSnapshot()).isEqualTo(original.getItemSnapshot());
    }

    private void assertCancelled(AuctionEntity original) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(stored.getVersion()).isEqualTo(original.getVersion() + 1);
        assertThat(stored.getClosedAt()).isNull();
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

    private AuctionEntity expired() {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId(COURSE_ID);
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(60);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE_ID)
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(END.minusMinutes(60));
        auction.setEndsAt(END);
        return auctions.saveAndFlush(auction);
    }
}
