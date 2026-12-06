package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionHoldReleaseObservationRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * H2 acceptance of the loser release (US #8397, Task #8419) with a controlled
 * clock. The Accounting side is played by hand: the commands are written to
 * the real outbox and the answers are fed to {@link AccountingHoldEventHandler},
 * so every outcome is deterministic and no synthetic loopback reply races
 * the assertions. H2 runs in PostgreSQL mode because the observation insert
 * resolves its conflict with {@code ON CONFLICT DO NOTHING}.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:loser_release_8419;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@DisplayName("Loser release dispatch and answers (Task #8419)")
class AuctionLoserReleaseAcceptanceTest {

    private static final String COURSE_ID = "T8419_LOSER_RELEASE";
    private static final String PRODUCER = "tema-08-accounting-service";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 22, 12, 0);

    @MockitoBean private Clock clock;
    /** Replaces the mock transport client, whose loopback would answer on its own. */
    @MockitoBean private BankHoldClient bankHoldClient;
    @Autowired private OutboxBankHoldClient outboxClient;

    @Autowired private AuctionLoserReleaseService releases;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AccountingHoldEventHandler accounting;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private AuctionHoldReleaseObservationRepository observations;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private MeterRegistry registry;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final List<UUID> eventIds = new ArrayList<>();
    private AuctionEntity auction;
    private Long winner;
    private Long loserA;
    private Long loserB;
    private Long loserC;

    @BeforeEach
    void setUp() {
        at(NOW);
        doAnswer(call -> {
            outboxClient.releaseHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy("PROF_8419");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.RELEASING_LOSERS);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8419-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction = auctions.saveAndFlush(auction);
        winner = bid("usr-winner", "hld-winner");
        loserA = bid("usr-a", "hld-a");
        loserB = bid("usr-b", "hld-b");
        loserC = bid("usr-c", "hld-c");
        for (Long loser : List.of(loserA, loserB, loserC)) {
            AuctionBidEntity outbid = bids.findById(loser).orElseThrow();
            outbid.setStatus(AuctionBidStatus.OUTBID);
            bids.saveAndFlush(outbid);
        }
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), winner,
                new BigDecimal("50.00"), NOW));
        ledger.registerSettlement(ORG_A, auction.getId(), List.of(loserA, loserB, loserC));
    }

    @AfterEach
    void cleanUp() {
        eventIds.forEach(id -> processed.deleteById(
                new ProcessedEventEntity.Key(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, id)));
        List<Long> bidIds = bids.findAll().stream().filter(b -> COURSE_ID.equals(b.getCourseId()))
                .map(AuctionBidEntity::getId).toList();
        outbox.deleteAll(outbox.findAll().stream().filter(row -> bidIds.contains(row.getAggregateId())
                && OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType())).toList());
        observations.deleteAllById(List.of("hld-a", "hld-b", "hld-c", "hld-winner"));
        steps.deleteAll(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId()));
        resolutions.deleteById(auction.getId());
        bids.deleteAllById(bidIds);
        auctions.deleteById(auction.getId());
    }

    @Test
    @DisplayName("one AUCTION_LOST release per loser, on the bid's account, and never for the winner")
    void dispatch_shouldWriteOneReleasePerLoser() {
        releases.dispatchDueReleases();

        List<OutboxEventEntity> commands = releaseCommands();
        assertThat(commands).hasSize(3)
                .extracting(OutboxEventEntity::getAggregateId).containsExactlyInAnyOrder(loserA, loserB, loserC);
        OutboxEventEntity first = command(loserA);
        assertThat(first.getMessageKey()).isEqualTo("usr-a:" + COURSE_ID);
        assertThat(first.getPayload()).contains("hld-a").contains("AUCTION_LOST").contains(first.getId().toString());
        for (Long loser : List.of(loserA, loserB, loserC)) {
            AuctionSettlementStepEntity step = release(loser);
            assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
            assertThat(step.getAttempts()).isEqualTo(1);
            assertThat(step.getCommandEventId()).isEqualTo(command(loser).getId());
        }
        assertThat(steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId()))
                .filteredOn(step -> step.getStepType() != AuctionSettlementStepType.LOSER_RELEASE)
                .allSatisfy(step -> assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING));
        assertThat(dispatched("DISPATCHED")).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("a rerun never sends again a step that is in flight or confirmed")
    void dispatch_shouldNotResend_onRerun() {
        releases.dispatchDueReleases();
        answerReleased(loserA);

        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(releaseCommands()).hasSize(3);
        assertThat(release(loserA).getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("partial failure: only the rejected loser stays FAILED, with no automatic retry")
    void answers_shouldFailOnlyTheRejectedLoser() {
        releases.dispatchDueReleases();

        answerReleased(loserA);
        answerRejected(loserB, "INVALID_HOLD_STATE", "cannot release");
        answerReleased(loserC);
        releases.dispatchDueReleases();

        assertThat(release(loserA).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(release(loserC).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        AuctionSettlementStepEntity failed = release(loserB);
        assertThat(failed.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(failed.getLastError()).isEqualTo("INVALID_HOLD_STATE: cannot release");
        assertThat(failed.getNextAttemptAt()).isNull();
        assertThat(releaseCommands()).as("no automatic retry").hasSize(3);
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isFalse();
    }

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED with no correlation_id confirms the step and no release is sent for it")
    void answers_shouldConfirmWithoutSecondRelease_whenAccountingReleasedOnItsOwn() {
        EventEnvelope<HoldEventDto> deactivation = handle("HOLD_RELEASED",
                new HoldEventDto(null, "hld-b", null, "ACCOUNT_DEACTIVATED", null, null));

        AuctionSettlementStepEntity confirmed = release(loserB);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(deactivation.eventId());

        releases.dispatchDueReleases();

        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserC);
    }

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED after our release was sent confirms the in-flight step")
    void answers_shouldConfirmInFlightStep_whenAccountingReleasedByHoldId() {
        releases.dispatchDueReleases();

        EventEnvelope<HoldEventDto> deactivation = handle("HOLD_RELEASED",
                new HoldEventDto(null, "hld-a", null, "ACCOUNT_DEACTIVATED", null, null));

        AuctionSettlementStepEntity confirmed = release(loserA);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(deactivation.eventId());
        assertThat(confirmed.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("a duplicated HOLD_RELEASED is idempotent")
    void answers_shouldBeIdempotent_whenReleasedIsDuplicated() {
        releases.dispatchDueReleases();
        EventEnvelope<HoldEventDto> answer = answerReleased(loserA);
        Long version = release(loserA).getVersion();

        accounting.handle(answer);
        answerReleased(loserA);

        AuctionSettlementStepEntity step = release(loserA);
        assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(step.getAnswerEventId()).isEqualTo(answer.eventId());
        assertThat(step.getVersion()).isEqualTo(version);
    }

    @Test
    @DisplayName("a rejection correlated to another release command never fails the current step")
    void answers_shouldIgnoreRejection_whenAnotherCommandIsCorrelated() {
        releases.dispatchDueReleases();
        UUID currentCommand = release(loserA).getCommandEventId();
        UUID otherCommand = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                outboxClient.releaseHold(SagaRouting.auctionBid(loserA, "usr-a", COURSE_ID, ORG_A),
                        new BankHoldReleaseRequestDto(null, holdOf(loserA), BankHoldReleaseReason.AUCTION_LOST),
                        otherCommand));

        handle("HOLD_REJECTED", new HoldEventDto(otherCommand.toString(), holdOf(loserA), null,
                "INVALID_HOLD_STATE", "another command", null));

        AuctionSettlementStepEntity unchanged = release(loserA);
        assertThat(unchanged.getStatus()).isEqualTo(AuctionSettlementStepStatus.IN_FLIGHT);
        assertThat(unchanged.getCommandEventId()).isEqualTo(currentCommand);
        assertThat(unchanged.getAnswerEventId()).isNull();
        assertThat(unchanged.getNextAttemptAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @Test
    @DisplayName("a late rejection after the confirmation never reverts the step")
    void answers_shouldKeepConfirmed_whenRejectionArrivesLate() {
        releases.dispatchDueReleases();
        answerReleased(loserA);

        answerRejected(loserA, "INVALID_HOLD_STATE", "late");

        assertThat(release(loserA).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    @DisplayName("a late answer after the auction was cancelled is recorded without reopening it")
    void answers_shouldRecordLateAnswer_withoutReopeningACancelledAuction() {
        releases.dispatchDueReleases();
        jdbc.update("update auctions set status = 'CANCELLED', version = version + 1 where id = ?",
                auction.getId());

        answerReleased(loserA);

        assertThat(release(loserA).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.CANCELLED);
    }

    @Test
    @DisplayName("a release observed before the step exists confirms the step on dispatch, with no second release")
    void dispatch_shouldConfirmFromObservation_whenReleaseArrivedBeforeTheStep() {
        steps.delete(release(loserC));
        steps.flush();
        EventEnvelope<HoldEventDto> expiry = handle("HOLD_RELEASED",
                new HoldEventDto(null, "hld-c", null, "ACCOUNT_DEACTIVATED", null, null));
        assertThat(observations.findById("hld-c")).get()
                .extracting(AuctionHoldReleaseObservationEntity::getEventId).isEqualTo(expiry.eventId());
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loserC, "hld-c", NOW));

        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(loserC);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB);
    }

    @Test
    @DisplayName("a second release event for the same hold keeps the first observation")
    void answers_shouldKeepFirstObservation_whenReleaseIsObservedTwice() {
        steps.delete(release(loserC));
        steps.flush();
        EventEnvelope<HoldEventDto> first = handle("HOLD_RELEASED",
                new HoldEventDto(null, "hld-c", null, "ACCOUNT_DEACTIVATED", null, null));
        handle("HOLD_RELEASED", new HoldEventDto(null, "hld-c", null, "HOLD_EXPIRED", null, null));

        assertThat(observations.findAll()).filteredOn(o -> "hld-c".equals(o.getHoldId())).hasSize(1)
                .first().extracting(AuctionHoldReleaseObservationEntity::getEventId).isEqualTo(first.eventId());
    }

    @Test
    @DisplayName("our confirmed release also moves the real bid to RELEASED, once, and a duplicate changes nothing")
    void answers_shouldReleaseTheBidOnce_whenOurReleaseIsConfirmed() {
        releases.dispatchDueReleases();
        EventEnvelope<HoldEventDto> answer = answerReleased(loserA);

        assertThat(bids.findById(loserA).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(release(loserA).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        Long bidVersion = bids.findById(loserA).orElseThrow().getVersion();
        Long stepVersion = release(loserA).getVersion();

        accounting.handle(answer);
        releases.dispatchDueReleases();

        assertThat(bids.findById(loserA).orElseThrow().getVersion()).isEqualTo(bidVersion);
        assertThat(release(loserA).getVersion()).isEqualTo(stepVersion);
        assertThat(releaseCommands().stream().filter(row -> loserA.equals(row.getAggregateId())).count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a rejection of our release never reaches the bid as a create or increase rejection")
    void answers_shouldLeaveTheBidUntouched_whenOurReleaseIsRejected() {
        releases.dispatchDueReleases();

        answerRejected(loserB, "INVALID_HOLD_STATE", "cannot release");

        AuctionBidEntity bid = bids.findById(loserB).orElseThrow();
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
        assertThat(bid.getHoldId()).isEqualTo("hld-b");
        assertThat(release(loserB).getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
    }

    @Test
    @DisplayName("a release Accounting made first leaves the bid RELEASED yet its step is confirmed, not failed")
    void dispatch_shouldConfirmNotFail_whenAccountingReleasedAndTheBidIsReleased() {
        handle("HOLD_RELEASED", new HoldEventDto(null, "hld-c", null, "ACCOUNT_DEACTIVATED", null, null));
        assertThat(bids.findById(loserC).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);

        releases.dispatchDueReleases();

        assertThat(release(loserC).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(loserC);
    }

    @Test
    @DisplayName("a loser whose bid has no hold sends nothing and is reported as failed")
    void dispatch_shouldMarkFailed_whenBidHasNoHold() {
        AuctionBidEntity bid = bids.findById(loserC).orElseThrow();
        bid.setHoldId(null);
        bids.saveAndFlush(bid);

        releases.dispatchDueReleases();

        AuctionSettlementStepEntity failed = release(loserC);
        assertThat(failed.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(failed.getLastError()).isEqualTo("BID_HAS_NO_HOLD");
        assertThat(failed.getNextAttemptAt()).isNull();
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB);
    }

    @Test
    @DisplayName("HOLD_EXPIRED with no correlation_id before dispatch confirms the loser step, releases the bid, sends nothing")
    void expiry_shouldConfirmWithoutRelease_whenItArrivesBeforeDispatch() {
        EventEnvelope<HoldEventDto> expiry = handle("HOLD_EXPIRED", new HoldEventDto(null, "hld-b", null, null, null, null));

        AuctionSettlementStepEntity confirmed = release(loserB);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(bids.findById(loserB).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
        assertThat(observations.findById("hld-b")).get()
                .extracting(AuctionHoldReleaseObservationEntity::getReason)
                .isEqualTo(AuctionHoldReleaseObservationEntity.EXPIRED_REASON);

        releases.dispatchDueReleases();

        assertThat(release(loserB).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserC);
    }

    @Test
    @DisplayName("a correlated HOLD_EXPIRED while our release is in flight confirms the step")
    void expiry_shouldConfirmInFlightStep_whenCorrelatedToOurRelease() {
        releases.dispatchDueReleases();

        EventEnvelope<HoldEventDto> expiry = handle("HOLD_EXPIRED",
                new HoldEventDto(command(loserA).getId().toString(), "hld-a", null, null, null, null));

        AuctionSettlementStepEntity confirmed = release(loserA);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(confirmed.getAttempts()).isEqualTo(1);
        assertThat(releaseCommands().stream().filter(row -> loserA.equals(row.getAggregateId())).count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("an expiry observed before the step exists confirms the step on dispatch, with no release sent")
    void expiry_shouldConfirmFromObservation_whenItArrivedBeforeRegistration() {
        steps.delete(release(loserC));
        steps.flush();
        EventEnvelope<HoldEventDto> expiry = handle("HOLD_EXPIRED", new HoldEventDto(null, "hld-c", null, null, null, null));
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loserC, "hld-c", NOW));

        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(loserC);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .containsExactlyInAnyOrder(loserA, loserB);
    }

    @Test
    @DisplayName("a step failed as BID_ALREADY_RELEASED is confirmed, not left in error, once its hold has an expiry")
    void expiry_shouldConfirmAFailedAlreadyReleasedStep_whenAnExpiryObservationExists() {
        AuctionBidEntity released = bids.findById(loserC).orElseThrow();
        released.setStatus(AuctionBidStatus.RELEASED);
        bids.saveAndFlush(released);
        releases.dispatchDueReleases();
        assertThat(release(loserC).getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(release(loserC).getLastError()).isEqualTo("BID_ALREADY_RELEASED");
        UUID expiryEvent = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> observations.insertIfAbsent(ORG_A, "hld-c",
                loserC, expiryEvent, AuctionHoldReleaseObservationEntity.EXPIRED_REASON, NOW));

        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(loserC);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiryEvent);
        assertThat(releaseCommands()).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(loserC);
    }

    @Test
    @DisplayName("a step failed as BID_ALREADY_RELEASED with no expiry observation stays failed")
    void expiry_shouldLeaveAFailedAlreadyReleasedStep_whenThereIsNoExpiry() {
        AuctionBidEntity released = bids.findById(loserC).orElseThrow();
        released.setStatus(AuctionBidStatus.RELEASED);
        bids.saveAndFlush(released);

        releases.dispatchDueReleases();
        releases.dispatchDueReleases();

        assertThat(release(loserC).getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(release(loserC).getLastError()).isEqualTo("BID_ALREADY_RELEASED");
    }

    @Test
    @DisplayName("an expired winner hold changes none of the winner's steps")
    void expiry_shouldNotTouchWinnerSteps_whenTheWinnerHoldExpires() {
        List<AuctionSettlementStepEntity> before = steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId());

        handle("HOLD_EXPIRED", new HoldEventDto(null, "hld-winner", null, null, null, null));

        List<AuctionSettlementStepEntity> after = steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId());
        assertThat(after).extracting(AuctionSettlementStepEntity::getId, AuctionSettlementStepEntity::getStatus,
                AuctionSettlementStepEntity::getVersion)
                .containsExactlyElementsOf(before.stream().map(step -> org.assertj.core.api.Assertions.tuple(
                        step.getId(), step.getStatus(), step.getVersion())).toList());
        assertThat(steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, winner)).isEmpty();
    }

    private EventEnvelope<HoldEventDto> answerReleased(Long bid) {
        return handle("HOLD_RELEASED", new HoldEventDto(command(bid).getId().toString(), holdOf(bid), null, null,
                null, null));
    }

    private EventEnvelope<HoldEventDto> answerRejected(Long bid, String reason, String message) {
        return handle("HOLD_REJECTED", new HoldEventDto(command(bid).getId().toString(), holdOf(bid), null, reason,
                message, null));
    }

    private EventEnvelope<HoldEventDto> handle(String eventType, HoldEventDto payload) {
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of(eventType, PRODUCER, payload).withOrganization(ORG_A);
        eventIds.add(envelope.eventId());
        accounting.handle(envelope);
        return envelope;
    }

    private String holdOf(Long bid) {
        return bids.findById(bid).orElseThrow().getHoldId();
    }

    private AuctionSettlementStepEntity release(Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, bid).orElseThrow();
    }

    private OutboxEventEntity command(Long bid) {
        return releaseCommands().stream().filter(row -> bid.equals(row.getAggregateId())).findFirst().orElseThrow();
    }

    private List<OutboxEventEntity> releaseCommands() {
        List<Long> auctionBids = List.of(winner, loserA, loserB, loserC);
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> "HOLD_RELEASE_REQUESTED".equals(row.getEventType()))
                .filter(row -> auctionBids.contains(row.getAggregateId()))
                .toList();
    }

    private double dispatched(String outcome) {
        return registry.get(AuctionLoserReleaseMetrics.DISPATCHED_METRIC)
                .tag(AuctionLoserReleaseMetrics.OUTCOME_TAG, outcome).counter().count();
    }

    private Long bid(String studentId, String holdId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal("50.00"));
        bid.setHoldId(holdId);
        return bids.saveAndFlush(bid).getId();
    }

    private void at(LocalDateTime now) {
        Instant instant = now.toInstant(ZoneOffset.UTC);
        when(clock.instant()).thenReturn(instant);
    }
}
