package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxGradingJobPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxNormalizedResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultNotFoundException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What the sweeper does with each kind of partial correction. A correction with a
 * run id is always read from the sandbox first and its id is never replaced; only
 * one without an id is handed over again; giving up is the last resort.
 */
class PartialCorrectionSweeperTest {

    private static final String RUN_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private static final String OTHER_RUN_ID = "7c1d2e3f-0000-4000-8000-000000000002";

    private static final Instant NOW = Instant.parse("2026-09-27T12:00:00Z");

    private final EngineSweeperProperties properties = new EngineSweeperProperties();

    private final EvaluationProfile profile = EvaluationProfiles.advanced();

    private PartialCorrectionStore store;

    private SandboxResultClient resultClient;

    private SandboxResultProcessor processor;

    private EngineService engineService;

    private SolutionSnapshotProvider snapshots;

    private SandboxClientProperties clientProperties;

    private PartialCorrectionSweeper sweeper;

    @BeforeEach
    void createsTheSweeper() {
        store = mock(PartialCorrectionStore.class);
        resultClient = mock(SandboxResultClient.class);
        processor = mock(SandboxResultProcessor.class);
        engineService = mock(EngineService.class);
        snapshots = mock(SolutionSnapshotProvider.class);
        clientProperties = new SandboxClientProperties();
        clientProperties.setResultSchema("v1");
        when(snapshots.findFiles(any())).thenReturn(Optional.of(List.of(SourceFile.builder().path("Main.java")
                .content("class Main { }").build())));
        when(store.findProfile(any())).thenReturn(Optional.of(profile));
        sweeper = sweeperWith(Optional.of(snapshots), clientProperties);
    }

    private PartialCorrectionSweeper sweeperWith(Optional<SolutionSnapshotProvider> snapshots,
            SandboxClientProperties sandboxProperties) {
        return new PartialCorrectionSweeper(properties, store, engineService, snapshots,
                new SandboxRunReconciler(resultClient, new SandboxResultAdapter(), processor, sandboxProperties));
    }

    @Test
    void itLooksOnlyAtTheCorrectionsOlderThanTheMinimumAge() {
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of());

        sweeper.sweep(NOW);

