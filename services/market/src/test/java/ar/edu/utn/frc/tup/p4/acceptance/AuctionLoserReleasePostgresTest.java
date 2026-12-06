package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AuctionLoserReleaseAnswerHandler;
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
import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * US #8397 Task #8419 loser release on PostgreSQL 16 with the Flyway schema:
 * the confirmation rules of the table accept every path of the answers,
 * concurrent sweeps never send two releases for one loser, and a partial
 * failure leaves only the rejected loser failed. The Accounting side is
 * played by hand over the real outbox.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Loser release on PostgreSQL")
class AuctionLoserReleasePostgresTest {

    private static final String PRODUCER = "tema-08-accounting-service";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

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
    @Autowired private OutboxEventRepository outbox;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private AuctionLoserReleaseAnswerHandler answers;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuctionHoldReleaseObservationRepository observations;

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
    @DisplayName("Partial failure: the rejected loser stays FAILED, the others are confirmed, no second release")
    void partialFailure_should_failOnlyTheRejectedLoser() {
        Settlement settlement = settlement();
        releases.dispatchDueReleases();

        answer(settlement, "HOLD_RELEASED", settlement.losers().get(0), null, null);
        answer(settlement, "HOLD_REJECTED", settlement.losers().get(1), "INVALID_HOLD_STATE", "cannot release");
        answer(settlement, "HOLD_RELEASED", settlement.losers().get(2), null, null);
        releases.dispatchDueReleases();

        assertThat(release(settlement.losers().get(0)).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(release(settlement.losers().get(2)).getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        AuctionSettlementStepEntity failed = release(settlement.losers().get(1));
        assertThat(failed.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(failed.getNextAttemptAt()).isNull();
        assertThat(commands(settlement)).hasSize(3);
    }

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED with no correlation_id confirms the step before any release is sent")
    void deactivation_should_confirmWithoutSendingARelease() {
        Settlement settlement = settlement();
        Long deactivated = settlement.losers().get(0);

        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of("HOLD_RELEASED", PRODUCER,
                new HoldEventDto(null, holdOf(deactivated), null, "ACCOUNT_DEACTIVATED", null, null)).withOrganization(ORG_A);
        accounting.handle(envelope);
        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(deactivated);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(envelope.eventId());
        assertThat(confirmed.getAttempts()).isEqualTo(1);
        assertThat(confirmed.getCommandEventId()).isEqualTo(envelope.eventId());
        assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(deactivated).hasSize(2);
    }

    @Test
    @DisplayName("Concurrent sweeps send exactly one release per loser")
    void concurrentSweeps_should_sendOneReleasePerLoser() throws Exception {
        Settlement settlement = settlement();
        String contestedHold = holdOf(settlement.losers().get(0));
        CountDownLatch firstOwnsLock = new CountDownLatch(1);
        CountDownLatch letFirstGo = new CountDownLatch(1);
        doAnswer(call -> {
            BankHoldReleaseRequestDto request = call.getArgument(1);
            if (contestedHold.equals(request.holdId())) {
                firstOwnsLock.countDown();
                awaitOrFail(letFirstGo);
            }
            outboxClient.releaseHold(call.getArgument(0), request, call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());

        CompletableFuture<Void> first = CompletableFuture.runAsync(releases::dispatchDueReleases);
        try {
            awaitOrFail(firstOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> second = CompletableFuture.runAsync(releases::dispatchDueReleases);
            awaitBlockedOrDone(second, blockedBefore);
            assertThat(second).as("the second sweep waits for the bid lock").isNotDone();
            letFirstGo.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            letFirstGo.countDown();
        }

        assertThat(commands(settlement)).hasSize(3)
                .extracting(OutboxEventEntity::getAggregateId).containsExactlyInAnyOrderElementsOf(settlement.losers());
        settlement.losers().forEach(loser -> assertThat(release(loser).getAttempts()).isEqualTo(1));
    }

    @Test
    @DisplayName("An answer waits for the bid lock held by a dispatch, then confirms the step it sent")
    void answer_shouldWaitForDispatch_thenConfirmTheSentStep() throws Exception {
        Settlement settlement = settlement();
        Long loser = settlement.losers().get(0);
        String hold = holdOf(loser);
        CountDownLatch dispatchOwnsLock = new CountDownLatch(1);
        CountDownLatch letDispatchCommit = new CountDownLatch(1);
        doAnswer(call -> {
            BankHoldReleaseRequestDto request = call.getArgument(1);
            if (hold.equals(request.holdId())) {
                dispatchOwnsLock.countDown();
                awaitOrFail(letDispatchCommit);
            }
            outboxClient.releaseHold(call.getArgument(0), request, call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        EventEnvelope<HoldEventDto> answer = EventEnvelope.of("HOLD_RELEASED", PRODUCER,
                new HoldEventDto(null, hold, null, "ACCOUNT_DEACTIVATED", null, null)).withOrganization(ORG_A);

        CompletableFuture<Void> sweep = CompletableFuture.runAsync(releases::dispatchDueReleases);
        try {
            awaitOrFail(dispatchOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> accountingAnswer = CompletableFuture.runAsync(() -> accounting.handle(answer));
            awaitBlockedOrDone(accountingAnswer, blockedBefore);
            assertThat(accountingAnswer).as("the answer waits for the bid lock").isNotDone();
            letDispatchCommit.countDown();
            sweep.get(30, TimeUnit.SECONDS);
            accountingAnswer.get(30, TimeUnit.SECONDS);
        } finally {
            letDispatchCommit.countDown();
        }

        OutboxEventEntity command = commands(settlement).stream()
                .filter(row -> loser.equals(row.getAggregateId())).findFirst().orElseThrow();
        assertThat(commands(settlement).stream().filter(row -> loser.equals(row.getAggregateId())).count())
                .isEqualTo(1);
        AuctionSettlementStepEntity confirmed = release(loser);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(answer.eventId());
        assertThat(confirmed.getCommandEventId()).isEqualTo(command.getId());
        assertThat(confirmed.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A dispatch waits for the bid lock held by an answer, then confirms from the observation")
    void dispatch_shouldWaitForAnswer_thenConfirmFromObservationWithoutCommand() throws Exception {
        Settlement settlement = settlement();
        Long loser = settlement.losers().get(0);
        UUID answerEvent = UUID.randomUUID();
        CountDownLatch answerOwnsLock = new CountDownLatch(1);
        CountDownLatch letAnswerCommit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> answer = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        answers.applyReleased(ORG_A, loser, holdOf(loser), answerEvent, "ACCOUNT_DEACTIVATED");
                        answerOwnsLock.countDown();
                        awaitOrFail(letAnswerCommit);
                    }));
            awaitOrFail(answerOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> sweep = CompletableFuture.runAsync(releases::dispatchDueReleases);
            awaitBlockedOrDone(sweep, blockedBefore);
            assertThat(sweep).as("the dispatch waits for the bid lock").isNotDone();
            letAnswerCommit.countDown();
            answer.get(30, TimeUnit.SECONDS);
            sweep.get(30, TimeUnit.SECONDS);
        } finally {
            letAnswerCommit.countDown();
            executor.shutdownNow();
        }

        assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(loser).hasSize(2);
        AuctionSettlementStepEntity confirmed = release(loser);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(answerEvent);
        assertThat(confirmed.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("An expiry waits for the bid lock held by a dispatch, then confirms the step it sent")
    void expiry_shouldWaitForDispatch_thenConfirmTheSentStep() throws Exception {
        Settlement settlement = settlement();
        Long loser = settlement.losers().get(0);
        String hold = holdOf(loser);
        CountDownLatch dispatchOwnsLock = new CountDownLatch(1);
        CountDownLatch letDispatchCommit = new CountDownLatch(1);
        doAnswer(call -> {
            BankHoldReleaseRequestDto request = call.getArgument(1);
            if (hold.equals(request.holdId())) {
                dispatchOwnsLock.countDown();
                awaitOrFail(letDispatchCommit);
            }
            outboxClient.releaseHold(call.getArgument(0), request, call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        EventEnvelope<HoldEventDto> expiry = EventEnvelope.of("HOLD_EXPIRED", PRODUCER,
                new HoldEventDto(null, hold, null, null, null, null)).withOrganization(ORG_A);

        CompletableFuture<Void> sweep = CompletableFuture.runAsync(releases::dispatchDueReleases);
        try {
            awaitOrFail(dispatchOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> accountingExpiry = CompletableFuture.runAsync(() -> accounting.handle(expiry));
            awaitBlockedOrDone(accountingExpiry, blockedBefore);
            assertThat(accountingExpiry).as("the expiry waits for the bid lock").isNotDone();
            letDispatchCommit.countDown();
            sweep.get(30, TimeUnit.SECONDS);
            accountingExpiry.get(30, TimeUnit.SECONDS);
        } finally {
            letDispatchCommit.countDown();
        }

        assertThat(commands(settlement).stream().filter(row -> loser.equals(row.getAggregateId())).count())
                .isEqualTo(1);
        AuctionSettlementStepEntity confirmed = release(loser);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiry.eventId());
        assertThat(confirmed.getAttempts()).isEqualTo(1);
        assertThat(observations.findById(hold)).get().extracting(o -> o.getReason())
                .isEqualTo(AuctionHoldReleaseObservationEntity.EXPIRED_REASON);
    }

    @Test
    @DisplayName("A dispatch waits for the bid lock held by an expiry, then confirms from it with no command")
    void dispatch_shouldWaitForExpiry_thenConfirmFromObservationWithoutCommand() throws Exception {
        Settlement settlement = settlement();
        Long loser = settlement.losers().get(0);
        UUID expiryEvent = UUID.randomUUID();
        CountDownLatch expiryOwnsLock = new CountDownLatch(1);
        CountDownLatch letExpiryCommit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> expiry = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        answers.applyExpired(ORG_A, loser, holdOf(loser), expiryEvent);
                        expiryOwnsLock.countDown();
                        awaitOrFail(letExpiryCommit);
                    }));
            awaitOrFail(expiryOwnsLock);
            int blockedBefore = blockedSessions();
            CompletableFuture<Void> sweep = CompletableFuture.runAsync(releases::dispatchDueReleases);
            awaitBlockedOrDone(sweep, blockedBefore);
            assertThat(sweep).as("the dispatch waits for the bid lock").isNotDone();
            letExpiryCommit.countDown();
            expiry.get(30, TimeUnit.SECONDS);
            sweep.get(30, TimeUnit.SECONDS);
        } finally {
            letExpiryCommit.countDown();
            executor.shutdownNow();
        }

        assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(loser).hasSize(2);
        AuctionSettlementStepEntity confirmed = release(loser);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiryEvent);
        assertThat(confirmed.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("A step failed as BID_ALREADY_RELEASED is confirmed once its hold has an expiry observation")
    void failedAlreadyReleasedStep_shouldBeConfirmed_whenAnExpiryIsObserved() {
        Settlement settlement = settlement();
        Long loser = settlement.losers().get(0);
        AuctionBidEntity bid = bids.findById(loser).orElseThrow();
        bid.setStatus(AuctionBidStatus.RELEASED);
        bids.saveAndFlush(bid);
        releases.dispatchDueReleases();
        assertThat(release(loser).getLastError()).isEqualTo("BID_ALREADY_RELEASED");
        UUID expiryEvent = UUID.randomUUID();
        new TransactionTemplate(transactions).executeWithoutResult(status -> observations.insertIfAbsent(
                ORG_A, holdOf(loser), loser, expiryEvent, AuctionHoldReleaseObservationEntity.EXPIRED_REASON,
                LocalDateTime.now()));

        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(loser);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(expiryEvent);
        assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId).doesNotContain(loser);
    }

    @Test
    @DisplayName("A release seen before the settlement is registered confirms the step with no second release")
    void releaseBeforeRegistration_should_confirmWithoutSendingARelease() {
        Settlement settlement = unregisteredSettlement();
        Long released = settlement.losers().get(0);
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of("HOLD_RELEASED", PRODUCER,
                new HoldEventDto(null, holdOf(released), null, "ACCOUNT_DEACTIVATED", null, null)).withOrganization(ORG_A);
        accounting.handle(envelope);

        ledger.registerSettlement(ORG_A, settlement.auctionId(), settlement.losers());
        releases.dispatchDueReleases();

        AuctionSettlementStepEntity confirmed = release(released);
        assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(confirmed.getAnswerEventId()).isEqualTo(envelope.eventId());
        assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                .doesNotContain(released).hasSize(2);
        accounting.handle(envelope);
        assertThat(release(released).getVersion()).isEqualTo(confirmed.getVersion());
    }

    @Test
    @DisplayName("A release arriving while the registration is uncommitted is not lost")
    void releaseDuringUncommittedRegistration_should_confirmWithoutSendingARelease() throws Exception {
        Settlement settlement = unregisteredSettlement();
        Long released = settlement.losers().get(1);
        CountDownLatch registered = new CountDownLatch(1);
        CountDownLatch answered = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> registration = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        ledger.registerSettlement(ORG_A, settlement.auctionId(), settlement.losers());
                        registered.countDown();
                        awaitOrFail(answered);
                    }));
            assertThat(registered.await(30, TimeUnit.SECONDS)).isTrue();
            EventEnvelope<HoldEventDto> envelope = EventEnvelope.of("HOLD_RELEASED", PRODUCER,
                    new HoldEventDto(null, holdOf(released), null, "ACCOUNT_DEACTIVATED", null, null)).withOrganization(ORG_A);
            accounting.handle(envelope);
            answered.countDown();
            registration.get(30, TimeUnit.SECONDS);

            releases.dispatchDueReleases();

            AuctionSettlementStepEntity confirmed = release(released);
            assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
            assertThat(confirmed.getAnswerEventId()).isEqualTo(envelope.eventId());
            assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                    .doesNotContain(released).hasSize(2);
        } finally {
            answered.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("An answer paused before commit and a dispatch can never both act on the same hold")
    void dispatchRacingAnUncommittedObservation_should_neverSendAReleaseForAnObservedHold() throws Exception {
        Settlement settlement = unregisteredSettlement();
        Long released = settlement.losers().get(0);
        UUID answerEvent = UUID.randomUUID();
        CountDownLatch observed = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<?> answer = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        answers.applyReleased(ORG_A, released, holdOf(released), answerEvent, "ACCOUNT_DEACTIVATED");
                        observed.countDown();
                        awaitOrFail(commit);
                    }));
            assertThat(observed.await(30, TimeUnit.SECONDS)).isTrue();
            int blockedBefore = blockedSessions();
            Future<?> registration = executor.submit(() ->
                    ledger.registerSettlement(ORG_A, settlement.auctionId(), settlement.losers()));
            awaitBlockedOrDone(registration, blockedBefore);
            blockedBefore = blockedSessions();
            Future<?> dispatch = executor.submit(releases::dispatchDueReleases);
            awaitBlockedOrDone(dispatch, blockedBefore);
            commit.countDown();
            answer.get(30, TimeUnit.SECONDS);
            registration.get(30, TimeUnit.SECONDS);
            dispatch.get(30, TimeUnit.SECONDS);

            releases.dispatchDueReleases();

            assertThat(commands(settlement)).extracting(OutboxEventEntity::getAggregateId)
                    .doesNotContain(released);
            AuctionSettlementStepEntity confirmed = release(released);
            assertThat(confirmed.getStatus()).isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
            assertThat(confirmed.getAnswerEventId()).isEqualTo(answerEvent);
        } finally {
            commit.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two concurrent distinct releases of the same hold keep the first observation, with no failure")
    void concurrentObservations_should_keepTheFirstOne() throws Exception {
        Settlement settlement = unregisteredSettlement();
        Long released = settlement.losers().get(0);
        String hold = holdOf(released);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        CountDownLatch observed = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> firstAnswer = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        answers.applyReleased(ORG_A, released, hold, first, "ACCOUNT_DEACTIVATED");
                        observed.countDown();
                        awaitOrFail(commit);
                    }));
            assertThat(observed.await(30, TimeUnit.SECONDS)).isTrue();
            int blockedBefore = blockedSessions();
            Future<?> secondAnswer = executor.submit(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> answers.applyReleased(ORG_A, released, hold, second, "HOLD_EXPIRED")));
            awaitBlockedOrDone(secondAnswer, blockedBefore);
            commit.countDown();
            firstAnswer.get(30, TimeUnit.SECONDS);
            secondAnswer.get(30, TimeUnit.SECONDS);

            assertThat(observations.findById(hold)).get()
                    .extracting(o -> o.getEventId()).isEqualTo(first);
        } finally {
            commit.countDown();
            executor.shutdownNow();
        }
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

    @Test
    @DisplayName("A failure after the outbox append rolls back command and attempt together")
    void dispatch_shouldRollbackOutbox_whenClientFailsAfterAppend() {
        Settlement settlement = settlement();
        doAnswer(call -> {
            outboxClient.releaseHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            throw new IllegalStateException("Failure after append");
        }).when(bankHoldClient).releaseHold(any(), any(), any());

        releases.dispatchDueReleases();

        assertThat(commands(settlement)).isEmpty();
        settlement.losers().forEach(loser -> {
            AuctionSettlementStepEntity step = release(loser);
            assertThat(step.getStatus()).isEqualTo(AuctionSettlementStepStatus.PENDING);
            assertThat(step.getAttempts()).isZero();
            assertThat(step.getCommandEventId()).isNull();
        });
    }

    private void answer(Settlement settlement, String eventType, Long bid, String reason, String message) {
        OutboxEventEntity command = commands(settlement).stream()
                .filter(row -> bid.equals(row.getAggregateId())).findFirst().orElseThrow();
        accounting.handle(EventEnvelope.of(eventType, PRODUCER,
                new HoldEventDto(command.getId().toString(), holdOf(bid), null, reason, message, null)).withOrganization(ORG_A));
    }

    private String holdOf(Long bid) {
        return bids.findById(bid).orElseThrow().getHoldId();
    }

    private AuctionSettlementStepEntity release(Long bid) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(ORG_A, AuctionSettlementStepType.LOSER_RELEASE, bid).orElseThrow();
    }

    private List<OutboxEventEntity> commands(Settlement settlement) {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> "HOLD_RELEASE_REQUESTED".equals(row.getEventType()))
                .filter(row -> settlement.losers().contains(row.getAggregateId())).toList();
    }

