package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * US #8397 Task #8418 winner settlement on PostgreSQL 16 with the Flyway
 * schema: the real table accepts every path of the settlement, concurrent
 * sweeps never request two charges, duplicated answers never deliver the prize
 * twice, and a failure after the outbox append rolls everything back. The
 * Accounting side is played by hand over the real outbox.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Winner settlement on PostgreSQL")
class AuctionWinnerSettlementPostgresTest {

    private static final String PRODUCER = "tema-08-accounting-service";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Replaces the mock transport client, whose loopback would answer on its own. */
    @MockitoBean private BankHoldClient bankHoldClient;
    /** Replaces the mock transport publisher, whose loopback would credit the item on its own. */
    @MockitoBean private OrderEventPublisher orderEventPublisher;
    @Autowired private OutboxBankHoldClient outboxBank;
    @Autowired private OutboxOrderEventPublisher outboxItems;
    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryWriter retryWriter;
    @Autowired private ar.edu.utn.frc.tup.p4.services.AuctionSettlementAdminService admin;
    @Autowired private ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService releases;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private AccountingItemCreditedEventHandler itemCredited;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;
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
    @DisplayName("The whole winner flow is accepted by the real schema: charge, deliver, release losers")
    void fullFlow_shouldBeAcceptedByTheRealSchema() {
        Evaluated evaluated = evaluated();
        routeCommands();

        settlement.startSettlements();
        answerConfirmed(evaluated);
        creditItem(evaluated);

        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, evaluated.winner());
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(credit.getCommandEventId()).isEqualTo(command(evaluated, "ITEM_CONFIRMED").getId());
        assertThat(bids.findById(evaluated.winner()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.WINNING);
    }

