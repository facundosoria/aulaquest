package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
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
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * Winner settlement of an auction whose winner and one loser entered again after withdrawing a bid. Each
 * re-entry is its own bid row with its own Accounting {@code order_id} ({@code hold_order_id}), and the
 * order id must reach Accounting exactly as the row's hold was created: the expiry extension and the
 * {@code ITEM_CONFIRMED} use it, the {@code ITEM_CREDITED} and {@code ITEM_CREDIT_FAILED} answers are
 * resolved back to the winner by it, and the re-entered loser is released by its own hold. Accounting is
 * played by hand through the real outbox, as in {@link AuctionWinnerSettlementAcceptanceTest}.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:reentry_settlement;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("Settlement of re-entered bids: the order id follows the bid row")
class AuctionReEntrySettlementAcceptanceTest {

    private static final String COURSE_ID = "REENTRY_SETTLEMENT";
    private static final String PRODUCER = "tema-08-accounting-service";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusMinutes(1);

    @MockitoBean private Clock clock;
    @MockitoBean private BankHoldClient bankHoldClient;
    @MockitoBean private OrderEventPublisher orderEventPublisher;
    @Autowired private OutboxBankHoldClient outboxBank;
    @Autowired private OutboxOrderEventPublisher outboxItems;

    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private AuctionLoserReleaseService releases;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private AccountingItemCreditedEventHandler itemCredited;
    @Autowired private AccountingItemCreditFailedEventHandler itemCreditFailed;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private JdbcTemplate jdbc;

    private final List<UUID> eventIds = new ArrayList<>();
    private AuctionEntity auction;
    private Long winner;
    private Long loserA;
    private Long loserB;
    private Long oldWinnerRow;
    private Long oldLoserRow;

    @BeforeEach
    void setUp() {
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
        auction = evaluatedAuction();
    }

    @AfterEach
    void cleanUp() {
        eventIds.forEach(id -> processed.deleteById(new ProcessedEventEntity.Key(TestOrganizations.ORG_A,
                ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, id)));
        List<Long> bidIds = bids.findAll().stream().filter(b -> COURSE_ID.equals(b.getCourseId()))
                .map(AuctionBidEntity::getId).toList();
        outbox.deleteAll(outbox.findAll().stream().filter(row -> bidIds.contains(row.getAggregateId())
                && OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())).toList());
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
    @DisplayName("the winner hold extension is sent with the auction id and again with the bid's own order id")
    void start_shouldExtendTheWinnerHoldWithTheAuctionIdAndWithItsHoldOrderId() {
        settlement.startSettlements();

        assertThat(commands("HOLD_EXPIRY_EXTEND_REQUESTED")).hasSize(2)
                .allSatisfy(extension -> assertThat(extension.getAggregateId()).isEqualTo(winner));
        assertThat(commands("HOLD_EXPIRY_EXTEND_REQUESTED")).extracting(OutboxEventEntity::getPayload)
                .anySatisfy(payload -> assertThat(payload).contains("\"order_id\":\"" + auction.getId() + "\""))
                .anySatisfy(payload -> assertThat(payload)
                        .contains("\"order_id\":\"" + holdOrderIdOf(winner) + "\""));
        assertThat(holdOrderIdOf(winner)).isNotEqualTo(auction.getId());
        assertThat(command(winner, "HOLD_CONFIRM_REQUESTED").getPayload()).contains("hld-winner");
    }

    @Test
    @DisplayName("two HOLDS_EXPIRY_EXTENDED answers on the winner's routing change nothing and do not block the charge")
    void twoExtensionAnswers_shouldBeIgnored_andTheChargeStillSettles() {
        settlement.startSettlements();
        for (OutboxEventEntity extension : commands("HOLD_EXPIRY_EXTEND_REQUESTED")) {
            accounting.handleHoldsExpiryExtended(envelope("HOLDS_EXPIRY_EXTENDED",
                    new ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto(extension.getId().toString(),
                            holdOrderIdOf(winner).toString(), java.util.List.of("hld-winner"))));
        }

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(itemCommands()).isEmpty();
        answerConfirmed();
        assertThat(itemCommands()).hasSize(1);
    }

