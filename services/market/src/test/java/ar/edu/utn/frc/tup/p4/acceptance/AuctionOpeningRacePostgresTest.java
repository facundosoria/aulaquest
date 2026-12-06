package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionOpeningWriter;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Verifier probes for US-8394 T03 on PostgreSQL 16: two independent
 * transactions that both loaded the SCHEDULED row race on the real
 * {@code auctions.version} lock, a sweep whose write blocks behind an
 * uncommitted opening loses without failing, an opening writes no other
 * table, and a non-opening tick leaves the row byte-identical.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-8394 T03 verifier: opening races and invariants on PostgreSQL")
class AuctionOpeningRacePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String COURSE_ID = "T8410_RACE";
    private static final String OTHER_COURSE_ID = "T8410_RACE_OTHER";
    private static final String TEMPLATE_ID = "t8410-race-shield";
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);
    private static final int DURATION = 120;

    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private AuctionOpeningService opening;
    @Autowired private AuctionOpeningWriter writer;
    @Autowired private AuctionRepository auctions;
    @Autowired private BaseTemplateRepository templates;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private Long templateKey;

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
        when(cohorts.findCohortEndDate(COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        when(cohorts.findCohortEndDate(OTHER_COURSE_ID)).thenReturn(Optional.of(COHORT_END));
        templateKey = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from auctions where course_id in (?, ?)", COURSE_ID, OTHER_COURSE_ID);
        templates.deleteById(templateKey);
    }

    @Test
    @DisplayName("Two transactions that both loaded the row: one opens, the other gets the optimistic lock failure")
    void twoTransactions_should_openOnce_when_bothLoadedTheScheduledRowBeforeEitherWrote() throws Exception {
        AuctionEntity due = scheduled(COURSE_ID, START);
        long version = due.getVersion();
        CyclicBarrier bothLoaded = new CyclicBarrier(2);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> race(tx, due.getId(), version,
                bothLoaded));
        CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> race(tx, due.getId(), version,
                bothLoaded));
        List<Object> results = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));

        assertThat(results).filteredOn(AuctionOpeningWriter.Outcome.OPENED::equals).hasSize(1);
        assertThat(results).filteredOn(OptimisticLockingFailureException.class::isInstance).hasSize(1);
        assertOpenedOnce(due);
    }

    @Test
    @DisplayName("A sweep blocked behind an uncommitted opening loses on the version lock and does not fail")
    void sweep_should_skipWithoutFailing_when_itsWriteBlocksBehindAnUncommittedOpening() throws Exception {
        AuctionEntity due = scheduled(COURSE_ID, START);
        CountDownLatch winnerFlushed = new CountDownLatch(1);
        CountDownLatch releaseWinner = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CompletableFuture<Object> winner = CompletableFuture.supplyAsync(() -> tx.execute(status -> {
            Object outcome = writer.open(due.getId(), due.getVersion(), CUTOFF);
            winnerFlushed.countDown();
            await(releaseWinner);
            return outcome;
        }));
        assertThat(winnerFlushed.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> sweep = CompletableFuture.runAsync(() -> opening.openDueAuctions());
        waitForALockWaiter();
        releaseWinner.countDown();

        assertThat(winner.get(30, TimeUnit.SECONDS)).isEqualTo(AuctionOpeningWriter.Outcome.OPENED);
        sweep.get(30, TimeUnit.SECONDS);
        assertOpenedOnce(due);
    }

    @Test
    @DisplayName("An opening writes the auction row and its pending notice only: no outbox, hold, bid or any other row")
    void opening_should_writeNoOtherTable() {
        AuctionEntity due = scheduled(COURSE_ID, START);
        Map<String, Long> before = rowCounts();

        opening.openDueAuctions();

        assertOpenedOnce(due);
        // The only other row is its pending AUCTION_OPENED notice, written with the opening (Task-11471).
        Map<String, Long> expected = new java.util.HashMap<>(before);
        expected.merge("auction_notices", 1L, Long::sum);
        assertThat(rowCounts()).isEqualTo(expected);
        assertThat(jdbc.queryForObject("select event_type from auction_notices where auction_id = ?",
                String.class, due.getId())).isEqualTo("AUCTION_OPENED");
    }

    @Test
    @DisplayName("Non-opening ticks leave the whole row identical, updated_at included")
    void nonOpeningTicks_should_leaveTheRowIdentical() {
        AuctionEntity due = scheduled(COURSE_ID, START);
        Map<String, Object> before = row(due.getId());

        doReturn(Optional.empty()).when(cohorts).findCohortEndDate(COURSE_ID);
        opening.openDueAuctions();
        doThrow(new IllegalStateException("boom")).when(cohorts).findCohortEndDate(COURSE_ID);
        opening.openDueAuctions();
        doReturn(Optional.of(LocalDate.of(2026, 10, 24))).when(cohorts).findCohortEndDate(COURSE_ID);
        opening.openDueAuctions();
        jdbc.update("update item_base_templates set active = false where id = ?", templateKey);
        doReturn(Optional.of(COHORT_END)).when(cohorts).findCohortEndDate(COURSE_ID);
        opening.openDueAuctions();

        assertThat(row(due.getId())).isEqualTo(before);
    }

    @Test
    @DisplayName("A generic failure on one course does not stop the opening of another course")
    void sweep_should_openTheOthers_when_oneCourseFailsWithAGenericException() {
        AuctionEntity failing = scheduled(COURSE_ID, START);
        AuctionEntity healthy = scheduled(OTHER_COURSE_ID, START.plusMinutes(1));
        Map<String, Object> failingBefore = row(failing.getId());
        doThrow(new IllegalStateException("boom")).when(cohorts).findCohortEndDate(COURSE_ID);

        opening.openDueAuctions();

        assertThat(row(failing.getId())).isEqualTo(failingBefore);
        assertOpenedOnce(healthy);
    }

    private Object race(TransactionTemplate tx, UUID id, long version, CyclicBarrier bothLoaded) {
        try {
            return tx.execute(status -> {
                auctions.findById(id).orElseThrow();
                await(bothLoaded);
                return writer.open(id, version, CUTOFF);
            });
        } catch (OptimisticLockingFailureException lost) {
            return lost;
        }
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
        throw new AssertionError("The sweep never blocked behind the uncommitted opening");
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

    private void assertOpenedOnce(AuctionEntity original) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.getVersion()).isEqualTo(original.getVersion() + 1);
        assertThat(stored.getStartsAt()).isEqualTo(NOW);
        assertThat(stored.getEndsAt()).isEqualTo(NOW.plusMinutes(DURATION));
        assertThat(stored.getItemSnapshot()).isEqualTo(original.getItemSnapshot());
        assertThat(stored.isSnapshotFrozen()).isTrue();
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap("select * from auctions where id = ?", id);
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

    private AuctionEntity scheduled(String courseId, LocalDateTime start) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(courseId);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(DURATION);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE_ID)
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.schedule(start);
        return auctions.saveAndFlush(auction);
    }
}
