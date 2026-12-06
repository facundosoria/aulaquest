package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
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
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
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
 * H2 acceptance of the settling auctions of an archived cohort (GitHub #357,
 * Task #14266), for each order between Mercado's archive and Accounting's.
 * The settlement runs with the real sweep, the real archive handler and the
 * real Accounting answer handler; the Accounting side is played by hand, as in
 * {@link AuctionWinnerSettlementAcceptanceTest}, so every order is
 * deterministic. Accounting releases every hold of an archived account by
 * itself, so a release Mercado sends afterwards answers
 * {@code HOLD_REJECTED INVALID_HOLD_STATE}.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:settling_archive_14266;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("Archived cohort ends its settling auctions by what happened first (#357, Task #14266)")
class AuctionSettlingArchiveAcceptanceTest {

    private static final UUID COHORT_ID = UUID.fromString("14266000-0000-4000-8000-000000000001");
    private static final String COURSE_ID = COHORT_ID.toString();
    private static final String PRODUCER = "tema-08-accounting-service";
    private static final String INVALID_HOLD_STATE = "INVALID_HOLD_STATE";
    private static final String RELEASE = OutboxBankHoldClient.EVENT_TYPE_RELEASE;
    private static final String CONFIRM = "HOLD_CONFIRM_REQUESTED";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final LocalDateTime NOW = END.plusMinutes(1);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @MockitoBean private Clock clock;
    /** Replaces the mock transport client, whose loopback would answer on its own. */
    @MockitoBean private BankHoldClient bankHoldClient;
    /** Replaces the mock transport publisher, whose loopback would credit the item on its own. */
    @MockitoBean private OrderEventPublisher orderEventPublisher;
    @Autowired private OutboxBankHoldClient outboxBank;
    @Autowired private OutboxOrderEventPublisher outboxItems;

    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private CoursesEventHandler courses;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private AuctionNoticeRepository notices;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private JdbcTemplate jdbc;

    private final List<UUID> accountingEvents = new ArrayList<>();
    private final List<UUID> courseEvents = new ArrayList<>();
    private AuctionEntity auction;
    private Long winner;
    private Long loserA;
    private Long loserB;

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
        // The cancellation releases each bid through the two-argument overload.
        doAnswer(call -> {
            outboxBank.releaseHold(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any());
        doAnswer(call -> {
            outboxItems.publish(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(orderEventPublisher).publish(any(), any(), any());
        auction = evaluatedAuction();
    }

    @AfterEach
    void cleanUp() {
        accountingEvents.forEach(id -> processed.deleteById(new ProcessedEventEntity.Key(TestOrganizations.ORG_A,
                ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, id)));
        courseEvents.forEach(id -> processed.deleteById(new ProcessedEventEntity.Key(TestOrganizations.ORG_A,
                ProcessedEventService.CONSUMER_COURSES_EVENTS, id)));
        List<Long> bidIds = List.of(winner, loserA, loserB);
        outbox.deleteAll(outbox.findAll().stream().filter(row -> bidIds.contains(row.getAggregateId())
                && OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())).toList());
        jdbc.update("delete from auction_hold_release_observations where hold_id in ('t14266-a', 't14266-b', "
                + "'t14266-winner')");
        jdbc.update("update auctions set winner_bid_id = null where id = ?", auction.getId());
        steps.deleteAll(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(TestOrganizations.ORG_A, auction.getId()));
        jdbc.update("delete from auction_winner_candidates where auction_id = ?", auction.getId());
        resolutions.deleteById(auction.getId());
        bids.deleteAllById(bidIds);
        notices.deleteAll(noticesOfTheAuction());
        auctions.deleteById(auction.getId());
    }

    @Test
    @DisplayName("archive before the charge: cancelled, every bid released, no charge ever sent")
    void archiveBeforeTheCharge_cancelsAndReleasesEveryBid_andTheSweepNeverCharges() {
        archive(UUID.randomUUID());
        settlement.startSettlements();

        assertThat(status()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(commands(CONFIRM)).isEmpty();
        assertReleasedWithAuctionCancelled(winner, loserA, loserB);
        assertThat(noticesOfTheAuction()).extracting(AuctionNoticeEntity::getEventType)
                .contains(AuctionNoticeType.AUCTION_CANCELLED);

        // Accounting had already released every hold of the archived accounts.
        rejectRelease(winner, "t14266-winner");
        rejectRelease(loserA, "t14266-a");
        rejectRelease(loserB, "t14266-b");

        assertThat(List.of(bidStatus(winner), bidStatus(loserA), bidStatus(loserB)))
                .containsOnly(AuctionBidStatus.RELEASED);
    }

    @Test
    @DisplayName("charge in flight, then archive, then Accounting rejects it: cancelled, never FAILED_SETTLEMENT")
    void chargeInFlight_thenArchive_thenRejection_cancelsTheAuction() {
        settlement.startSettlements();
        assertThat(status()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);

        archive(UUID.randomUUID());

        AuctionEntity flagged = auctions.findById(auction.getId()).orElseThrow();
        assertThat(flagged.getStatus()).isEqualTo(AuctionStatus.CONFIRMING_LEDGER);
        assertThat(flagged.isCancelPending()).isTrue();
        assertThat(commands(RELEASE)).isEmpty();

        String charge = command(winner, CONFIRM).getId().toString();
        answer("HOLD_REJECTED", charge, "t14266-winner", INVALID_HOLD_STATE);

        assertThat(status()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, winner).getStatus())
                .isNotEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertReleasedWithAuctionCancelled(winner, loserA, loserB);

        // A second answer about the same charge changes nothing.
        answer("HOLD_RELEASED", null, "t14266-winner", "ACCOUNT_DEACTIVATED");
        assertThat(status()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(commands(RELEASE)).hasSize(3);
        assertThat(bidStatus(winner)).isEqualTo(AuctionBidStatus.RELEASED);
    }

    @Test
    @DisplayName("charge in flight, Accounting releases the winner first, then archive: cancelled")
    void chargeInFlight_thenAccountingReleasesTheWinner_thenArchive_cancelsTheAuction() {
        settlement.startSettlements();
        answer("HOLD_RELEASED", null, "t14266-winner", "ACCOUNT_DEACTIVATED");
        assertThat(status()).isEqualTo(AuctionStatus.FAILED_SETTLEMENT);

        archive(UUID.randomUUID());

        assertThat(status()).isEqualTo(AuctionStatus.CANCELLED);
        assertReleasedWithAuctionCancelled(winner, loserA, loserB);
    }

    @Test
    @DisplayName("charge confirmed, then archive: the auction keeps settling and nothing is cancelled")
    void chargeConfirmed_thenArchive_leavesTheAuctionSettling() {
        settlement.startSettlements();
        answer("HOLD_CONFIRMED", command(winner, CONFIRM).getId().toString(), "t14266-winner", null);
        assertThat(status()).isEqualTo(AuctionStatus.CREDITING_ITEM);

        archive(UUID.randomUUID());

        AuctionEntity settling = auctions.findById(auction.getId()).orElseThrow();
        assertThat(settling.getStatus()).isEqualTo(AuctionStatus.CREDITING_ITEM);
        assertThat(settling.isCancelPending()).isFalse();
        assertThat(commands(RELEASE)).isEmpty();
    }

    @Test
    @DisplayName("a redelivered or repeated archive does not release twice")
    void repeatedArchive_releasesEachHoldOnce() {
        UUID eventId = UUID.randomUUID();
        archive(eventId);
        archive(eventId);
        archive(UUID.randomUUID());

        assertThat(status()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(commands(RELEASE)).hasSize(3);
    }

    private void archive(UUID eventId) {
        courseEvents.add(eventId);
        CourseCohortArchivedDto payload = new CourseCohortArchivedDto(COHORT_ID, UUID.randomUUID(),
                Instant.parse("2026-10-25T09:00:30Z"));
        courses.handle(new EventEnvelope<>(eventId, CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED, 1,
                Instant.now(), "course-service", payload).withOrganization(TestOrganizations.ORG_A));
    }

    private void rejectRelease(Long bid, String holdId) {
        answer("HOLD_REJECTED", command(bid, RELEASE).getId().toString(), holdId, INVALID_HOLD_STATE);
    }

    private void answer(String eventType, String correlationId, String holdId, String reason) {
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of(eventType, PRODUCER, new HoldEventDto(correlationId,
                holdId, null, reason, reason == null ? null : "by the archive",
                "HOLD_CONFIRMED".equals(eventType) ? new BigDecimal("50.00") : null))
                .withOrganization(TestOrganizations.ORG_A);
        accountingEvents.add(envelope.eventId());
        accounting.handle(envelope);
    }

    private void assertReleasedWithAuctionCancelled(Long... bidIds) {
        List<OutboxEventEntity> releases = commands(RELEASE);
        assertThat(releases).extracting(OutboxEventEntity::getAggregateId).containsExactlyInAnyOrder(bidIds);
        for (OutboxEventEntity row : releases) {
            assertThat(JSON.readTree(row.getPayload()).path("payload").path("release_reason").asText())
                    .isEqualTo("AUCTION_CANCELLED");
        }
    }

    private AuctionStatus status() {
        return auctions.findById(auction.getId()).orElseThrow().getStatus();
    }

    private AuctionBidStatus bidStatus(Long bid) {
        return bids.findById(bid).orElseThrow().getStatus();
    }

    private ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity step(AuctionSettlementStepType type,
            Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A, type, bid).orElseThrow();
    }

    private OutboxEventEntity command(Long bid, String eventType) {
        return commands(eventType).stream().filter(row -> bid.equals(row.getAggregateId())).findFirst().orElseThrow();
    }

    private List<OutboxEventEntity> commands(String eventType) {
        List<Long> auctionBids = List.of(winner, loserA, loserB);
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> auctionBids.contains(row.getAggregateId()))
                .toList();
    }

    private List<AuctionNoticeEntity> noticesOfTheAuction() {
        return notices.findAll().stream().filter(notice -> auction.getId().equals(notice.getAuctionId())).toList();
    }

    private AuctionEntity evaluatedAuction() {
        AuctionEntity open = new AuctionEntity();
        open.setOrganizationId(TestOrganizations.ORG_A);
        open.setCourseId(COURSE_ID);
        open.setCreatedBy("prof-1");
        open.setMode(AuctionMode.VISIBLE);
        open.setStatus(AuctionStatus.DRAFT);
        open.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t14266-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false).build());
        open.transitionTo(AuctionStatus.OPEN);
        open.setStartsAt(END.minusMinutes(60));
        open.setEndsAt(END);
        AuctionEntity saved = auctions.saveAndFlush(open);
        winner = bid(saved, "usr-winner", "t14266-winner", "50.00");
        loserA = bid(saved, "usr-a", "t14266-a", "40.00");
        loserB = bid(saved, "usr-b", "t14266-b", "30.00");
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, saved.getId(), winner,
                new BigDecimal("50.00"), END.plusSeconds(10)));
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