        verify(store).findStale(NOW.minus(properties.getMinAge()), properties.getBatchSize());
    }

    // ---- without a run id: hand the solution over again

    @Test
    void aCorrectionWithoutARunIsHandedToTheSandboxAgainAndItsIdIsRecorded() {
        PendingRun run = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(engineService.dispatchOnly(eq("attempt-1"), any(), eq(profile))).thenReturn(DispatchOutcome.pending(RUN_ID));

        sweeper.sweep(NOW);

        verify(engineService).dispatchOnly(eq("attempt-1"), any(), eq(profile));
        verify(store).recordRetry(run.correctionId(), RUN_ID);
        verifyNoInteractions(resultClient);
    }

    @Test
    void aDispatchThatGivesNoRunIdStillCountsAsARetry() {
        PendingRun run = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        sweeper.sweep(NOW);

        verify(store).recordRetry(run.correctionId(), null);
    }

    @Test
    void aDispatchThatFailsCountsAsARetryAndDoesNotStopTheSweep() {
        PendingRun failing = run(null, 0, Duration.ofMinutes(3));
        PendingRun other = run(null, 0, Duration.ofMinutes(4));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(failing, other));
        when(engineService.dispatchOnly(any(), any(), any())).thenThrow(new IllegalStateException("sandbox down"))
                .thenReturn(DispatchOutcome.pending(RUN_ID));

        sweeper.sweep(NOW);

        verify(store).recordRetry(failing.correctionId(), null);
        verify(store).recordRetry(other.correctionId(), RUN_ID);
    }

    @Test
    void aBundleRejectedByTheSandboxIsGivenUpInsteadOfBurningRetries() {
        PendingRun rejected = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(rejected));
        when(engineService.dispatchOnly(any(), any(), any()))
                .thenThrow(new SandboxRejectedException("The sandbox rejected the execution (INVALID_PATH)"));

        sweeper.sweep(NOW);

        verify(store).giveUp(rejected.correctionId());
        verify(store, never()).recordRetry(eq(rejected.correctionId()), any());
    }

    @Test
    void aWebStackThatCannotTravelClosesTheCorrectionAtOnceInsteadOfBurningRetries() {
        PendingRun notDispatchable = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(notDispatchable));
        when(engineService.dispatchOnly(any(), any(), any())).thenThrow(new WebStackNotDispatchableException(
                "the challenge declares the web stack spring-boot and no component stack can be sent"));

        sweeper.sweep(NOW);

        verify(store).closeNotDispatchable(notDispatchable.correctionId());
        verify(store, never()).giveUp(any());
        verify(store, never()).recordRetry(any(), any());
    }

    @Test
    void anIdempotencyConflictClosesTheCorrectionWithItsOwnReasonInsteadOfBurningRetries() {
        PendingRun conflicted = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(conflicted));
        when(engineService.dispatchOnly(any(), any(), any())).thenThrow(new SandboxIdempotencyConflictException(
                "The sandbox rejected the execution (SANDBOX_IDEMPOTENCY_CONFLICT)"));

        sweeper.sweep(NOW);

        verify(store).closeOnIdempotencyConflict(conflicted.correctionId());
        verify(store, never()).giveUp(any());
        verify(store, never()).recordRetry(any(), any());
    }

    @Test
    void aCorrectionWithAFailedRunIsNeverHandedOverAgain() {
        PendingRun failed = run(RUN_ID, 3, Duration.ofMinutes(30));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(failed));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("INTERNAL_ERROR", null));

        sweeper.sweep(NOW);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(store, never()).recordRetry(any(), any());
        assertClosedAsAnEnvironmentFailure();
    }

    @Test
    void withoutAnySnapshotOfTheSolutionItCountsTheRetryWithoutDispatching() {
        PendingRun run = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(snapshots.findFiles(any())).thenReturn(Optional.empty());

        sweeper.sweep(NOW);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(store).recordRetry(run.correctionId(), null);
    }

    @Test
    void withoutASnapshotProviderItCountsTheRetryWithoutDispatching() {
        sweeper = sweeperWith(Optional.empty(), clientProperties);
        PendingRun run = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));

        sweeper.sweep(NOW);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(store).recordRetry(run.correctionId(), null);
    }

    @Test
    void theRubricIsReadOnlyWhenACorrectionIsHandedOverAgain() {
        PendingRun polled = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun handedOver = run(null, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(polled, handedOver));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("RUNNING", null));
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        sweeper.sweep(NOW);

        verify(store, times(1)).findProfile(any());
        verify(store).findProfile(handedOver.correctionId());
    }

    @Test
    void aCorrectionWithoutARunThatExhaustedItsRetriesIsGivenUp() {
        PendingRun run = run(null, properties.getMaxRetries(), properties.retryDueAfter(properties.getMaxRetries()));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));

        sweeper.sweep(NOW);

        verify(store).giveUp(run.correctionId());
        verifyNoInteractions(resultClient);
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aCorrectionWithoutARunOlderThanTheMaximumAgeIsGivenUp() {
        PendingRun run = run(null, 0, properties.getMaxAge().plusMinutes(1));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));

        sweeper.sweep(NOW);

        verify(store).giveUp(run.correctionId());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aRetryThatIsNotDueYetWaits() {
        PendingRun run = run(null, 3, Duration.ofMinutes(5));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));

        sweeper.sweep(NOW);

        verify(store, never()).recordRetry(any(), any());
        verify(store, never()).giveUp(any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void theRetriesGrowApartSoTheFourthIsNotDueAtTwelveMinutesButAtTwentyNine() {
        PendingRun early = run(null, 3, Duration.ofMinutes(28));
        PendingRun due = run(null, 3, Duration.ofMinutes(30));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(early, due));
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        sweeper.sweep(NOW);

        verify(store, never()).recordRetry(eq(early.correctionId()), any());
        verify(store).recordRetry(due.correctionId(), null);
        verify(store, never()).giveUp(any());
    }

    @Test
    void aCorrectionWithoutARunIsNotGivenUpAtTwelveMinutesAnymore() {
        PendingRun run = run(null, 4, Duration.ofMinutes(13));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));

        sweeper.sweep(NOW);

        verify(store, never()).giveUp(any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void evenSpacingIsStillAvailableWithAUnitMultiplier() {
        properties.setRetryBackoffMultiplier(1.0);
        properties.setMaxRetryInterval(properties.getMinAge());
        PendingRun early = run(null, 3, Duration.ofMinutes(7));
        PendingRun due = run(null, 3, Duration.ofMinutes(9));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(early, due));
        when(engineService.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        sweeper.sweep(NOW);

        verify(store, never()).recordRetry(eq(early.correctionId()), any());
        verify(store).recordRetry(due.correctionId(), null);
    }

    // ---- with a run id: always read the sandbox first, never replace the id

    @Test
    void aFinishedRunIsFinalizedThroughTheProcessor() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("COMPLETED", 0));

        sweeper.sweep(NOW);

        ArgumentCaptor<SandboxResult> captor = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(captor.capture());
        assertEquals(RUN_ID, captor.getValue().getSandboxExecutionId());
        assertEquals(2, captor.getValue().getTestsTotal());
        verify(store, never()).recordRetry(any(), any());
        verify(store, never()).giveUp(any());
    }

    @Test
    void theExitCodeOfTheRunDecidesWhatTheSweeperHandsToTheProcessor() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("COMPLETED", 41));

        sweeper.sweep(NOW);

        ArgumentCaptor<SandboxResult> captor = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(captor.capture());
        assertTrue(captor.getValue().isGraded());
        assertTrue(captor.getValue().getRunnerResult().hasCompilationError());
    }

    @Test
    void onTheLastRetryACorrectionWithARunIsStillReadAndFinalizedInsteadOfGivenUp() {
        PendingRun run = run(RUN_ID, properties.getMaxRetries(), Duration.ofMinutes(30));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("COMPLETED", 0));

        sweeper.sweep(NOW);

        verify(resultClient).fetchResult(RUN_ID);
        verify(processor).process(any(SandboxResult.class));
        verify(store, never()).giveUp(any());
    }

    @Test
    void aCorrectionWithARunAndExhaustedRetriesIsNotGivenUpWhileTheRunIsStillInProgress() {
        PendingRun run = run(RUN_ID, properties.getMaxRetries(), Duration.ofMinutes(30));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("RUNNING", null));

        sweeper.sweep(NOW);

        verify(resultClient).fetchResult(RUN_ID);
        verify(store, never()).giveUp(any());
        verify(store, never()).recordRetry(any(), any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aRunWithAnIdIsNeverHandedOverAgainSoItsIdIsNeverReplaced() {
        PendingRun lost = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun running = run(OTHER_RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(lost, running));
        when(resultClient.fetchResult(RUN_ID)).thenThrow(new SandboxResultNotFoundException("lost", null));
        when(resultClient.fetchResult(OTHER_RUN_ID)).thenReturn(body("RUNNING", null));

        sweeper.sweep(NOW);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(store, never()).recordRetry(any(), any());
        verifyNoInteractions(processor);
    }

    @Test
    void aRunThatFailedInsideTheSandboxIsGivenUpAtOnceInsteadOfPolledUntilItsMaximumAge() {
        // Young on purpose: the correction is nowhere near its maximum age.
        PendingRun failed = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(failed));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("INTERNAL_ERROR", null));

        sweeper.sweep(NOW);

        assertClosedAsAnEnvironmentFailure();
        verify(store, never()).recordRetry(any(), any());
    }

    @Test
    void aRunTheSandboxFailedIsNotReadAgainOnTheNextSweep() {
        // First sweep: the run is still queued, so it is read and waited for.
        // Second sweep: the sandbox reports the terminal failure, so it is closed.
        // Third sweep: the store no longer lists it, so nothing is read at all.
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run), List.of(run), List.of());
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("QUEUED", null), body("INTERNAL_ERROR", null));

        sweeper.sweep(NOW);
        sweeper.sweep(NOW);
        sweeper.sweep(NOW);

        assertClosedAsAnEnvironmentFailure();
        verify(resultClient, times(2)).fetchResult(RUN_ID);
    }

    @Test
    void aRunTheSandboxDoesNotKnowIsTransientAndOnlyGivenUpByMaximumAge() {
        PendingRun young = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun old = run(OTHER_RUN_ID, 0, properties.getMaxAge().plusMinutes(1));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(young, old));
        when(resultClient.fetchResult(any())).thenThrow(new SandboxResultNotFoundException("unknown", null));

        sweeper.sweep(NOW);

        verify(store, never()).giveUp(young.correctionId());
        verify(store).giveUp(old.correctionId());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aRunStillInProgressPastTheMaximumAgeIsGivenUp() {
        PendingRun run = run(RUN_ID, 0, properties.getMaxAge().plusMinutes(1));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("QUEUED", null));

        sweeper.sweep(NOW);

        verify(resultClient).fetchResult(RUN_ID);
        verify(store).giveUp(run.correctionId());
    }

    @Test
    void aRunFinishedPastTheMaximumAgeIsFinalizedNotGivenUp() {
        PendingRun run = run(RUN_ID, 0, properties.getMaxAge().plusMinutes(1));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("COMPLETED", 0));

        sweeper.sweep(NOW);

        verify(processor).process(any(SandboxResult.class));
        verify(store, never()).giveUp(any());
    }

    @Test
    void aBodyWithoutStatusButWithAResultIsFinalized() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body(null, 0));

        sweeper.sweep(NOW);

        verify(processor).process(any(SandboxResult.class));
    }

    @Test
    void aBodyWithoutStatusAndWithoutResultIsLeftForTheNextSweep() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(SandboxExecutionResultPayload.builder().build());

        sweeper.sweep(NOW);

        verifyNoInteractions(processor);
        verify(store, never()).recordRetry(any(), any());
    }

    @Test
    void aRunCutShortIsFinalizedAsSuch() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("TIMEOUT", null));

        sweeper.sweep(NOW);

        ArgumentCaptor<SandboxResult> captor = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(captor.capture());
        assertTrue(captor.getValue().getRunnerResult().getCases().get(0).isTimedOut());
    }

    @Test
    void aQueuedOrRunningRunIsLeftForTheNextSweep() {
        PendingRun queued = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun running = run(OTHER_RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(queued, running));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("QUEUED", null));
        when(resultClient.fetchResult(OTHER_RUN_ID)).thenReturn(body("running", null));

        sweeper.sweep(NOW);

        verifyNoInteractions(processor);
        verify(store, never()).recordRetry(any(), any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aSandboxThatCannotBeReadDoesNotCountAsARetry() {
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchResult(RUN_ID)).thenThrow(new SandboxResultUnavailableException("gateway down"));

        sweeper.sweep(NOW);

        verify(store, never()).recordRetry(any(), any());
        verify(store, never()).giveUp(any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    @Test
    void aResultThatCannotBeUnderstoodOrHasAnUnknownStatusIsLeftForTheNextSweep() {
        PendingRun inconsistent = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun unknown = run(OTHER_RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(inconsistent, unknown));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(invalidBody());
        when(resultClient.fetchResult(OTHER_RUN_ID)).thenReturn(body("EXPLODED", null));

        sweeper.sweep(NOW);

        verifyNoInteractions(processor);
        verify(store, never()).recordRetry(any(), any());
    }

    @Test
    void aFailureOnOneCorrectionDoesNotStopTheOthers() {
        PendingRun broken = run(RUN_ID, 0, Duration.ofMinutes(3));
        PendingRun healthy = run(OTHER_RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(broken, healthy));
        when(resultClient.fetchResult(RUN_ID)).thenReturn(body("COMPLETED", 0));
        when(resultClient.fetchResult(OTHER_RUN_ID)).thenReturn(body("COMPLETED", 0));
        when(processor.process(any())).thenThrow(new IllegalStateException("lost the race")).thenReturn(Optional.empty());

        sweeper.sweep(NOW);

        verify(processor, times(2)).process(any());
    }

    @Test
    void theScheduledEntryPointSweeps() {
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of());

        sweeper.sweepOnSchedule();

        verify(store).findStale(any(), any(Integer.class));
    }

    private PendingRun run(String sandboxExecutionId, int retryCount, Duration age) {
        return new PendingRun(UUID.randomUUID(), "attempt-1", sandboxExecutionId, retryCount, NOW.minus(age));
    }

    private SandboxExecutionResultPayload body(String status, Integer exitCode) {
        if (exitCode == null) {
            return SandboxExecutionResultPayload.builder().status(status).build();
        }
        SandboxExecutionResultPayload finished = exitCode == 0
                ? SandboxFixtures.suiteRan(2, 0)
                : SandboxFixtures.finished(exitCode, "");
        finished.setStatus(status);
        return finished;
    }

    private SandboxExecutionResultPayload invalidBody() {
        return SandboxExecutionResultPayload.builder().status("COMPLETED")
                .result(new SandboxExecutionResultPayload.ResultPayload()).build();
    }

    @Test
    void v2SchemaRecoveryUsesNormalizedResultNotV1() {
        SandboxClientProperties clientProperties = new SandboxClientProperties();
        clientProperties.setResultSchema("v2");
        sweeper = sweeperWith(Optional.of(snapshots), clientProperties);
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(store.findProfile(any())).thenReturn(Optional.of(profile));
        when(resultClient.fetchNormalizedResult(RUN_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder()
                        .schemaVersion(1)
                        .status("COMPLETED")
                        .compiled(true)
                        .tests(List.of(SandboxNormalizedResultPayload.TestPayload.builder()
                                .className("app.Test").methodName("testCase").state("PASSED").build()))
                        .build());

        sweeper.sweep(NOW);

        verify(resultClient, never()).fetchResult(any());
        verify(resultClient).fetchNormalizedResult(RUN_ID);
        verify(processor).process(any(SandboxResult.class));
        verify(store, never()).giveUp(any());
    }

    @Test
    void gradingJobSchemaRecoveryReadsTheGradingJobAnswerAndFinalizesIt() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("COMPLETED"));

        sweeper.sweep(NOW);

        verify(resultClient, never()).fetchResult(any());
        verify(resultClient, never()).fetchNormalizedResult(any());
        verify(processor).process(any(SandboxResult.class));
        verify(store, never()).giveUp(any());
    }

    @Test
    void gradingJobSchemaRunCutShortByTimeIsFinalizedAsAborted() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("TIMEOUT"));

        sweeper.sweep(NOW);

        verify(processor).process(any(SandboxResult.class));
    }

    @Test
    void gradingJobSchemaQueuedRunningOrEmptyRunsAreLeftForTheNextSweep() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("QUEUED"), gradingJob("RUNNING"),
                new SandboxGradingJobPayload());

        sweeper.sweep(NOW);
        sweeper.sweep(NOW);
        sweeper.sweep(NOW);

        verify(processor, never()).process(any());
        verify(store, never()).giveUp(any());
    }

    @Test
    void gradingJobSchemaRunThatFailedInsideTheSandboxIsGivenUpAtOnce() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("INTERNAL_ERROR"));

        sweeper.sweep(NOW);

        assertClosedAsAnEnvironmentFailure();
    }

    @Test
    void gradingJobSchemaInfrastructureFailureIsTerminalToo() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(gradingJob("INFRA_ERROR"));

        sweeper.sweep(NOW);

        assertClosedAsAnEnvironmentFailure();
    }

    /**
     * The run failed inside the sandbox: the correction is closed as an environment failure, through
     * the same processor a notice goes through (which is what persists the reason and the feedback
     * and tells Motor), never as a retry that ran out of attempts.
     */
    private void assertClosedAsAnEnvironmentFailure() {
        ArgumentCaptor<SandboxResult> result = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(result.capture());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getValue().getUngradedReason());
        assertTrue(result.getValue().getUngradedFeedback().contains("Error del entorno"));
        verify(store, never()).giveUp(any());
    }

    @Test
    void gradingJobSchemaRunTheSandboxDoesNotKnowYetIsLeftAsItIs() {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenThrow(new SandboxResultNotFoundException("unknown", null))
                .thenThrow(new SandboxResultUnavailableException("down"));

        sweeper.sweep(NOW);
        sweeper.sweep(NOW);

        verify(processor, never()).process(any());
        verify(store, never()).giveUp(any());
    }

    private PartialCorrectionSweeper gradingJobSweeper() {
        return sweeperWith(Optional.of(snapshots), new SandboxClientProperties());
    }

    @ParameterizedTest
    @CsvSource({"FAILED,false,true", "FAILED,true,false", "OK,false,false", "FUTURE,false,false"})
    void gradingJobCompilationEvidenceIsFinalizedWithoutRetry(String status, boolean withCases, boolean noCompile) {
        sweeper = gradingJobSweeper();
        PendingRun run = run(RUN_ID, properties.getMaxRetries(), properties.getMaxAge().plusMinutes(1));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        SandboxGradingJobPayload body = gradingJob("COMPLETED");
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload(status));
        if (!withCases) {
            body.setTests(List.of());
        }
        when(resultClient.fetchGradingJobResult(RUN_ID)).thenReturn(body);

        sweeper.sweep(NOW);

        ArgumentCaptor<SandboxResult> result = ArgumentCaptor.forClass(SandboxResult.class);
        verify(processor).process(result.capture());
        assertEquals(noCompile, result.getValue().isGraded());
        if (noCompile) {
            assertTrue(result.getValue().getRunnerResult().hasCompilationError());
        } else {
            assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, result.getValue().getUngradedReason());
        }
        verify(store, never()).recordRetry(any(), any());
        verify(store, never()).giveUp(any());
        verify(engineService, never()).dispatchOnly(any(), any(), any());
    }

    private SandboxGradingJobPayload gradingJob(String status) {
        SandboxGradingJobPayload body = new SandboxGradingJobPayload();
        body.setStatus(status);
        body.setScore(new SandboxGradingJobPayload.ScorePayload(java.math.BigDecimal.TEN, java.math.BigDecimal.TEN));
        body.setTests(List.of(new SandboxGradingJobPayload.TestPayload("s", "app.Test", "testCase", List.of(),
                "PASSED")));
        return body;
    }

    @Test
    void v2SchemaQueued_AwaitsFurtherSweep() {
        SandboxClientProperties clientProperties = new SandboxClientProperties();
        clientProperties.setResultSchema("v2");
        sweeper = sweeperWith(Optional.of(snapshots), clientProperties);
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchNormalizedResult(RUN_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder()
                        .schemaVersion(1)
                        .status("QUEUED")
                        .build());

        sweeper.sweep(NOW);

        verify(resultClient, never()).fetchResult(any());
        verify(processor, never()).process(any());
        verify(store, never()).giveUp(any());
    }

    @Test
    void v2SchemaRunThatFailedInsideTheSandboxIsGivenUpAtOnce() {
        SandboxClientProperties v2 = new SandboxClientProperties();
        v2.setResultSchema("v2");
        sweeper = sweeperWith(Optional.of(snapshots), v2);
        PendingRun run = run(RUN_ID, 0, Duration.ofMinutes(3));
        when(store.findStale(any(), any(Integer.class))).thenReturn(List.of(run));
        when(resultClient.fetchNormalizedResult(RUN_ID)).thenReturn(
                SandboxNormalizedResultPayload.builder().schemaVersion(1).status("INTERNAL_ERROR").build());

        sweeper.sweep(NOW);

        assertClosedAsAnEnvironmentFailure();
    }
}