    /**
     * Creates an auction with a resolved winner and three registered losers,
     * each with its own hold, and routes the release commands to the outbox.
     */
    private Settlement settlement() {
        Settlement settlement = unregisteredSettlement();
        ledger.registerSettlement(ORG_A, settlement.auctionId(), settlement.losers());
        return settlement;
    }

    /**
     * Same as {@link #settlement()} but the settlement steps are not
     * registered yet.
     */
    private Settlement unregisteredSettlement() {
        doAnswer(call -> {
            outboxClient.releaseHold(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return null;
        }).when(bankHoldClient).releaseHold(any(), any(), any());
        String course = "T8419_" + UUID.randomUUID().toString().substring(0, 8);
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(course);
        auction.setCreatedBy("PROF_8419");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.RELEASING_LOSERS);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8419-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction = auctions.saveAndFlush(auction);
        Long winner = bid(auction, "usr-winner");
        List<Long> losers = List.of(bid(auction, "usr-a"), bid(auction, "usr-b"), bid(auction, "usr-c"));
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(ORG_A, auction.getId(), winner,
                new BigDecimal("50.00"), LocalDateTime.now()));
        return new Settlement(auction.getId(), losers);
    }

    private Long bid(AuctionEntity auction, String studentId) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal("50.00"));
        bid.setHoldId("hld-" + UUID.randomUUID());
        return bids.saveAndFlush(bid).getId();
    }

    /**
     * Auction under test.
     * @param auctionId auction identifier
     * @param losers losing bids
     */
    private record Settlement(UUID auctionId, List<Long> losers) {
    }
}
