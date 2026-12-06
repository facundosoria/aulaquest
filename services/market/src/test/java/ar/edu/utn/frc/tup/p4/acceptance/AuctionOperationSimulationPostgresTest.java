package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.AuctionOperationMetrics;
import ar.edu.utn.frc.tup.p4.configs.AuctionSettlementMetrics;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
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
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionAiCreditsReservation;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseWriter;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementWriter;
import io.micrometer.core.instrument.MeterRegistry;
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
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * US #8397 Task #11469: operation simulations on PostgreSQL 16 with the Flyway
 * schema and the real jobs, handlers and metrics. Accounting is played by hand
 * over the real outbox. Each scenario asserts the condition the alerts of
 * {@code ops/prometheus/auction-alerts.yml} evaluate, so the runbook diagnosis
 * (age of the unresolved steps) and the resumption are proven together.
 *
 * <p>A process restart is simulated by building new job instances: every
 * in-memory pass cursor is lost and only the database remains. The retries and
 * the admin retry/cancel of Task #8419 are not simulated here; their
 * contract is in the runbook.</p>
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Auction operation simulations on PostgreSQL")
class AuctionOperationSimulationPostgresTest {

    private static final String PRODUCER = "tema-08-accounting-service";
    private static final double FIFTEEN_MINUTES = 900;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Replaces the mock transport client, whose loopback would answer on its own. */
    @MockitoBean private BankHoldClient bankHoldClient;
    /** Replaces the mock transport publisher, whose loopback would credit the item on its own. */
    @MockitoBean private OrderEventPublisher orderEventPublisher;
    @Autowired private OutboxBankHoldClient outboxBank;
    @Autowired private OutboxOrderEventPublisher outboxItems;
    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private AuctionWinnerSettlementWriter settlementWriter;
    @Autowired private AuctionAiCreditsReservation aiCreditsReservation;
    @Autowired private AuctionWinnerSettlementMetrics settlementMetrics;
    @Autowired private AuctionLoserReleaseService releases;
    @Autowired private AuctionLoserReleaseWriter releaseWriter;
    @Autowired private AuctionLoserReleaseMetrics releaseMetrics;
    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private AccountingItemCreditedEventHandler itemCredited;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private MeterRegistry registry;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;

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
    @DisplayName("Restart mid-settlement resumes from the database without repeating the charge, the prize or a release")
    void restart_shouldResumeWithoutRepeatingAnyMoneyMovement() {
        Evaluated evaluated = evaluated(2);
        routeCommands();
        settlement.startSettlements();
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1);

