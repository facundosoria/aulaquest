package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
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
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserChargeMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionResultReader;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementWriter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * H2 acceptance of the winner settlement (US #8397, Task #8418; decision D2)
 * with a controlled clock and the real handlers. The Accounting side is played
 * by hand: the commands go to the real outbox and the answers are fed to
 * {@link AccountingHoldEventHandler} and the item credit handlers, so every
 * outcome is deterministic and no synthetic loopback reply races the
 * assertions. H2 runs in PostgreSQL mode because the release observation
 * insert resolves its conflict with {@code ON CONFLICT DO NOTHING}.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:winner_settlement_8418;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("Winner settlement: charge first, then deliver (Task #8418)")
class AuctionWinnerSettlementAcceptanceTest {

    private static final String COURSE_ID = "T8418_SETTLEMENT";
    private static final String PRODUCER = "tema-08-accounting-service";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusMinutes(1);
    /** Tag of the tests whose auction makes its losing bids pay (DEC-048). */
    private static final String LOSING_BIDS_PAY = "losing-bids-pay";

    @MockitoBean private Clock clock;
    /** Replaces the mock transport client, whose loopback would answer on its own. */
    @MockitoBean private BankHoldClient bankHoldClient;
    /** Replaces the mock transport publisher, whose loopback would credit the item on its own. */
    @MockitoBean private OrderEventPublisher orderEventPublisher;
    @Autowired private OutboxBankHoldClient outboxBank;
    @Autowired private OutboxOrderEventPublisher outboxItems;

    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private ar.edu.utn.frc.tup.p4.services.AuctionSettlementRetryService retries;
    @Autowired private ar.edu.utn.frc.tup.p4.services.AuctionSettlementAdminService admin;
    @Autowired private AuctionLoserReleaseService releases;
    @Autowired private AuctionWinnerSettlementWriter settlementWriter;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private AuctionResultReader results;
    @Autowired private AccountingItemCreditedEventHandler itemCredited;
    @Autowired private AccountingItemCreditFailedEventHandler itemCreditFailed;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private MeterRegistry registry;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper mapper;
    @Autowired private ar.edu.utn.frc.tup.p4.listeners.AuctionBidHoldEventHandler bidHolds;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private final List<UUID> eventIds = new ArrayList<>();
    private AuctionEntity auction;
    private Long winner;
    private Long loserA;
    private Long loserB;

    @BeforeEach
    void setUp(TestInfo test) {
        when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        doAnswer(call -> {
            outboxBank.confirmHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).confirmHold(any(), any(), any());
        doAnswer(call -> {
            outboxBank.extendHoldsExpiry(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).extendHoldsExpiry(any(), any(), any());
        doAnswer(call -> {
            outboxBank.releaseHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        doAnswer(call -> {
            outboxItems.publish(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(orderEventPublisher).publish(any(), any(), any());
        auction = evaluatedAuction(test.getTags().contains(LOSING_BIDS_PAY));
    }

    @AfterEach
    void cleanUp() {
        eventIds.forEach(id -> processed.deleteById(new ProcessedEventEntity.Key(TestOrganizations.ORG_A,
                ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, id)));
        List<Long> bidIds = bids.findAll().stream().filter(b -> COURSE_ID.equals(b.getCourseId()))
                .map(AuctionBidEntity::getId).toList();
        outbox.deleteAll(outbox.findAll().stream().filter(row -> bidIds.contains(row.getAggregateId())
                && (OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())
                || OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(row.getAggregateType()))).toList());
        jdbc.update("delete from auction_hold_release_observations where hold_id in ('hld-a', 'hld-b', 'hld-winner')");
        jdbc.update("delete from auction_settlement_admin_actions where auction_id = ?", auction.getId());
        jdbc.update("update auctions set winner_bid_id = null where id = ?", auction.getId());
        steps.deleteAll(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(TestOrganizations.ORG_A, auction.getId()));
        jdbc.update("delete from auction_winner_candidates where auction_id = ?", auction.getId());
        resolutions.deleteById(auction.getId());
        bids.deleteAllById(bidIds);
        auctions.deleteById(auction.getId());
    }

    @Test
    @DisplayName("the sweep extends the winner hold, requests its charge and records the attempt in one transaction")
    void start_shouldExtendAndRequestTheCharge_andMoveToConfirmingLedger() {
        settlement.startSettlements();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(bids.findById(winner).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.WINNING);
        OutboxEventEntity extension = command(winner, "HOLD_EXPIRY_EXTEND_REQUESTED");
        assertThat(extension.getMessageKey()).isEqualTo("usr-winner:" + COURSE_ID);
        assertThat(extension.getPayload()).contains(auction.getId().toString())
                .contains("\"new_expires_at\":\"2026-10-26T09:01:00Z\"");
        OutboxEventEntity confirm = command(winner, "HOLD_CONFIRM_REQUESTED");
        assertThat(confirm.getMessageKey()).isEqualTo("usr-winner:" + COURSE_ID);
        assertThat(confirm.getPayload()).contains("hld-winner").contains(confirm.getId().toString());
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(charge.getAttempts()).isEqualTo(1);
        assertThat(charge.getCommandEventId()).isEqualTo(confirm.getId());
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.PENDING);
        assertThat(itemCommands()).as("nothing is delivered before the charge is confirmed").isEmpty();
        assertThat(command(loserA, "HOLD_CONFIRM_REQUESTED")).isNull();
        assertThat(counter(AuctionWinnerSettlementMetrics.STARTED_METRIC, null, "STARTED"))
                .isGreaterThanOrEqualTo(1);
        assertThat(bidsSignals()).singleElement().satisfies(this::assertBidsSignalOfWinner);
    }

    @Test
    @DisplayName("tpi-market#445: a rolled back settlement start leaves no RESOURCE_CHANGED row")
    void start_shouldNotSignal_whenTheTransactionRollsBack() {
        AuctionEntity current = auctions.findById(auction.getId()).orElseThrow();
        AuctionWinnerSettlementMetrics.StartOutcome outcome = new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .execute(status -> {
                    status.setRollbackOnly();
                    return settlementWriter.start(TestOrganizations.ORG_A, current.getId(), current.getVersion());
                });

        assertThat(outcome).isEqualTo(AuctionWinnerSettlementMetrics.StartOutcome.STARTED);
        assertThat(bids.findById(winner).orElseThrow().getStatus()).isNotEqualTo(AuctionBidStatus.WINNING);
        assertThat(bidsSignals()).isEmpty();
    }

    @Test
    @DisplayName("tpi-market#445: the winner of a cancelled auction released by HOLD_RELEASED signals once")
    void holdReleased_shouldSignalTheReleasedWinnerOfACancelledAuction() {
        settlement.startSettlements();
        jdbc.update("update auctions set status = 'CANCELLED' where id = ?", auction.getId());

        bidHolds.applyHoldReleased(winner, "hld-winner");
        bidHolds.applyHoldReleased(loserA, "hld-a");

        assertThat(bids.findById(winner).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bidsSignals()).as("the start and the release of the winner; the loser was already active")
                .hasSize(2).allSatisfy(this::assertBidsSignalOfWinner);
    }

    @Test
    @DisplayName("tpi-market#445: INVALID_HOLD_STATE for the winner of a cancelled auction signals once")
    void releaseRejected_shouldSignalTheReleasedWinnerOfACancelledAuction() {
        settlement.startSettlements();
        jdbc.update("update auctions set status = 'CANCELLED' where id = ?", auction.getId());

        assertThat(bidHolds.applyReleaseRejected(winner, "hld-winner", "INVALID_HOLD_STATE")).isTrue();

        assertThat(bids.findById(winner).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bidsSignals()).hasSize(2).allSatisfy(this::assertBidsSignalOfWinner);
    }

    @Test
    @DisplayName("the winner extension preserves the full margin with a non-UTC application clock")
    void start_shouldExtendFromTheInstant_whenTheClockUsesAnotherZone() {
        when(clock.getZone()).thenReturn(ZoneOffset.ofHours(-3));
        // The stored end is UTC wall time; keep it behind the shifted wall clock (NOW - 3h) so this
        // stays a normal-expiry settlement.
        AuctionEntity shifted = auctions.findById(auction.getId()).orElseThrow();
        shifted.setEndsAt(NOW.minusHours(4));
        shifted = auctions.saveAndFlush(shifted);

        settlementWriter.start(TestOrganizations.ORG_A, shifted.getId(), shifted.getVersion());

        assertThat(command(winner, "HOLD_EXPIRY_EXTEND_REQUESTED").getPayload())
                .contains("\"new_expires_at\":\"2026-10-26T09:01:00Z\"");
    }

    @Test
    @DisplayName("a rerun of the sweep never charges again")
    void start_shouldNotRepeatTheCharge_onRerun() {
        settlement.startSettlements();
        settlement.startSettlements();
        settlement.startSettlements();

        assertThat(commands("HOLD_CONFIRM_REQUESTED")).hasSize(1);
        assertThat(commands("HOLD_EXPIRY_EXTEND_REQUESTED")).hasSize(1);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getAttempts()).isEqualTo(1);
        assertThat(bidsSignals()).hasSize(1);
    }

    @Test
    @DisplayName("an auction whose settlement is not registered yet is not started")
    void start_shouldIgnoreAnAuctionWithoutRegisteredSettlement() {
        jdbc.update("update auction_winner_resolutions set settlement_registered_at = null where auction_id = ?",
                auction.getId());

        settlement.startSettlements();

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.EVALUATING_WINNER);
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).isEmpty();
    }

    @Test
    @DisplayName("HOLD_CONFIRMED confirms the charge and delivers the prize from the snapshot to the winner")
    void confirmed_shouldDeliverThePrize_andMoveToCreditingItem() {
        settlement.startSettlements();

        EventEnvelope<HoldEventDto> answer = answerConfirmed();

        AuctionEntity stored = auctions.findById(auction.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(charge.getAnswerEventId()).isEqualTo(answer.eventId());
        OutboxEventEntity item = itemCommands().get(0);
        assertThat(itemCommands()).hasSize(1);
        assertThat(item.getTopic()).isEqualTo("market.events");
        assertThat(item.getMessageKey()).isEqualTo("usr-winner");
        assertThat(item.getAggregateId()).isEqualTo(winner);
        assertThat(item.getPayload()).contains("\"order_id\":\"" + auction.getId() + "\"")
                .contains("\"student_id\":\"usr-winner\"").contains("\"max_charges\":3")
                .contains("\"applicable_challenge_scope\":\"ALL\"").contains("t8418-shield");
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, winner);
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(credit.getAttempts()).isEqualTo(1);
        assertThat(credit.getCommandEventId()).isEqualTo(item.getId());
    }

    @Test
    @DisplayName("a duplicated HOLD_CONFIRMED repeats no effect")
    void confirmed_shouldBeIdempotent_whenDuplicated() {
        settlement.startSettlements();
        EventEnvelope<HoldEventDto> answer = answerConfirmed();
        Long auctionVersion = auctions.findById(auction.getId()).orElseThrow().getVersion();
        Long creditVersion = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getVersion();

        accounting.handle(answer);
        answerConfirmed();

        assertThat(itemCommands()).hasSize(1);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getVersion()).isEqualTo(auctionVersion);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getVersion()).isEqualTo(creditVersion);
        assertThat(counter(AuctionWinnerSettlementMetrics.ANSWERS_METRIC, "LEDGER_CONFIRM", "DUPLICATE"))
                .isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("ITEM_CREDITED confirms the delivery and moves the auction to RELEASING_LOSERS")
    void credited_shouldConfirmTheDelivery_andMoveToReleasingLosers() {
        settlement.startSettlements();
        answerConfirmed();

        EventEnvelope<ItemCreditedPayloadDto> answer = itemCredited("usr-winner");

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, winner);
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(credit.getAnswerEventId()).isEqualTo(answer.eventId());
        assertThat(ledger.allResolved(TestOrganizations.ORG_A, auction.getId())).as("the losers are still to be released").isFalse();
    }

    @Test
    @DisplayName("a duplicated ITEM_CREDITED repeats no effect")
    void credited_shouldBeIdempotent_whenDuplicated() {
        settlement.startSettlements();
        answerConfirmed();
        EventEnvelope<ItemCreditedPayloadDto> answer = itemCredited("usr-winner");
        Long auctionVersion = auctions.findById(auction.getId()).orElseThrow().getVersion();
        Long creditVersion = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getVersion();

        itemCredited.handle(answer);
        itemCredited("usr-winner");

        assertThat(auctions.findById(auction.getId()).orElseThrow().getVersion()).isEqualTo(auctionVersion);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getVersion()).isEqualTo(creditVersion);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
    }

    @Test
    @DisplayName("an ITEM_CREDITED for the shared auction id and another bidder's student is not the winner's")
    void credited_shouldIgnoreAnotherBidder() {
        settlement.startSettlements();
        answerConfirmed();

        itemCredited("usr-a");

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED fails the delivery and the auction, keeping the charge confirmed")
    void creditFailed_shouldFailTheSettlement() {
        settlement.startSettlements();
        answerConfirmed();

        EventEnvelope<ItemCreditFailedPayloadDto> answer = envelope("ITEM_CREDIT_FAILED",
                new ItemCreditFailedPayloadDto("usr-winner", COURSE_ID, auction.getId().toString(),
                        "INVENTORY_CAPACITY_EXCEEDED", "full"));
        itemCreditFailed.handle(answer);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, winner);
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(credit.getLastError()).isEqualTo("INVENTORY_CAPACITY_EXCEEDED");
        assertThat(credit.getAnswerEventId()).isEqualTo(answer.eventId());
        assertThat(credit.getNextAttemptAt()).isNull();
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    @DisplayName("a rejected charge fails the settlement and delivers nothing; a late confirmation is only recorded")
    void rejected_shouldFailTheSettlementWithoutDelivering() {
        settlement.startSettlements();
        OutboxEventEntity confirm = command(winner, "HOLD_CONFIRM_REQUESTED");

        EventEnvelope<HoldEventDto> rejection = hold("HOLD_REJECTED", confirm.getId().toString(), "HOLD_EXPIRED",
                "hold expired");

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(charge.getLastError()).isEqualTo("HOLD_EXPIRED: hold expired");
        assertThat(charge.getAnswerEventId()).isEqualTo(rejection.eventId());
        assertThat(charge.getNextAttemptAt()).isNull();
        assertThat(itemCommands()).isEmpty();

        answerConfirmed();

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(itemCommands()).as("a failed settlement never delivers").isEmpty();
    }

    @Test
    @DisplayName("a rejection correlated to another command never fails the settlement")
    void rejected_shouldIgnoreAnotherCommand() {
        settlement.startSettlements();

        hold("HOLD_REJECTED", UUID.randomUUID().toString(), "HOLD_EXPIRED", "other");

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
    }

    @Test
    @DisplayName("the winner hold expiring before the charge is confirmed fails the settlement")
    void holdExpired_shouldFailTheSettlement_whenItEndsBeforeTheCharge() {
        settlement.startSettlements();

        EventEnvelope<HoldEventDto> expiry = hold("HOLD_EXPIRED", null, null, null);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(charge.getLastError()).isEqualTo("HOLD_EXPIRED");
        assertThat(charge.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(itemCommands()).isEmpty();
    }

    @Test
    @DisplayName("a correlated expiry naming another hold never fails the winner settlement")
    void holdExpired_shouldIgnoreEvidenceForAnotherHold() {
        settlement.startSettlements();
        EventEnvelope<HoldEventDto> expiry = envelope("HOLD_EXPIRED", new HoldEventDto(
                command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "hld-another", null,
                null, null, null));

        accounting.handle(expiry);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(itemCommands()).isEmpty();
    }

    @Test
    @DisplayName("a confirmation answering the expiry extension never authorizes prize delivery")
    void confirmed_shouldIgnoreAnAnswerToTheExtensionCommand() {
        settlement.startSettlements();

        hold("HOLD_CONFIRMED", command(winner, "HOLD_EXPIRY_EXTEND_REQUESTED").getId().toString(), null, null);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(itemCommands()).isEmpty();
    }

    @Test
    @DisplayName("a confirmation with the charge's correlation but another bidder's hold never delivers the prize")
    void confirmed_shouldIgnoreAnotherBiddersHold() {
        settlement.startSettlements();

        EventEnvelope<HoldEventDto> answer = envelope("HOLD_CONFIRMED", new HoldEventDto(
                command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "hld-a", null, null, null,
                new BigDecimal("40.00")));
        accounting.handle(answer);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(itemCommands()).isEmpty();
    }

    @Test
    @DisplayName("the winner hold ending after the charge was confirmed changes nothing")
    void holdExpired_shouldChangeNothing_whenTheChargeWasConfirmed() {
        settlement.startSettlements();
        answerConfirmed();

        hold("HOLD_EXPIRED", null, null, null);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    @DisplayName("a winner whose hold is already gone is never charged: the step and the auction fail")
    void start_shouldFailWithoutCharging_whenTheWinnerHoldIsGone() {
        AuctionBidEntity bid = bids.findById(winner).orElseThrow();
        bid.setStatus(AuctionBidStatus.RELEASED);
        bids.saveAndFlush(bid);

        settlement.startSettlements();

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(charge.getLastError()).isEqualTo("WINNER_HOLD_UNAVAILABLE");
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(commands("HOLD_EXPIRY_EXTEND_REQUESTED")).isEmpty();
        assertThat(itemCommands()).isEmpty();
    }

    @Test
    @DisplayName("both jobs: no loser is released before the prize is delivered")
    void losersJob_shouldSendNoReleaseBeforeTheDelivery() {
        settlement.startSettlements();
        releases.dispatchDueReleases();
        answerConfirmed();
        releases.dispatchDueReleases();

        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
        assertLosersUntouched();
    }

    @Test
    @DisplayName("both jobs: after a failed settlement no loser is released and the steps are untouched")
    void losersJob_shouldSendNoRelease_afterAFailedSettlement() {
        settlement.startSettlements();
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "HOLD_EXPIRED", "gone");

        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
        assertLosersUntouched();
    }

    @Test
    @DisplayName("both jobs: once the prize is credited every loser is released, once")
    void losersJob_shouldReleaseTheLosers_afterTheItemWasCredited() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");

        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(commands("HOLD_RELEASE_REQUESTED")).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB);
        for (Long loser : List.of(loserA, loserB)) {
            AuctionSettlementStepEntity release = step(AuctionSettlementStepType.LOSER_RELEASE, loser);
            assertThat(release.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
            assertThat(release.getAttempts()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("a loser hold that Accounting released confirms its step whatever the auction status")
    void releasedLoserHold_shouldConfirmTheStep_whileTheAuctionIsStillSettling() {
        settlement.startSettlements();

        EventEnvelope<HoldEventDto> release = envelope("HOLD_RELEASED",
                new HoldEventDto(null, "hld-a", null, "ACCOUNT_DEACTIVATED", null, null));
        accounting.handle(release);
        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = step(AuctionSettlementStepType.LOSER_RELEASE, loserA);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(release.eventId());
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
    }

    @Test
    void retry_shouldPreserveLogicalCharge_andExhaustWithoutDelivery() {
        settlement.startSettlements();
        retries.retryDueSteps();
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).hasSize(1);
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).hasSize(3)
                .allSatisfy(command -> assertThat(command.getPayload()).contains("hld-winner"));
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(itemCommands()).isEmpty();
        assertLosersUntouched();
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        retries.retryDueSteps();
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).hasSize(4);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getAttempts()).isEqualTo(1);
        answerConfirmed();
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    void retry_shouldIgnoreExtensionAnswer_evenAfterAnotherAttempt() {
        settlement.startSettlements();
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        hold("HOLD_CONFIRMED", command(winner, "HOLD_EXPIRY_EXTEND_REQUESTED").getId().toString(), null, null);
        assertThat(itemCommands()).isEmpty();
        answerConfirmed();
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    void cancel_shouldRefuseAmbiguousCharge_andChargedWinner() {
        settlement.startSettlements();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException.class);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
    }

    @Test
    void cancel_shouldReleaseEveryHold_afterDefinitiveFailure_andAuditOnce() {
        settlement.startSettlements();
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "HOLD_EXPIRED", "gone");
        steps.delete(step(AuctionSettlementStepType.LOSER_RELEASE, loserB));
        assertThat(admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1").isApplied()).isTrue();
        assertThat(admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1").isApplied()).isFalse();
        releases.dispatchDueReleases();
        releases.dispatchDueReleases();
        assertThat(commands("HOLD_RELEASE_REQUESTED")).hasSize(3)
                .allSatisfy(row -> assertThat(row.getPayload()).contains("AUCTION_CANCELLED"));
        for (Long bidder : List.of(winner, loserA, loserB)) {
            String holdId = bids.findById(bidder).orElseThrow().getHoldId();
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    command(bidder, "HOLD_RELEASE_REQUESTED").getId().toString(), holdId, null,
                    "AUCTION_CANCELLED", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(itemCommands()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from auction_settlement_admin_actions where auction_id = ?",
                Integer.class, auction.getId())).isEqualTo(1);
    }

    @Test
    void completedSettlement_shouldCloseOnlyAfterFinalRelease() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        for (Long bidder : List.of(loserA, loserB)) {
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    command(bidder, "HOLD_RELEASE_REQUESTED").getId().toString(),
                    bids.findById(bidder).orElseThrow().getHoldId(), null, "AUCTION_LOST", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CLOSED);
        retries.closeSettledAuctions();
        assertThat(commands("HOLD_RELEASE_REQUESTED")).hasSize(2);
    }

    @Test
    void retry_shouldRejectUnfailedSettlement_andCancelAfterDeliveryStarted() {
        settlement.startSettlements();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException.class);
        answerConfirmed();
        itemCreditFailed.handle(envelope("ITEM_CREDIT_FAILED", new ItemCreditFailedPayloadDto(
                "usr-winner", COURSE_ID, auction.getId().toString(), "INVENTORY_CAPACITY_EXCEEDED", null)));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException.class);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
    }

    @Test
    void itemTimeout_shouldSendNewEventForSameOrderAndSnapshot_andAcceptLateSuccess() throws Exception {
        settlement.startSettlements();
        answerConfirmed();
        OutboxEventEntity original = itemCommands().getFirst();
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        assertThat(itemCommands()).hasSize(2);
        OutboxEventEntity retry = itemCommands().stream()
                .filter(row -> !row.getId().equals(original.getId())).findFirst().orElseThrow();
        assertThat(mapper.readTree(retry.getPayload()).get("payload"))
                .isEqualTo(mapper.readTree(original.getPayload()).get("payload"));
        assertThat(retry.getMessageKey()).isEqualTo(original.getMessageKey());
        assertThat(mapper.readTree(retry.getPayload()).get("event_id"))
                .isNotEqualTo(mapper.readTree(original.getPayload()).get("event_id"));
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId())
                .isEqualTo(retry.getId());
        itemCredited("usr-winner");
        itemCredited("usr-winner");
        retries.retryDueSteps();
        assertThat(itemCommands()).hasSize(2);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
    }

    @Test
    void releaseExhaustion_shouldRemainReleasing_untilAdminRenewsFailedSteps() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            releases.dispatchDueReleases();
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.FAILED);
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getAttempts()).isEqualTo(1);
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    void invalidHoldState_shouldNotAuthorizeCancellation_ofPotentiallyCommittedHold() {
        settlement.startSettlements();
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(),
                "INVALID_HOLD_STATE", "already committed");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException.class);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
    }

    @Test
    void lateChargeSuccess_shouldAllowAdminToResumePendingDelivery() {
        settlement.startSettlements();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        answerConfirmed();
        assertThat(itemCommands()).isEmpty();
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        retries.retryDueSteps();
        retries.retryDueSteps();
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    void adminRetry_shouldBeANoOp_whileARenewedRecoveryIsScheduled() {
        settlement.startSettlements();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        retries.retryDueSteps();
        UUID sent = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getCommandEventId();
        hold("HOLD_REJECTED", sent.toString(), "SERVICE_UNAVAILABLE", "retry later");
        AuctionSettlementStepEntity scheduled = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        int attempts = scheduled.getAttempts();
        var nextAttemptAt = scheduled.getNextAttemptAt();
        int sentCommands = commands("HOLD_CONFIRM_REQUESTED").size();

        var summary = admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");

        AuctionSettlementStepEntity after = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner);
        assertThat(summary.isApplied()).isFalse();
        assertThat(after.getAttempts()).isEqualTo(attempts);
        assertThat(after.getNextAttemptAt()).isEqualTo(nextAttemptAt);
        retries.retryDueSteps();
        assertThat(commands("HOLD_CONFIRM_REQUESTED")).hasSize(sentCommands);
    }

    @Test
    void adminRetry_shouldRenewFailedReleases_whileTheAuctionIsBeingCancelled() {
        settlement.startSettlements();
        hold("HOLD_EXPIRED", null, null, null);
        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            releases.dispatchDueReleases();
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.FAILED);

        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        var repeated = admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();

        assertThat(repeated.isApplied()).isFalse();
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .as("the winner settlement is never re-armed by a cancellation").isEqualTo(
                AuctionSettlementStepStatus.FAILED);
        assertThat(itemCommands()).isEmpty();
        for (Long bidder : List.of(loserA, loserB)) {
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    step(AuctionSettlementStepType.LOSER_RELEASE, bidder).getCommandEventId().toString(),
                    bids.findById(bidder).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    void adminRetry_shouldBeANoOp_whenRepeatedAfterTheCancellationReleasesWereSent() {
        settlement.startSettlements();
        hold("HOLD_EXPIRED", null, null, null);
        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            releases.dispatchDueReleases();
        }
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        AuctionSettlementStepEntity sent = step(AuctionSettlementStepType.LOSER_RELEASE, loserA);
        assertThat(sent.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        int attempts = sent.getAttempts();
        var nextAttemptAt = sent.getNextAttemptAt();
        int releaseCommands = commands("HOLD_RELEASE_REQUESTED").size();
        int auditRows = jdbc.queryForObject("select count(*) from auction_settlement_admin_actions", Integer.class);

        var repeated = admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");

        AuctionSettlementStepEntity after = step(AuctionSettlementStepType.LOSER_RELEASE, loserA);
        assertThat(repeated.isApplied()).isFalse();
        assertThat(after.getAttempts()).isEqualTo(attempts);
        assertThat(after.getNextAttemptAt()).isEqualTo(nextAttemptAt);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).hasSize(releaseCommands);
        assertThat(jdbc.queryForObject("select count(*) from auction_settlement_admin_actions", Integer.class))
                .isEqualTo(auditRows);
    }

    @Test
    void cancellation_shouldResendRejectedRelease_asANewCommand_afterExhaustionAndAdminRecovery() {
        settlement.startSettlements();
        hold("HOLD_EXPIRED", null, null, null);
        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                step(AuctionSettlementStepType.LOSER_RELEASE, loserB).getCommandEventId().toString(),
                bids.findById(loserB).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        UUID rejected = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            rejected = step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getCommandEventId();
            accounting.handle(envelope("HOLD_REJECTED", new HoldEventDto(rejected.toString(),
                    bids.findById(loserA).orElseThrow().getHoldId(), null, "SERVICE_UNAVAILABLE", "later", null)));
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            releases.dispatchDueReleases();
        }
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.FAILED);

        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();

        UUID recovery = step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getCommandEventId();
        assertThat(recovery).as("a rejected command is never replayed").isNotEqualTo(rejected);
        accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(recovery.toString(),
                bids.findById(loserA).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    void itemCreditFailed_shouldBeDefinitive_whenTheReasonIsNotTransient() {
        settlement.startSettlements();
        answerConfirmed();
        itemCreditFailed("INVENTORY_CAPACITY_EXCEEDED");
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(itemCommands()).hasSize(1);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getNextAttemptAt()).isNull();
    }

    @Test
    void itemCreditFailed_shouldRetryTheSameDelivery_whenTransient_thenConfirm() {
        settlement.startSettlements();
        answerConfirmed();
        itemCreditFailed("SERVICE_UNAVAILABLE");
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        assertThat(itemCommands()).hasSize(2).allSatisfy(command ->
                assertThat(command.getPayload()).contains(auction.getId().toString()));
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getAttempts()).isEqualTo(2);
        itemCredited("usr-winner");
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).isResolved()).isTrue();
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
    }

    @Test
    void itemCreditFailed_shouldFailTheSettlement_whenTransientAttemptsAreSpent() {
        settlement.startSettlements();
        answerConfirmed();
        for (int attempt = 1; attempt <= 3; attempt++) {
            itemCreditFailed("SERVICE_UNAVAILABLE");
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        assertThat(itemCommands()).hasSize(3);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getNextAttemptAt()).isNull();
    }

    private void itemCreditFailed(String reason) {
        itemCreditFailed.handle(envelope("ITEM_CREDIT_FAILED", new ItemCreditFailedPayloadDto(
                "usr-winner", COURSE_ID, auction.getId().toString(), reason, null)));
    }

    @Test
    void cancel_shouldResolveExpiredWinnerFromObservation_withoutSendingAnotherRelease() {
        settlement.startSettlements();
        hold("HOLD_EXPIRED", null, null, null);
        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        assertThat(command(winner, "HOLD_RELEASE_REQUESTED")).isNull();
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, winner).isResolved()).isTrue();
        for (Long bidder : List.of(loserA, loserB)) {
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    command(bidder, "HOLD_RELEASE_REQUESTED").getId().toString(),
                    bids.findById(bidder).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    void itemTimeoutAfterRejectedAttempt_shouldSendAnotherEventForSameOrder() throws Exception {
        settlement.startSettlements();
        answerConfirmed();
        UUID first = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId();
        itemCreditFailed.handle(envelope("ITEM_CREDIT_FAILED", new ItemCreditFailedPayloadDto(
                "usr-winner", COURSE_ID, auction.getId().toString(), "INTERNAL_ERROR", null)));
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        UUID second = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId();
        assertThat(second).isNotEqualTo(first);
        when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        UUID third = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId();
        assertThat(third).isNotIn(first, second);
        assertThat(mapper.readTree(outbox.findById(third).orElseThrow().getPayload()).get("payload"))
                .isEqualTo(mapper.readTree(outbox.findById(second).orElseThrow().getPayload()).get("payload"));
        itemCredited("usr-winner");
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).isResolved()).isTrue();
    }

    @Test
    void adminItemRetry_shouldUseNewEvent_afterTimeoutBudgetIsSpent() {
        settlement.startSettlements();
        answerConfirmed();
        UUID first = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        List<UUID> before = itemCommands().stream().map(OutboxEventEntity::getId).toList();
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        retries.retryDueSteps();
        UUID renewed = step(AuctionSettlementStepType.ITEM_CREDIT, winner).getCommandEventId();
        assertThat(renewed).isNotIn(before).isNotEqualTo(first);
        itemCredited("usr-winner");
        itemCredited("usr-winner");
        retries.retryDueSteps();
        assertThat(itemCommands()).hasSize(4);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).isResolved()).isTrue();
    }

    @Test
    void cancel_shouldHandleWithdrawnAndAlreadyReleasedBids_withoutDuplicateRelease() {
        settlement.startSettlements();
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "HOLD_EXPIRED", "gone");
        AuctionBidEntity withdrawn = bids.findById(loserA).orElseThrow();
        withdrawn.withdraw(NOW);
        bids.saveAndFlush(withdrawn);
        accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(null, "hld-b", null,
                "AUCTION_BID_WITHDRAWN", null, null)));
        steps.delete(step(AuctionSettlementStepType.LOSER_RELEASE, loserA));
        steps.delete(step(AuctionSettlementStepType.LOSER_RELEASE, loserB));

        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(command(loserB, "HOLD_RELEASE_REQUESTED")).isNull();
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserB).isResolved()).isTrue();
        assertThat(commands("HOLD_RELEASE_REQUESTED")).hasSize(2);
        for (Long bidder : List.of(winner, loserA)) {
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    command(bidder, "HOLD_RELEASE_REQUESTED").getId().toString(),
                    bids.findById(bidder).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).hasSize(2);
    }

    @Test
    void lateChargeAfterAdminRenewal_shouldConfirmBeforeSweep_withoutDroppingResponse() {
        settlement.startSettlements();
        for (int attempt = 1; attempt <= 3; attempt++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * attempt).toInstant(ZoneOffset.UTC));
            retries.retryDueSteps();
        }
        admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1");
        answerConfirmed();
        retries.retryDueSteps();
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).isResolved()).isTrue();
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    void rejectedLoserRetry_shouldClearOldAnswer_andReplayNewCanonicalCommandOnTimeout() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        UUID first = step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getCommandEventId();
        accounting.handle(envelope("HOLD_REJECTED", new HoldEventDto(first.toString(), "hld-a", null,
                "SERVICE_UNAVAILABLE", "retry later", null)));
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        releases.dispatchDueReleases();
        UUID second = step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getCommandEventId();
        assertThat(second).isNotEqualTo(first);
        when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
        releases.dispatchDueReleases();
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getCommandEventId()).isEqualTo(second);
        String canonical = outbox.findById(second).orElseThrow().getPayload();
        assertThat(commands("HOLD_RELEASE_REQUESTED").stream()
                .filter(row -> canonical.equals(row.getPayload()))).hasSize(2);
    }

    @Test
    void transientChargeRejection_shouldRetryWithNewIdentity_thenReplayOnTimeout() {
        settlement.startSettlements();
        UUID first = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getCommandEventId();
        hold("HOLD_REJECTED", first.toString(), "SERVICE_UNAVAILABLE", "retry later");
        when(clock.instant()).thenReturn(NOW.plusMinutes(5).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        UUID second = step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getCommandEventId();
        assertThat(second).isNotEqualTo(first);
        when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
        retries.retryDueSteps();
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getCommandEventId()).isEqualTo(second);
        hold("HOLD_CONFIRMED", second.toString(), null, null);
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: each loser's hold is confirmed only after the prize was credited")
    void losingBidsPay_shouldChargeEveryLoser_onlyAfterTheItemWasCredited() {
        settlement.startSettlements();
        releases.dispatchDueReleases();
        answerConfirmed();
        releases.dispatchDueReleases();
        assertThat(loserCharges()).isEmpty();

        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(loserCharges()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB);
        assertThat(loserCharges()).allSatisfy(row -> assertThat(row.getPayload())
                .contains(bids.findById(row.getAggregateId()).orElseThrow().getHoldId()));
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
        for (Long loser : List.of(loserA, loserB)) {
            AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LOSER_CHARGE, loser);
            assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
            assertThat(charge.getAttempts()).isEqualTo(1);
            assertThat(steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A,
                    AuctionSettlementStepType.LOSER_RELEASE, loser)).isEmpty();
        }
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: a failed charge is never retried and the auction still closes")
    void losingBidsPay_shouldCloseTheAuction_whenEveryChargeFailed() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        AuctionSettlementStepEntity rejected = step(AuctionSettlementStepType.LOSER_CHARGE, loserA);
        ledger.markFailed(TestOrganizations.ORG_A, rejected.getId(), "HOLD_REJECTED", UUID.randomUUID(), null);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> admin.retry(TestOrganizations.ORG_A, auction.getId(),
                "admin-1")).isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException.class);
        retries.closeSettledAuctions();
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        for (int tick = 1; tick <= 3; tick++) {
            when(clock.instant()).thenReturn(NOW.plusMinutes(5L * tick).toInstant(ZoneOffset.UTC));
            releases.dispatchDueReleases();
        }

        assertThat(step(AuctionSettlementStepType.LOSER_CHARGE, loserA).getAttempts()).isEqualTo(1);
        assertThat(step(AuctionSettlementStepType.LOSER_CHARGE, loserA).getLastError()).isEqualTo("HOLD_REJECTED");
        AuctionSettlementStepEntity exhausted = step(AuctionSettlementStepType.LOSER_CHARGE, loserB);
        assertThat(exhausted.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(exhausted.getLastError()).startsWith("RETRIES_EXHAUSTED");
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(jdbc.queryForObject("select count(*) from auction_notices where auction_id = ? and event_type = ?",
                Integer.class, auction.getId(), "AUCTION_CLOSED")).isEqualTo(1);
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: a cancellation fails every charge unsent and releases every hold")
    void losingBidsPay_cancel_shouldFailTheChargesAndReleaseEveryHold() {
        settlement.startSettlements();
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "HOLD_EXPIRED", "gone");

        assertThat(admin.cancel(TestOrganizations.ORG_A, auction.getId(), "admin-1").isApplied()).isTrue();
        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        for (Long loser : List.of(loserA, loserB)) {
            AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LOSER_CHARGE, loser);
            assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
            assertThat(charge.getLastError()).isEqualTo("AUCTION_CANCELLED");
            assertThat(charge.getAttempts()).isZero();
        }
        assertThat(loserCharges()).isEmpty();
        assertThat(commands("HOLD_RELEASE_REQUESTED")).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(winner, loserA, loserB);
        assertThat(commands("HOLD_RELEASE_REQUESTED"))
                .allSatisfy(row -> assertThat(row.getPayload()).contains("AUCTION_CANCELLED"));
        for (Long bidder : List.of(winner, loserA, loserB)) {
            accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                    command(bidder, "HOLD_RELEASE_REQUESTED").getId().toString(),
                    bids.findById(bidder).orElseThrow().getHoldId(), null, "AUCTION_CANCELLED", null, null)));
        }
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: an administrator's retry renews the winner steps but never a failed charge")
    void losingBidsPay_adminRetry_shouldNotRenewAFailedCharge() {
        settlement.startSettlements();
        AuctionSettlementStepEntity failed = step(AuctionSettlementStepType.LOSER_CHARGE, loserA);
        ledger.markFailed(TestOrganizations.ORG_A, failed.getId(), "HOLD_REJECTED", UUID.randomUUID(), null);
        hold("HOLD_REJECTED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "HOLD_EXPIRED", "gone");

        assertThat(admin.retry(TestOrganizations.ORG_A, auction.getId(), "admin-1").isApplied()).isTrue();

        AuctionSettlementStepEntity after = step(AuctionSettlementStepType.LOSER_CHARGE, loserA);
        assertThat(after.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(after.getNextAttemptAt()).isNull();
        assertThat(after.getLastError()).isEqualTo("HOLD_REJECTED");
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: one loser charged and one whose hold expired, then the auction closes")
    void losingBidsPay_shouldClose_withOneLoserChargedAndOneHoldExpired() {
        double confirmedBefore = chargeAnswers("CONFIRMED");
        double endedBefore = chargeAnswers("HOLD_ENDED");
        chargeEveryLoser();

        EventEnvelope<HoldEventDto> charged = loserHold("HOLD_CONFIRMED", chargeCommand(loserA), "hld-a", null);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        loserHold("HOLD_EXPIRED", null, "hld-b", null);

        assertThat(step(AuctionSettlementStepType.LOSER_CHARGE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.CHARGED);
        AuctionSettlementStepEntity expired = step(AuctionSettlementStepType.LOSER_CHARGE, loserB);
        assertThat(expired.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(expired.getLastError()).isEqualTo("HOLD_EXPIRED");
        assertThat(bids.findById(loserB).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bids.findById(winner).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.WINNING);
        AuctionEntity closed = auctions.findById(auction.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(commands("HOLD_RELEASE_REQUESTED")).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from auction_notices where auction_id = ? and event_type = ?",
                Integer.class, auction.getId(), "AUCTION_CLOSED")).isEqualTo(1);
        assertThat(chargeAnswers("CONFIRMED") - confirmedBefore).isEqualTo(1);
        assertThat(chargeAnswers("HOLD_ENDED") - endedBefore).isEqualTo(1);

        AuctionResultDto chargedView = results.read(closed, true, "usr-a");
        assertThat(chargedView.getOutcome()).isEqualTo(AuctionResultOutcome.LOST);
        assertThat(chargedView.getChargeStatus()).isEqualTo(AuctionResultStepStatus.CONFIRMED);
        assertThat(chargedView.getReleaseStatus()).isNull();
        assertThat(results.read(closed, true, "usr-b").getChargeStatus()).isEqualTo(AuctionResultStepStatus.FAILED);

        accounting.handle(charged);
        loserHold("HOLD_CONFIRMED", chargeCommand(loserA), "hld-a", null);
        assertThat(step(AuctionSettlementStepType.LOSER_CHARGE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.CHARGED);
        assertThat(chargeAnswers("CONFIRMED") - confirmedBefore).isEqualTo(1);
    }

    @Test
    @Tag(LOSING_BIDS_PAY)
    @DisplayName("losing bids pay: a charge rejected on an expired hold fails, releases the bid and still closes")
    void losingBidsPay_shouldClose_whenAChargeIsRejected() {
        chargeEveryLoser();

        loserHold("HOLD_REJECTED", chargeCommand(loserA), "hld-a", "HOLD_EXPIRED");
        loserHold("HOLD_REJECTED", chargeCommand(loserA), "hld-a", "HOLD_EXPIRED");
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        loserHold("HOLD_CONFIRMED", chargeCommand(loserB), "hld-b", null);

        AuctionSettlementStepEntity rejected = step(AuctionSettlementStepType.LOSER_CHARGE, loserA);
        assertThat(rejected.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(rejected.getLastError()).isEqualTo("HOLD_EXPIRED: rejected");
        assertThat(rejected.getNextAttemptAt()).isNull();
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(bids.findById(loserB).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.CHARGED);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CLOSED);
    }

    /** Runs the winner settlement and sends one charge per loser. */
    private void chargeEveryLoser() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");
        releases.dispatchDueReleases();
        assertThat(loserCharges()).hasSize(2);
    }

    private String chargeCommand(Long loser) {
        return command(loser, "HOLD_CONFIRM_REQUESTED").getId().toString();
    }

    private EventEnvelope<HoldEventDto> loserHold(String eventType, String correlationId, String holdId,
            String reason) {
        EventEnvelope<HoldEventDto> envelope = envelope(eventType, new HoldEventDto(correlationId, holdId, null,
                reason, reason == null ? null : "rejected",
                "HOLD_CONFIRMED".equals(eventType) ? new BigDecimal("40.00") : null));
        accounting.handle(envelope);
        return envelope;
    }

    private double chargeAnswers(String outcome) {
        return registry.get(AuctionLoserChargeMetrics.ANSWERS_METRIC)
                .tag(AuctionLoserChargeMetrics.OUTCOME_TAG, outcome).counter().count();
    }

    private List<OutboxEventEntity> loserCharges() {
        return commands("HOLD_CONFIRM_REQUESTED").stream()
                .filter(row -> !winner.equals(row.getAggregateId())).toList();
    }

    private void assertLosersUntouched() {
        for (Long loser : List.of(loserA, loserB)) {
            AuctionSettlementStepEntity release = step(AuctionSettlementStepType.LOSER_RELEASE, loser);
            assertThat(release.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
            assertThat(release.getAttempts()).isZero();
        }
    }

    @Test
    @DisplayName("the loser steps are untouched by the whole winner flow")
    void winnerFlow_shouldNotTouchTheLoserSteps() {
        settlement.startSettlements();
        answerConfirmed();
        itemCredited("usr-winner");

        for (Long loser : List.of(loserA, loserB)) {
            AuctionSettlementStepEntity release = step(AuctionSettlementStepType.LOSER_RELEASE, loser);
            assertThat(release.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
            assertThat(release.getAttempts()).isZero();
        }
    }

    private EventEnvelope<HoldEventDto> answerConfirmed() {
        return hold("HOLD_CONFIRMED", command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), null, null);
    }

    private EventEnvelope<HoldEventDto> hold(String eventType, String correlationId, String reason, String message) {
        EventEnvelope<HoldEventDto> envelope = envelope(eventType, new HoldEventDto(correlationId, "hld-winner", null,
                reason, message, "HOLD_CONFIRMED".equals(eventType) ? new BigDecimal("50.00") : null));
        accounting.handle(envelope);
        return envelope;
    }

    private EventEnvelope<ItemCreditedPayloadDto> itemCredited(String student) {
        EventEnvelope<ItemCreditedPayloadDto> envelope = envelope("ITEM_CREDITED", new ItemCreditedPayloadDto(student,
                COURSE_ID, "item-instance-1", "Professor shield", ItemType.SHIELD, auction.getId().toString()));
        itemCredited.handle(envelope);
        return envelope;
    }

    private <T> EventEnvelope<T> envelope(String eventType, T payload) {
        EventEnvelope<T> envelope = EventEnvelope.of(eventType, PRODUCER, payload)
                .withOrganization(TestOrganizations.ORG_A);
        eventIds.add(envelope.eventId());
        return envelope;
    }

    private AuctionSettlementStepEntity step(AuctionSettlementStepType type, Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A, type, bid).orElseThrow();
    }

    /** {@code RESOURCE_CHANGED} rows of this auction's bids (tpi-market#445). */
    private List<OutboxEventEntity> bidsSignals() {
        List<Long> auctionBids = List.of(winner, loserA, loserB);
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(row.getAggregateType()))
                .filter(row -> auctionBids.contains(row.getAggregateId()))
                .toList();
    }

    private void assertBidsSignalOfWinner(OutboxEventEntity row) {
        assertThat(row.getAggregateId()).isEqualTo(winner);
        assertThat(row.getMessageKey()).isEqualTo(COURSE_ID);
        assertThat(row.getTopic()).isEqualTo("market.events");
        assertThat(row.getPayload()).contains("\"resource\":\"market.auction-bids\"",
                "\"auction_id\":\"" + auction.getId() + "\"", "\"course_id\":\"" + COURSE_ID + "\"",
                "\"audience\":\"course_staff\"");
    }

    private OutboxEventEntity command(Long bid, String eventType) {
        return commands(eventType).stream().filter(row -> bid.equals(row.getAggregateId())).findFirst().orElse(null);
    }

    private List<OutboxEventEntity> commands(String eventType) {
        List<Long> auctionBids = List.of(winner, loserA, loserB);
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> auctionBids.contains(row.getAggregateId()))
                .toList();
    }

    private List<OutboxEventEntity> itemCommands() {
        return commands("ITEM_CONFIRMED");
    }

    private double counter(String metric, String step, String outcome) {
        var search = registry.find(metric).tag(AuctionWinnerSettlementMetrics.OUTCOME_TAG, outcome);
        if (step != null) {
            search = search.tag(AuctionWinnerSettlementMetrics.STEP_TAG, step);
        }
        return search.counter().count();
    }

    /**
     * Builds an auction already closed and evaluated: three confirmed bids, the
     * highest one stored as the winner, and its settlement registered.
     */
    private AuctionEntity evaluatedAuction(boolean losingBidsPay) {
        AuctionEntity open = new AuctionEntity();
        open.setLosingBidsPay(losingBidsPay);
        open.setOrganizationId(TestOrganizations.ORG_A);
        open.setCourseId(COURSE_ID);
        open.setCreatedBy("prof-1");
        open.setMode(AuctionMode.VISIBLE);
        open.setStatus(AuctionStatus.DRAFT);
        open.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8418-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        open.transitionTo(AuctionStatus.OPEN);
        open.setStartsAt(END.minusMinutes(60));
        open.setEndsAt(END);
        AuctionEntity saved = auctions.saveAndFlush(open);
        winner = bid(saved, "usr-winner", "hld-winner", "50.00");
        loserA = bid(saved, "usr-a", "hld-a", "40.00");
        loserB = bid(saved, "usr-b", "hld-b", "30.00");
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, saved.getId(), winner, new BigDecimal("50.00"),
                END.plusSeconds(10)));
        ledger.registerSettlement(TestOrganizations.ORG_A, saved.getId(), List.of(loserA, loserB));
        saved.closeForWinnerEvaluation(END.plusSeconds(10));
        saved.recordWinner(winner, new BigDecimal("50.00"));
        return auctions.saveAndFlush(saved);
    }

    private Long bid(AuctionEntity owner, String student, String holdId, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(owner, student, new BigDecimal(amount));
        bid.setHoldId(holdId);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bids.saveAndFlush(bid).getId();
    }
}