    @Test
    @DisplayName("A rejected charge is accepted by the real schema and delivers nothing")
    void rejectedCharge_shouldBeAcceptedByTheRealSchema() {
        Evaluated evaluated = evaluated();
        routeCommands();
        settlement.startSettlements();

        accounting.handle(EventEnvelope.of("HOLD_REJECTED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED").getId().toString(), holdOf(evaluated.winner()), null,
                "HOLD_EXPIRED", "gone", null)).withOrganization(TestOrganizations.ORG_A));

        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).isEmpty();
    }

    @Test
    @DisplayName("Concurrent sweeps request exactly one charge")
    void concurrentSweeps_shouldRequestOneCharge() throws Exception {
        Evaluated evaluated = evaluated();
        String contestedHold = holdOf(evaluated.winner());
        CountDownLatch firstOwnsLock = new CountDownLatch(1);
        CountDownLatch letFirstGo = new CountDownLatch(1);
        doAnswer(call -> {
            outboxBank.extendHoldsExpiry(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).extendHoldsExpiry(any(), any(), any());
        doAnswer(call -> {
            BankHoldConfirmRequestDto request = call.getArgument(1);
            if (contestedHold.equals(request.holdId())) {
                firstOwnsLock.countDown();
                awaitOrFail(letFirstGo);
            }
            outboxBank.confirmHold(call.getArgument(0), request, call.getArgument(2));
            return null;
        }).when(bankHoldClient).confirmHold(any(), any(), any());

        CompletableFuture<Void> first = CompletableFuture.runAsync(settlement::startSettlements);
        try {
            awaitOrFail(firstOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> second = CompletableFuture.runAsync(settlement::startSettlements);
            awaitBlockedOrDone(second, blockedBefore);
            assertThat(second).as("the second sweep waits for the winning bid lock").isNotDone();
            letFirstGo.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            letFirstGo.countDown();
        }

        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1);
        assertThat(commands(evaluated, "HOLD_EXPIRY_EXTEND_REQUESTED")).hasSize(1);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getAttempts()).isEqualTo(1);
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
    }

    @Test
    @DisplayName("The same HOLD_CONFIRMED delivered concurrently delivers the prize once")
    void concurrentDuplicateConfirmation_shouldDeliverOnce() throws Exception {
        Evaluated evaluated = evaluated();
        routeCommands();
        settlement.startSettlements();
        EventEnvelope<HoldEventDto> answer = confirmedEnvelope(evaluated);

        Future<?> one = CompletableFuture.runAsync(() -> accounting.handle(answer));
        Future<?> other = CompletableFuture.runAsync(() -> accounting.handle(answer));
        settleOrRedelivery(one);
        settleOrRedelivery(other);
        accounting.handle(answer);

        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated.winner()).getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("Two distinct HOLD_CONFIRMED events for the same charge deliver the prize once")
    void concurrentDistinctConfirmations_shouldDeliverOnce() throws Exception {
        Evaluated evaluated = evaluated();
        routeCommands();
        settlement.startSettlements();

        Future<?> one = CompletableFuture.runAsync(() -> accounting.handle(confirmedEnvelope(evaluated)));
        Future<?> other = CompletableFuture.runAsync(() -> accounting.handle(confirmedEnvelope(evaluated)));
        settle(one);
        settle(other);

        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated.winner()).getAttempts()).isEqualTo(1);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    @DisplayName("A failure after the outbox append rolls back the charge, the attempt and the transition")
    void start_shouldRollbackEverything_whenTheClientFailsAfterAppend() {
        Evaluated evaluated = evaluated();
        doAnswer(call -> {
            outboxBank.extendHoldsExpiry(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).extendHoldsExpiry(any(), any(), any());
        doAnswer(call -> {
            outboxBank.confirmHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            throw new IllegalStateException("Failure after append");
        }).when(bankHoldClient).confirmHold(any(), any(), any());

        settlement.startSettlements();

        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(commands(evaluated, "HOLD_EXPIRY_EXTEND_REQUESTED")).isEmpty();
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner());
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
        assertThat(charge.getAttempts()).isZero();
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(bids.findById(evaluated.winner()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
    }

    @Test
    void concurrentRetries_shouldReplayOneLogicalCommand() throws Exception {
        Evaluated evaluated = evaluated();
        routeCommands();
        settlement.startSettlements();
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner());
        jdbc.update("update auction_settlement_steps set next_attempt_at = ? where id = ?",
                LocalDateTime.now().minusMinutes(1), charge.getId());
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<?> one = CompletableFuture.runAsync(() -> {
            awaitOrFail(start);
            retryWriter.retry(TestOrganizations.ORG_A, charge.getId());
        });
        CompletableFuture<?> two = CompletableFuture.runAsync(() -> {
            awaitOrFail(start);
            retryWriter.retry(TestOrganizations.ORG_A, charge.getId());
        });
        start.countDown();
        one.get(30, TimeUnit.SECONDS);
        two.get(30, TimeUnit.SECONDS);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getAttempts()).isEqualTo(2);
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(2);
        answerConfirmed(evaluated);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
    }

    @Test
    void concurrentCancellation_shouldAuditOnce_andReleaseEveryHoldOnce() throws Exception {
        Evaluated evaluated = evaluated();
        routeCommands();
        settlement.startSettlements();
        accounting.handle(EventEnvelope.of("HOLD_REJECTED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED").getId().toString(), holdOf(evaluated.winner()), null,
                "HOLD_EXPIRED", "gone", null)).withOrganization(TestOrganizations.ORG_A));
        CompletableFuture<?> one = CompletableFuture.runAsync(() -> admin.cancel(TestOrganizations.ORG_A, evaluated.auctionId(), "admin-1"));
        CompletableFuture<?> two = CompletableFuture.runAsync(() -> admin.cancel(TestOrganizations.ORG_A, evaluated.auctionId(), "admin-1"));
        one.get(30, TimeUnit.SECONDS);
        two.get(30, TimeUnit.SECONDS);
        assertThat(jdbc.queryForObject("select count(*) from auction_settlement_admin_actions where auction_id = ?",
                Integer.class, evaluated.auctionId())).isEqualTo(1);
        releases.dispatchDueReleases();
        releases.dispatchDueReleases();
        assertThat(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(TestOrganizations.ORG_A, evaluated.auctionId()).stream()
                .filter(step -> step.getStepType() == AuctionSettlementStepType.LOSER_RELEASE))
                .allSatisfy(step -> assertThat(step.getAttempts()).isEqualTo(1));
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).isEmpty();
    }

    private void routeCommands() {
        doAnswer(call -> {
            outboxBank.extendHoldsExpiry(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).extendHoldsExpiry(any(), any(), any());
        doAnswer(call -> {
            outboxBank.confirmHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).confirmHold(any(), any(), any());
        doAnswer(call -> {
            outboxItems.publish(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(orderEventPublisher).publish(any(), any(), any());
    }

    private void answerConfirmed(Evaluated evaluated) {
        accounting.handle(confirmedEnvelope(evaluated));
    }

    private EventEnvelope<HoldEventDto> confirmedEnvelope(Evaluated evaluated) {
        return EventEnvelope.of("HOLD_CONFIRMED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED").getId().toString(), holdOf(evaluated.winner()), null,
                null, null, new BigDecimal("50.00"))).withOrganization(TestOrganizations.ORG_A);
    }

    private void creditItem(Evaluated evaluated) {
        itemCredited.handle(EventEnvelope.of("ITEM_CREDITED", PRODUCER, new ItemCreditedPayloadDto("usr-winner",
                evaluated.course(), "item-instance-1", "Professor shield", ItemType.SHIELD,
                evaluated.auctionId().toString())).withOrganization(TestOrganizations.ORG_A));
    }

    private static void settle(Future<?> task) throws Exception {
        task.get(30, TimeUnit.SECONDS);
    }

    /**
     * Waits for a delivery of an event delivered twice at once. The loser of
     * the race on the dedupe row may fail with a unique violation, which the
     * consumer answers by redelivering; it must never be any other failure.
     */
    private static void settleOrRedelivery(Future<?> task) throws Exception {
        try {
            task.get(30, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException ex) {
            assertThat(ex.getCause()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
    }

    private String holdOf(Long bid) {
        return bids.findById(bid).orElseThrow().getHoldId();
    }

    private AuctionSettlementStepEntity step(AuctionSettlementStepType type, Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A, type, bid).orElseThrow();
    }

    private OutboxEventEntity command(Evaluated evaluated, String eventType) {
        return commands(evaluated, eventType).stream().findFirst().orElseThrow();
    }

    private List<OutboxEventEntity> commands(Evaluated evaluated, String eventType) {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> evaluated.winner().equals(row.getAggregateId()))
                .sorted(java.util.Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .toList();
    }

    /** Sessions of this database currently waiting for a lock. */
    private int blockedSessions() {
        Integer blocked = jdbc.queryForObject("select count(*) from pg_stat_activity "
                + "where wait_event_type = 'Lock' and datname = current_database()", Integer.class);
        return blocked == null ? 0 : blocked;
    }

    /**
     * Waits until the task is done or one more session is waiting for a lock
     * than before it started. The poll only observes; the 30 s limit is a
     * safety net that fails the test, never the way the order is enforced.
     */
    private void awaitBlockedOrDone(Future<?> task, int blockedBefore) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!task.isDone() && blockedSessions() <= blockedBefore) {
            assertThat(System.nanoTime()).as("the task neither finished nor blocked on a lock").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    /** Waits for a latch, failing the test instead of continuing when it never opens. */
    private static void awaitOrFail(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).as("latch opened in time").isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Creates an auction already closed and evaluated: a winner and two
     * losers with their own holds, the winner stored on the auction and the
     * settlement registered.
     */
    private Evaluated evaluated() {
        String course = "T8418_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime end = LocalDateTime.now().minusHours(1);
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(course);
        auction.setCreatedBy("PROF_8418");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8418-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(end.minusHours(1));
        auction.setEndsAt(end);
        AuctionEntity saved = auctions.saveAndFlush(auction);
        Long winner = bid(saved, "usr-winner", "50.00");
        List<Long> losers = List.of(bid(saved, "usr-a", "40.00"), bid(saved, "usr-b", "30.00"));
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, saved.getId(), winner, new BigDecimal("50.00"),
                end.plusSeconds(10)));
        ledger.registerSettlement(TestOrganizations.ORG_A, saved.getId(), losers);
        saved.closeForWinnerEvaluation(end.plusSeconds(10));
        saved.recordWinner(winner, new BigDecimal("50.00"));
        auctions.saveAndFlush(saved);
        return new Evaluated(saved.getId(), course, winner);
    }

    private Long bid(AuctionEntity auction, String studentId, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal(amount));
        bid.setHoldId("hld-" + UUID.randomUUID());
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bids.saveAndFlush(bid).getId();
    }

    /**
     * Auction under test.
     * @param auctionId auction identifier
     * @param course course of the auction
     * @param winner winning bid
     */
    private record Evaluated(UUID auctionId, String course, Long winner) {
    }
}
