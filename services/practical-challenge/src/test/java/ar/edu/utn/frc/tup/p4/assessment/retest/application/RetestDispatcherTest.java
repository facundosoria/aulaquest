package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The worker that hands the queued attempts to the re-correction runners: it dispatches what it claims, fails
 * the item that cannot start without stopping the others, and gives back what a stopped worker left behind.
 */
class RetestDispatcherTest {

    /** The tests commit every batch of these tests pinned when it was asked. */
    private static final String TESTS = "b".repeat(40);

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final AttemptRegradeService regrades = mock(AttemptRegradeService.class);
    private RetestDispatcher dispatcher;
    private RetestBatch batch;

    @BeforeEach
    void wire() {
        dispatcher = new RetestDispatcher(retests, regrades, Clock.fixed(NOW, ZoneOffset.UTC), 5, 10, 30);
        batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, "challenge-1", TESTS, "reason", "professor-1", NOW, "key", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);
        when(retests.findBatchById(batch.batchId())).thenReturn(Optional.of(batch));
    }

    @Test
    void aClaimedItemIsRunAsTheProfessorWhoAskedAndLinkedToItsRow() {
        RetestItem item = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, new BigDecimal("50.00"), 1);
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));
        AttemptRegrade regrade = regrade();
        when(regrades.requestRetest("attempt-a", "professor-1", false, TESTS)).thenReturn(regrade);
        when(retests.markDispatched(item.itemId(), regrade.regradeId())).thenReturn(true);

        assertThat(dispatcher.runOnce()).isEqualTo(1);

        verify(retests).markDispatched(item.itemId(), regrade.regradeId());
        verify(retests, never()).move(any(), any(), any(), any(), any());
    }

    @Test
    void theClaimAndTheDispatchOfAnItemAreLoggedWithItsIdentifiers() {
        RetestItem item = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, new BigDecimal("50.00"), 1);
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));
        AttemptRegrade regrade = regrade();
        when(regrades.requestRetest("attempt-a", "professor-1", false, TESTS)).thenReturn(regrade);
        when(retests.markDispatched(item.itemId(), regrade.regradeId())).thenReturn(true);
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RetestDispatcher.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            dispatcher.runOnce();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .anySatisfy(message -> assertThat(message).contains("claimed", item.itemId().toString(),
                        item.batchId().toString(), "attempt-a", ORGANIZATION.toString()))
                .anySatisfy(message -> assertThat(message).contains("dispatched to regrade",
                        regrade.regradeId().toString(), "attempt-a", ORGANIZATION.toString()));
    }

    @Test
    void aBatchThatAsksForTheCurrentRubricRunsOnlyTheEngineAttemptsWithIt() {
        RetestBatch current = new RetestBatch(batch.batchId(), ORGANIZATION, "challenge-1", TESTS, "reason",
                "professor-1", NOW, "key", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.CURRENT, null, null);
        when(retests.findBatchById(batch.batchId())).thenReturn(Optional.of(current));
        RetestItem engine = RetestItem.queued(current, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem plan = RetestItem.queued(current, "attempt-b", RetestGradingKind.PLAN, BigDecimal.TEN, 1);
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(engine, plan));
        when(regrades.requestRetest("attempt-a", "professor-1", true, TESTS)).thenReturn(regrade());
        when(regrades.requestRetest("attempt-b", "professor-1", false, TESTS)).thenReturn(regrade());

        assertThat(dispatcher.runOnce()).isEqualTo(2);

        verify(regrades).requestRetest("attempt-a", "professor-1", true, TESTS);
        verify(regrades).requestRetest("attempt-b", "professor-1", false, TESTS);
    }

    @Test
    void anItemThatCannotStartFailsAloneAndTheOthersStillRun() {
        RetestItem broken = RetestItem.queued(batch, "attempt-a", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        RetestItem fine = RetestItem.queued(batch, "attempt-b", RetestGradingKind.ENGINE, BigDecimal.TEN, 1);
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(broken, fine));
        when(regrades.requestRetest("attempt-a", "professor-1", false, TESTS)).thenThrow(new RegradeConflictException("no"));
        AttemptRegrade regrade = regrade();
        when(regrades.requestRetest("attempt-b", "professor-1", false, TESTS)).thenReturn(regrade);

        assertThat(dispatcher.runOnce()).isEqualTo(1);

        verify(retests).moveWithDetail(eq(broken.itemId()), eq(RetestItemStatus.CLAIMED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.DISPATCH_FAILED), isNull(), anyString());
        verify(retests).markDispatched(fine.itemId(), regrade.regradeId());
    }

    @Test
    void anAttemptWithNoGradeGetsItsFirstOneThroughTheStarterAndIsLinkedToItsCorrection() {
        FirstGradeStarter starter = mock(FirstGradeStarter.class);
        dispatcher.setFirstGradeStarter(starter);
        RetestItem item = RetestItem.queuedFirst(batch, "attempt-a");
        UUID correction = UUID.randomUUID();
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));
        when(starter.start("attempt-a", item.itemId(), TESTS)).thenReturn(correction);
        when(retests.markDispatchedFirst(item.itemId(), correction)).thenReturn(true);

        assertThat(dispatcher.runOnce()).isEqualTo(1);

        verify(retests).markDispatchedFirst(item.itemId(), correction);
        verify(regrades, never()).requestRetest(any(), any(), anyBoolean(), any());
    }

    @Test
    void aPlanAttemptWithoutAGradeGetsItsFirstGradeThroughTheStarter() {
        FirstGradeStarter starter = mock(FirstGradeStarter.class);
        dispatcher.setFirstGradeStarter(starter);
        RetestItem item = RetestItem.queued(batch, "attempt-a", RetestGradingKind.PLAN, null, 0);
        UUID correction = UUID.randomUUID();
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));
        when(starter.start("attempt-a", item.itemId(), TESTS)).thenReturn(correction);
        when(retests.markDispatchedFirst(item.itemId(), correction)).thenReturn(true);

        assertThat(dispatcher.runOnce()).isEqualTo(1);

        verify(starter).start("attempt-a", item.itemId(), TESTS);
        verify(regrades, never()).requestRetest(any(), any(), anyBoolean(), any());
    }

    @Test
    void aFirstGradeWithoutTheRemoteSandboxFailsTheItemInsteadOfRunningItLocally() {
        RetestItem item = RetestItem.queuedFirst(batch, "attempt-a");
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));

        assertThat(dispatcher.runOnce()).isZero();

        verify(retests).moveWithDetail(eq(item.itemId()), eq(RetestItemStatus.CLAIMED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.DISPATCH_FAILED), isNull(), anyString());
        verify(regrades, never()).requestRetest(any(), any(), anyBoolean(), any());
    }

    @Test
    void aFirstGradeOfAWebChallengeWithoutItsStacksFailsWithItsOwnReason() {
        FirstGradeStarter starter = mock(FirstGradeStarter.class);
        dispatcher.setFirstGradeStarter(starter);
        RetestItem item = RetestItem.queuedFirst(batch, "attempt-a");
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(item));
        when(starter.start("attempt-a", item.itemId(), TESTS))
                .thenThrow(new WebStackNotDispatchableException("the web stack cannot travel"));

        assertThat(dispatcher.runOnce()).isZero();

        verify(retests).moveWithDetail(eq(item.itemId()), eq(RetestItemStatus.CLAIMED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.WEB_STACK_NOT_DISPATCHABLE), isNull(),
                eq("the web stack cannot travel"));
    }

    @Test
    void anItemWhoseBatchVanishedFailsWithoutRunningAnything() {
        RetestItem orphan = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), ORGANIZATION, "attempt-a", RetestGradingKind.ENGINE, RetestItemStatus.CLAIMED, null, BigDecimal.TEN, 1, null, null, null, null, false);
        when(retests.claimQueued(5, NOW)).thenReturn(List.of(orphan));
        when(retests.findBatchById(orphan.batchId())).thenReturn(Optional.empty());

        assertThat(dispatcher.runOnce()).isZero();

        verify(retests).moveWithDetail(eq(orphan.itemId()), eq(RetestItemStatus.CLAIMED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.DISPATCH_FAILED), isNull(),
                eq("the batch of the item does not exist"));
        verify(regrades, never()).requestRetest(any(), any(), anyBoolean(), any());
    }

    @Test
    void theClaimsThatAStoppedWorkerLeftBehindGoBackToTheQueueBeforeTheNextOnesAreTaken() {
        when(retests.releaseStaleClaims(NOW.minus(Duration.ofMinutes(10)))).thenReturn(2);
        when(retests.claimQueued(anyInt(), eq(NOW))).thenReturn(List.of());

        assertThat(dispatcher.runOnce()).isZero();

        verify(retests).releaseStaleClaims(NOW.minus(Duration.ofMinutes(10)));
    }

    @Test
    void aRunThatNeverAnsweredIsDeclaredLostSoTheBatchCanFinish() {
        when(retests.markLostRuns(NOW.minus(Duration.ofMinutes(30)), NOW)).thenReturn(1);
        when(retests.claimQueued(anyInt(), eq(NOW))).thenReturn(List.of());

        assertThat(dispatcher.runOnce()).isZero();

        verify(retests).markLostRuns(NOW.minus(Duration.ofMinutes(30)), NOW);
    }

    @Test
    void aFailureOfTheWholePassIsLoggedAndNeverEscapesTheScheduler() {
        when(retests.claimQueued(anyInt(), any())).thenThrow(new IllegalStateException("database down"));

        dispatcher.dispatchQueued();

        verify(regrades, never()).requestRetest(any(), any(), anyBoolean(), any());
    }

    @Test
    void aScheduledPassRunsTheQueue() {
        when(retests.claimQueued(5, NOW)).thenReturn(List.of());

        dispatcher.dispatchQueued();

        verify(retests).claimQueued(5, NOW);
    }

    private static AttemptRegrade regrade() {
        return new AttemptRegrade(UUID.randomUUID(), "attempt", null, null, "c".repeat(40), List.of(), null,
                RegradeStatus.PENDING, null, null, List.of(), null, "professor-1", NOW, null);
    }

    @Test
    void everyPassStartsTheAIReinferenceOfTheBatchesThatWaitForItAndAFailureStaysWithItsBatch() {
        ChallengeRetestService service = mock(ChallengeRetestService.class);
        dispatcher.setRetestService(service);
        RetestBatch failing = new RetestBatch(UUID.randomUUID(), ORGANIZATION, "challenge-2", TESTS, "reason",
                "professor-1", NOW, "key-2", "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED, null,
                null);
        when(retests.findBatchesAwaitingAi(NOW)).thenReturn(List.of(failing, batch));
        when(service.authorizeOnBehalfOfRequester(failing)).thenThrow(new IllegalStateException("boom"));
        when(service.authorizeOnBehalfOfRequester(batch)).thenReturn(1);

        dispatcher.runOnce();

        verify(service).authorizeOnBehalfOfRequester(batch);
    }
}