    @Test
    @DisplayName("a re-entered loser whose hold already expired is resolved by the observation, not released again")
    void reEnteredLoser_withAnExpiredHold_isTerminal_andSettlementIsNotStalled() {
        settlement.startSettlements();
        answerConfirmed();
        credited("usr-winner", holdOrderIdOf(winner).toString());
        accounting.handle(envelope("HOLD_EXPIRED", new HoldEventDto(null, "hld-a", null, null, null, null)));

        releases.dispatchDueReleases();

        assertThat(commands("HOLD_RELEASE_REQUESTED")).extracting(OutboxEventEntity::getAggregateId)
                .containsExactly(loserB);
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).isResolved()).isTrue();
        accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(
                command(loserB, "HOLD_RELEASE_REQUESTED").getId().toString(), "hld-b", null, "AUCTION_LOST", null,
                null)));
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CLOSED);
    }

    @Test
    @DisplayName("ITEM_CONFIRMED carries the hold order id of the winning bid as order_id")
    void confirmed_shouldDeliverThePrizeWithTheHoldOrderIdOfTheWinningBid() {
        settlement.startSettlements();

        answerConfirmed();

        assertThat(itemCommands()).singleElement().satisfies(item -> {
            assertThat(item.getAggregateId()).isEqualTo(winner);
            assertThat(item.getPayload()).contains("\"order_id\":\"" + holdOrderIdOf(winner) + "\"")
                    .doesNotContain("\"order_id\":\"" + auction.getId() + "\"")
                    .contains("\"student_id\":\"usr-winner\"");
        });
    }

    @Test
    @DisplayName("ITEM_CREDITED answered with the hold order id resolves the re-entered winner")
    void credited_shouldResolveTheReEnteredWinnerByItsHoldOrderId() {
        settlement.startSettlements();
        answerConfirmed();

        EventEnvelope<ItemCreditedPayloadDto> answer = credited("usr-winner", holdOrderIdOf(winner).toString());

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, winner);
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(credit.getAnswerEventId()).isEqualTo(answer.eventId());
    }

    @Test
    @DisplayName("ITEM_CREDITED answered with the auction id still resolves the winner, as before")
    void credited_shouldStillResolveTheWinnerByTheAuctionId() {
        settlement.startSettlements();
        answerConfirmed();

        credited("usr-winner", auction.getId().toString());

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.RELEASING_LOSERS);
    }

    @Test
    @DisplayName("ITEM_CREDITED with the winner's hold order id but another student is not the winner's")
    void credited_shouldIgnoreAnotherStudent_evenWithTheWinnersHoldOrderId() {
        settlement.startSettlements();
        answerConfirmed();

        credited("usr-a", holdOrderIdOf(winner).toString());

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, winner).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
    }

    @Test
    @DisplayName("ITEM_CREDITED with the hold order id of a bid that did not win is not the winner's")
    void credited_shouldIgnoreTheHoldOrderIdOfALosingBid() {
        settlement.startSettlements();
        answerConfirmed();

        credited("usr-a", holdOrderIdOf(loserA).toString());

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.CREDITING_ITEM);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED answered with the hold order id fails the settlement of the re-entered winner")
    void creditFailed_shouldResolveTheReEnteredWinnerByItsHoldOrderId() {
        settlement.startSettlements();
        answerConfirmed();

        EventEnvelope<ItemCreditFailedPayloadDto> answer = envelope("ITEM_CREDIT_FAILED",
                new ItemCreditFailedPayloadDto("usr-winner", COURSE_ID, holdOrderIdOf(winner).toString(),
                        "INVENTORY_CAPACITY_EXCEEDED", "full"));
        itemCreditFailed.handle(answer);

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.FAILED_SETTLEMENT);
        AuctionSettlementStepEntity credit = step(AuctionSettlementStepType.ITEM_CREDIT, winner);
        assertThat(credit.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(credit.getLastError()).isEqualTo("INVENTORY_CAPACITY_EXCEEDED");
    }

    @Test
    @DisplayName("the re-entered loser gets its coins back through the existing release path, by its own hold")
    void reEnteredLoser_isReleasedByItsOwnHold_andTheWithdrawnRowIsLeftAlone() {
        settlement.startSettlements();
        answerConfirmed();
        credited("usr-winner", holdOrderIdOf(winner).toString());

        releases.dispatchDueReleases();

        assertThat(commands("HOLD_RELEASE_REQUESTED")).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB)
                .doesNotContain(oldWinnerRow, oldLoserRow);
        OutboxEventEntity release = command(loserA, "HOLD_RELEASE_REQUESTED");
        assertThat(release.getPayload()).contains("hld-a").doesNotContain("hld-old-a");
        accounting.handle(envelope("HOLD_RELEASED", new HoldEventDto(release.getId().toString(), "hld-a", null,
                "AUCTION_LOST", null, null)));
        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(step(AuctionSettlementStepType.LOSER_RELEASE, loserA).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(bids.findById(oldLoserRow).orElseThrow().getHoldId()).isEqualTo("hld-old-a");
    }

    private UUID holdOrderIdOf(Long bid) {
        return bids.findById(bid).orElseThrow().getHoldOrderId();
    }

    private EventEnvelope<HoldEventDto> answerConfirmed() {
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_CONFIRMED", new HoldEventDto(
                command(winner, "HOLD_CONFIRM_REQUESTED").getId().toString(), "hld-winner", null, null, null,
                new BigDecimal("50.00")));
        accounting.handle(envelope);
        return envelope;
    }

    private EventEnvelope<ItemCreditedPayloadDto> credited(String student, String sourceReferenceId) {
        EventEnvelope<ItemCreditedPayloadDto> envelope = envelope("ITEM_CREDITED", new ItemCreditedPayloadDto(student,
                COURSE_ID, "item-instance-1", "Professor shield", ItemType.SHIELD, sourceReferenceId));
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

    private OutboxEventEntity command(Long bid, String eventType) {
        return commands(eventType).stream().filter(row -> bid.equals(row.getAggregateId())).findFirst().orElse(null);
    }

    private List<OutboxEventEntity> commands(String eventType) {
        List<Long> courseBids = bids.findAll().stream().filter(b -> COURSE_ID.equals(b.getCourseId()))
                .map(AuctionBidEntity::getId).toList();
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> courseBids.contains(row.getAggregateId()))
                .toList();
    }

    private List<OutboxEventEntity> itemCommands() {
        return commands("ITEM_CONFIRMED");
    }

    /**
     * Builds an auction already closed and evaluated whose winner and one loser are re-entries: each of them
     * has an older withdrawn and released row with the auction id as its order id, and a live row with its
     * own order id. The other loser bid once.
     */
    private AuctionEntity evaluatedAuction() {
        AuctionEntity open = new AuctionEntity();
        open.setAllowRebidAfterWithdrawal(true);
        open.setOrganizationId(TestOrganizations.ORG_A);
        open.setCourseId(COURSE_ID);
        open.setCreatedBy("prof-1");
        open.setMode(AuctionMode.BLIND);
        open.setStatus(AuctionStatus.DRAFT);
        open.setItemSnapshot(AuctionItemSnapshot.builder().templateId("reentry-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false).build());
        open.transitionTo(AuctionStatus.OPEN);
        open.setStartsAt(END.minusMinutes(60));
        open.setEndsAt(END);
        AuctionEntity saved = auctions.saveAndFlush(open);
        oldWinnerRow = withdrawnRow(saved, "usr-winner", "hld-old-winner", "45.00");
        oldLoserRow = withdrawnRow(saved, "usr-a", "hld-old-a", "35.00");
        winner = liveRow(AuctionBidEntity.reenter(saved, "usr-winner", new BigDecimal("50.00")), "hld-winner");
        loserA = liveRow(AuctionBidEntity.reenter(saved, "usr-a", new BigDecimal("40.00")), "hld-a");
        loserB = liveRow(AuctionBidEntity.place(saved, "usr-b", new BigDecimal("30.00")), "hld-b");
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, saved.getId(), winner,
                new BigDecimal("50.00"), END.plusSeconds(10)));
        ledger.registerSettlement(TestOrganizations.ORG_A, saved.getId(), List.of(loserA, loserB));
        saved.closeForWinnerEvaluation(END.plusSeconds(10));
        saved.recordWinner(winner, new BigDecimal("50.00"));
        return auctions.saveAndFlush(saved);
    }

    private Long withdrawnRow(AuctionEntity owner, String student, String holdId, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(owner, student, new BigDecimal(amount));
        bid.setHoldId(holdId);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.withdraw(END.minusMinutes(30));
        bid.setStatus(AuctionBidStatus.RELEASED);
        return bids.saveAndFlush(bid).getId();
    }

    private Long liveRow(AuctionBidEntity bid, String holdId) {
        bid.setHoldId(holdId);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bids.saveAndFlush(bid).getId();
    }
}