        restart();
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).as("no second charge").hasSize(1);
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).as("no release before the prize").isEmpty();

        EventEnvelope<HoldEventDto> confirmed = confirmedEnvelope(evaluated);
        accounting.handle(confirmed);
        restart();
        accounting.handle(confirmed);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).as("one prize").hasSize(1);

        creditItem(evaluated);
        restart();
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).as("one release per loser").hasSize(2);
        restart();
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).as("a restart resends nothing").hasSize(2);

        evaluated.losers().forEach(loser -> answerRelease(evaluated, loser, "HOLD_RELEASED"));
        assertThat(ledger.allResolved(ORG_A, evaluated.auctionId())).isTrue();
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).hasSize(2);
    }

    @Test
    @DisplayName("A lost reply leaves the charge in flight, the stuck alert condition holds and the late reply resumes it")
    void lostReply_shouldRaiseTheStuckCondition_andALateReplyResumes() {
        Evaluated evaluated = evaluated(1);
        routeCommands();
        settlement.startSettlements();
        ageSteps(evaluated, 20);

        restart();
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner());
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).as("the job does not resend by itself").hasSize(1);
        assertThat(gauge(AuctionOperationMetrics.COMPLETION_AGE, null))
                .as("full settlement closing alert includes the in-flight charge").isGreaterThan(120);
        assertThat(gauge(AuctionSettlementMetrics.OLDEST_AGE, "LEDGER_CONFIRM"))
                .as("alert AuctionSettlementStepStuck: older than 15 minutes").isGreaterThan(FIFTEEN_MINUTES);
        assertThat(ledger.findPendingOlderThan(LocalDateTime.now(clock).minusMinutes(15), 1000))
                .as("the runbook query lists the step").extracting(AuctionSettlementStepEntity::getId)
                .contains(charge.getId());

        accounting.handle(confirmedEnvelope(evaluated));

        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("A late or foreign reply is ignored and a duplicate changes nothing; the counters tell them apart")
    void lateReply_shouldBeIgnoredOrDuplicate_withoutMovingMoneyTwice() {
        Evaluated evaluated = evaluated(1);
        routeCommands();
        settlement.startSettlements();
        double ignored = answers("LEDGER_CONFIRM", "IGNORED");
        double duplicate = answers("LEDGER_CONFIRM", "DUPLICATE");

        accounting.handle(EventEnvelope.of("HOLD_CONFIRMED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED", evaluated.winner()).getId().toString(),
                "hld-foreign", null, null, null, new BigDecimal("50.00"))).withOrganization(ORG_A));
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(answers("LEDGER_CONFIRM", "IGNORED")).isEqualTo(ignored + 1);

        accounting.handle(confirmedEnvelope(evaluated));
        accounting.handle(confirmedEnvelope(evaluated));

        assertThat(answers("LEDGER_CONFIRM", "DUPLICATE")).isEqualTo(duplicate + 1);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1);
    }

    @Test
    @DisplayName("Partial release: one released, one rejected, one expired; the auction is never CLOSED and the alert condition holds")
    void partialRelease_shouldNeverCloseWithUnresolvedReleases() {
        Evaluated evaluated = evaluated(3);
        routeCommands();
        settlement.startSettlements();
        accounting.handle(confirmedEnvelope(evaluated));
        Long released = evaluated.losers().get(0);
        Long rejected = evaluated.losers().get(1);
        Long expired = evaluated.losers().get(2);
        accounting.handle(EventEnvelope.of("HOLD_EXPIRED", PRODUCER,
                new HoldEventDto(null, holdOf(expired), null, null, null, null)).withOrganization(ORG_A));
        creditItem(evaluated);

        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).extracting(OutboxEventEntity::getAggregateId)
                .as("D1: an expired hold counts as released, no release is sent for it")
                .containsExactlyInAnyOrder(released, rejected);
        answerRelease(evaluated, released, "HOLD_RELEASED");
        accounting.handle(EventEnvelope.of("HOLD_REJECTED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_RELEASE_REQUESTED", rejected).getId().toString(), holdOf(rejected), null,
                "INVALID_HOLD_STATE", "cannot release 50.00 for usr-b", null)).withOrganization(ORG_A));
        ageSteps(evaluated, 20);

        assertThat(release(released).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(release(expired).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(release(rejected).getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(ledger.allResolved(ORG_A, evaluated.auctionId())).isFalse();
        assertThat(ledger.findUnresolved(ORG_A, evaluated.auctionId())).extracting(AuctionSettlementStepEntity::getId)
                .containsExactly(release(rejected).getId());
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .as("never CLOSED with an unresolved release").isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(gauge(AuctionSettlementMetrics.PENDING, "LOSER_RELEASE")).isGreaterThanOrEqualTo(1);
        assertThat(gauge(AuctionSettlementMetrics.OLDEST_AGE, "LOSER_RELEASE"))
                .as("alert AuctionSettlementStepStuck for a release").isGreaterThan(FIFTEEN_MINUTES);

        restart();
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).as("the rejected one is not resent here").hasSize(2);
    }

    @Test
    @DisplayName("The completion gauge counts RELEASING_LOSERS only while a step is unresolved and clears with the last one")
    void completionAge_shouldClearRightAfterTheLastStepIsConfirmed() {
        Evaluated evaluated = evaluated(2);
        // earlier tests leave their own auctions parked: isolate this one from the shared database
        jdbc.update("update auctions set status = 'CANCELLED' where id <> ? and status in "
                + "('EVALUATING_WINNER', 'CONFIRMING_LEDGER', 'CREDITING_ITEM', 'RELEASING_LOSERS')",
                evaluated.auctionId());
        routeCommands();
        settlement.startSettlements();
        accounting.handle(confirmedEnvelope(evaluated));
        creditItem(evaluated);
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(gauge(AuctionOperationMetrics.COMPLETION_AGE, null)).as("releases still unresolved")
                .isGreaterThan(120);

        answerRelease(evaluated, evaluated.losers().get(0), "HOLD_RELEASED");
        assertThat(gauge(AuctionOperationMetrics.COMPLETION_AGE, null)).as("one release is still unresolved")
                .isGreaterThan(120);
        answerRelease(evaluated, evaluated.losers().get(1), "HOLD_RELEASED");

        assertThat(ledger.allResolved(ORG_A, evaluated.auctionId())).isTrue();
        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .as("works before and after #8419 adds CLOSED").isIn(AuctionStatus.RELEASING_LOSERS,
                        AuctionStatus.CLOSED);
        assertThat(gauge(AuctionOperationMetrics.COMPLETION_AGE, null))
                .as("AuctionSettlementCompletionSlow must clear when everything is confirmed").isZero();
    }

    @Test
    @DisplayName("A rejected charge parks the auction in FAILED_SETTLEMENT: failed gauge, nothing delivered, holds kept")
    void rejectedCharge_shouldParkTheAuction_keepingEveryHold() {
        Evaluated evaluated = evaluated(2);
        routeCommands();
        settlement.startSettlements();

        accounting.handle(EventEnvelope.of("HOLD_REJECTED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED", evaluated.winner()).getId().toString(),
                holdOf(evaluated.winner()), null, "HOLD_EXPIRED", "gone", null)).withOrganization(ORG_A));
        releases.dispatchDueReleases();
        restart();

        assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(gauge(AuctionOperationMetrics.FAILED_AUCTIONS, null))
                .as("alert AuctionInFailedSettlement").isGreaterThanOrEqualTo(1);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).as("no prize without the charge").isEmpty();
        assertThat(commands(evaluated, "HOLD_RELEASE_REQUESTED")).as("holds are kept for the administrator")
                .isEmpty();
        assertThat(ledger.findUnresolved(ORG_A, evaluated.auctionId())).hasSize(4);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated.winner()).getLastError())
                .startsWith("HOLD_EXPIRED");
    }

    @Test
    @DisplayName("An expired auction nobody closes grows the overdue gauge; the closing records its lag and clears it")
    void overdueClosing_shouldRaiseTheConditions_andClear() {
        AuctionEntity open = openExpired(5);

        assertThat(gauge(AuctionOperationMetrics.CLOSURE_OVERDUE, null))
                .as("alert AuctionClosingOverdue").isGreaterThan(120);
        double deserted = registry.get("market.auctions.closure.processed").tag("outcome", "DESERTED").counter()
                .count();

        closure.closeExpiredAuctions();

        assertThat(auctions.findById(open.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);
        assertThat(registry.get("market.auctions.closure.processed").tag("outcome", "DESERTED").counter().count())
                .isEqualTo(deserted + 1);
        assertThat(registry.get("market.auctions.closure.lag").tag("outcome", "DESERTED").timer()
                .max(TimeUnit.SECONDS)).as("alert AuctionClosingLagHigh").isGreaterThan(120);
        assertThat(gauge(AuctionOperationMetrics.CLOSURE_OVERDUE, null)).isZero();
    }

    /** New job instances: the in-memory pass cursors are lost, as in a process restart. */
    private void restart() {
        new AuctionWinnerSettlementServiceImpl(auctions, settlementWriter, settlementMetrics, clock, 50,
                aiCreditsReservation)
                .startSettlements();
        new AuctionLoserReleaseServiceImpl(steps, releaseWriter, releaseMetrics, clock, 50).dispatchDueReleases();
    }

    private double gauge(String name, String stepType) {
        return stepType == null ? registry.get(name).gauge().value()
                : registry.get(name).tag("step_type", stepType).gauge().value();
    }

    private double answers(String step, String outcome) {
        return registry.get(AuctionWinnerSettlementMetrics.ANSWERS_METRIC).tag("step", step).tag("outcome", outcome)
                .counter().count();
    }

    /** Backdates the steps of the auction, as if the reply had been missing for that long. */
    private void ageSteps(Evaluated evaluated, int minutes) {
        jdbc.update("update auction_settlement_steps set created_at = created_at - make_interval(mins => ?) "
                + "where auction_id = ?", minutes, evaluated.auctionId());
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
            outboxBank.releaseHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        doAnswer(call -> {
            outboxItems.publish(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(orderEventPublisher).publish(any(), any(), any());
    }

    private EventEnvelope<HoldEventDto> confirmedEnvelope(Evaluated evaluated) {
        return EventEnvelope.of("HOLD_CONFIRMED", PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_CONFIRM_REQUESTED", evaluated.winner()).getId().toString(),
                holdOf(evaluated.winner()), null, null, null, new BigDecimal("50.00"))).withOrganization(ORG_A);
    }

    private void creditItem(Evaluated evaluated) {
        itemCredited.handle(EventEnvelope.of("ITEM_CREDITED", PRODUCER, new ItemCreditedPayloadDto("usr-winner",
                evaluated.course(), "item-instance-1", "Professor shield", ItemType.SHIELD,
                evaluated.auctionId().toString())).withOrganization(ORG_A));
        releases.dispatchDueReleases();
    }

    private void answerRelease(Evaluated evaluated, Long loser, String eventType) {
        accounting.handle(EventEnvelope.of(eventType, PRODUCER, new HoldEventDto(
                command(evaluated, "HOLD_RELEASE_REQUESTED", loser).getId().toString(), holdOf(loser), null, null,
                null, null)).withOrganization(ORG_A));
    }

    private String holdOf(Long bid) {
        return bids.findById(bid).orElseThrow().getHoldId();
    }

    private AuctionSettlementStepEntity step(AuctionSettlementStepType type, Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, type, bid).orElseThrow();
    }

    private AuctionSettlementStepEntity release(Long bid) {
        return step(AuctionSettlementStepType.LOSER_RELEASE, bid);
    }

    private OutboxEventEntity command(Evaluated evaluated, String eventType, Long bid) {
        return commands(evaluated, eventType).stream().filter(row -> bid.equals(row.getAggregateId())).findFirst()
                .orElseThrow();
    }

    private List<OutboxEventEntity> commands(Evaluated evaluated, String eventType) {
        List<Long> bidIds = new ArrayList<>(evaluated.losers());
        bidIds.add(evaluated.winner());
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> bidIds.contains(row.getAggregateId()))
                .toList();
    }

    private AuctionEntity openExpired(int minutesAgo) {
        LocalDateTime end = LocalDateTime.now(clock).minusMinutes(minutesAgo);
        AuctionEntity auction = newAuction("T11469_" + UUID.randomUUID().toString().substring(0, 8));
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(end.minusHours(1));
        auction.setEndsAt(end);
        return auctions.saveAndFlush(auction);
    }

    private AuctionEntity newAuction(String course) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(course);
        auction.setCreatedBy("PROF_11469");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t11469-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auction;
    }

    /** An auction already closed and evaluated: a winner, the given losers, the settlement registered. */
    private Evaluated evaluated(int losers) {
        String course = "T11469_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime end = LocalDateTime.now(clock).minusHours(1);
        AuctionEntity auction = newAuction(course);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(end.minusHours(1));
        auction.setEndsAt(end);
        AuctionEntity saved = auctions.saveAndFlush(auction);
        Long winner = bid(saved, "usr-winner", "50.00");
        List<Long> loserBids = new ArrayList<>();
        for (int i = 0; i < losers; i++) {
            loserBids.add(bid(saved, "usr-" + (char) ('a' + i), "40.00"));
        }
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, saved.getId(), winner, new BigDecimal("50.00"),
                end.plusSeconds(10)));
        ledger.registerSettlement(ORG_A, saved.getId(), loserBids);
        saved.closeForWinnerEvaluation(end.plusSeconds(10));
        saved.recordWinner(winner, new BigDecimal("50.00"));
        auctions.saveAndFlush(saved);
        return new Evaluated(saved.getId(), course, winner, loserBids);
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
     * @param losers losing bids
     */
    private record Evaluated(UUID auctionId, String course, Long winner, List<Long> losers) {
    }
}
