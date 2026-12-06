package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionResultPayload;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultAdapter;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionHasSandboxRunException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.services.DatabaseEvaluationProfileProvider;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The sweeper over a real timeline, with the real store, processor and schema and only the sandbox
 * faked: a sandbox that is down for much longer than the twelve minutes the old retry window lasted,
 * the recovery after it, the give-up when even the new window is not enough, the teacher's requeue
 * after that, and the two writers (the sweeper and the sandbox listener) racing for one correction.
 * Time is the {@code now} handed to each sweep, counted in minutes from the creation of the correction.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({PartialCorrectionStore.class, SandboxResultProcessor.class, EngineCorrectionWriter.class,
        EngineCorrectionMapper.class, ExecutionMapper.class, EvaluationProfileMapper.class, EngineProfileSeeder.class,
        DatabaseEvaluationProfileProvider.class, PartialCorrectionStoreTest.CompletionConfiguration.class})
class PartialCorrectionSweeperTimelineTest {

    private static final String RUN_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    @Autowired
    private PartialCorrectionStore store;

    @Autowired
    private SandboxResultProcessor processor;

    @Autowired
    private EngineCorrectionWriter writer;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider profileProvider;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @MockitoBean
    private MotorCorrectionPublisher motorPublisher;

    private final AtomicBoolean sandboxUp = new AtomicBoolean(false);

    private final AtomicBoolean idempotencyConflict = new AtomicBoolean(false);

    private EngineSweeperProperties properties;

    private EngineService engineService;

    private SandboxResultClient resultClient;

    private PartialCorrectionSweeper sweeper;

    private AttemptEntity attempt;

    private EngineCorrectionEntity partial;

    private Instant created;

    @BeforeEach
    void storesAPartialCorrectionWithoutARunAndBuildsTheSweeper() {
        seeder.seed();
        EvaluationProfile profile = profileProvider.findProfile("advanced").orElseThrow();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        partial = writer.save(attempt, profile, EngineFixtures.pending(profile));
        created = partial.getCreationDatetime();
        reload();

        properties = new EngineSweeperProperties();
        engineService = mock(EngineService.class);
        when(engineService.dispatchOnly(any(), any(), any())).thenAnswer(call -> {
            if (idempotencyConflict.get()) {
                throw new SandboxIdempotencyConflictException("The sandbox rejected the execution (SANDBOX_IDEMPOTENCY_CONFLICT)");
            }
            return sandboxUp.get() ? DispatchOutcome.pending(RUN_ID) : DispatchOutcome.pending();
        });
        SolutionSnapshotProvider snapshots = mock(SolutionSnapshotProvider.class);
        when(snapshots.findFiles(any())).thenReturn(Optional.of(List.of(SourceFile.builder().path("Main.java")
                .content("class Main { }").build())));
        resultClient = mock(SandboxResultClient.class);
        SandboxClientProperties clientProperties = new SandboxClientProperties();
        clientProperties.setResultSchema("v1");
        sweeper = new PartialCorrectionSweeper(properties, store, engineService, Optional.of(snapshots),
                new SandboxRunReconciler(resultClient, new SandboxResultAdapter(), processor, clientProperties));
    }

    // ---- the sandbox is down for much longer than twelve minutes, then comes back

    @Test
    void aSandboxDownForHalfAnHourDoesNotGiveTheCorrectionUpAndTheLaterRetriesRecoverIt() {
        sweepEveryMinute(1, 30);

        EngineCorrectionEntity stillWaiting = current();
        assertEquals(EngineCorrectionStatus.PARTIAL, stillWaiting.getStatus(), "past the old twelve minutes");
        assertEquals(4, stillWaiting.getRetryCount());
        verify(engineService, times(4)).dispatchOnly(any(), any(), any());
        assertTrue(announced().isEmpty(), "nothing is announced to Motor while it waits");

        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenReturn(finishedRun());
        sweepEveryMinute(31, 60);

        EngineCorrectionEntity recovered = current();
        assertEquals(EngineCorrectionStatus.COMPLETED, recovered.getStatus());
        assertEquals(RUN_ID, recovered.getExecution().getSandboxExecutionId());
        assertEquals(List.of(EngineCorrectionStatus.COMPLETED), announced().stream().map(Announced::status).toList());
        // The run of this correction was handed over once after the outage, never again.
        verify(engineService, times(5)).dispatchOnly(any(), any(), any());
    }

    @Test
    void aSandboxThatIsDownForTwoFullHoursAndComesBackRightAfterIsStillReachedByTheLastRetry() {
        sweepEveryMinute(1, 120);
        assertEquals(EngineCorrectionStatus.PARTIAL, current().getStatus());
        assertEquals(10, current().getRetryCount(), "ten dispatches failed during the two hours");

        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenReturn(finishedRun());
        sweepEveryMinute(121, 150);

        EngineCorrectionEntity recovered = current();
        assertEquals(EngineCorrectionStatus.COMPLETED, recovered.getStatus());
        assertEquals(RUN_ID, recovered.getExecution().getSandboxExecutionId());
        assertEquals(List.of(EngineCorrectionStatus.COMPLETED), announced().stream().map(Announced::status).toList());
    }

    @Test
    void aFinishedCorrectionIsLeftAloneByEveryLaterSweep() {
        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenReturn(finishedRun());
        sweepEveryMinute(1, 60);
        clearInvocations(engineService, resultClient);

        sweepEveryMinute(61, 400);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        verify(resultClient, never()).fetchResult(any());
        assertEquals(1, announced().size());
    }

    // ---- the sandbox is down for the whole window: given up, then requeued by a teacher

    @Test
    void anOutageBeyondTheWholeWindowEndsInErrorAndIsNotRetriedOnItsOwn() {
        sweepEveryMinute(1, 200);

        EngineCorrectionEntity givenUp = current();
        assertEquals(EngineCorrectionStatus.ERROR, givenUp.getStatus());
        assertEquals(CorrectionReason.RETRY_EXHAUSTED, givenUp.getReason());
        assertEquals(properties.getMaxRetries(), givenUp.getRetryCount());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
        clearInvocations(engineService);

        sandboxUp.set(true);
        sweepEveryMinute(201, 600);

        verify(engineService, never()).dispatchOnly(any(), any(), any());
        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());
    }

    @Test
    void aRequeuedCorrectionGetsAFreshWindowAndMotorIsToldErrorThenCompletedForTheSameCorrection() {
        sweepEveryMinute(1, 200);
        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());

        // The requeue happens long after max-age counted from the creation: the clock must restart.
        Instant requeuedAt = at(300);
        assertEquals(PartialCorrectionStore.RequeueResult.REQUEUED, store.requeue(partial.getId(), requeuedAt));
        reload();
        assertEquals(EngineCorrectionStatus.PARTIAL, current().getStatus());
        assertEquals(0, current().getRetryCount());

        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenReturn(finishedRun());
        clearInvocations(engineService);
        sweeper.sweep(requeuedAt.plus(Duration.ofSeconds(30)));
        reload();
        verify(engineService, never()).dispatchOnly(any(), any(), any());
        assertEquals(EngineCorrectionStatus.PARTIAL, current().getStatus(), "not given up by its original age");

        for (int minute = 1; minute <= 10; minute++) {
            sweeper.sweep(requeuedAt.plus(Duration.ofMinutes(minute)));
            reload();
        }

        EngineCorrectionEntity recovered = current();
        assertEquals(EngineCorrectionStatus.COMPLETED, recovered.getStatus());
        assertEquals(ExecutionStatus.DONE, recovered.getExecution().getStatus());
        List<Announced> announced = announced();
        assertEquals(List.of(EngineCorrectionStatus.ERROR, EngineCorrectionStatus.COMPLETED),
                announced.stream().map(Announced::status).toList());
        assertEquals(List.of(partial.getId(), partial.getId()), announced.stream().map(Announced::correctionId).toList());
    }

    @Test
    void aGivenUpCorrectionThatAlreadyHasARunCannotBeRequeuedBecauseSandboxNeverRunsItAgain() {
        // The run was accepted but never finished inside the window: given up by its age.
        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenThrow(new SandboxResultUnavailableException("gateway down"));
        sweepEveryMinute(1, 200);
        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());
        assertEquals(RUN_ID, current().getExecution().getSandboxExecutionId());

        CorrectionHasSandboxRunException refused = assertThrows(CorrectionHasSandboxRunException.class,
                () -> store.requeue(partial.getId(), at(300)));

        assertEquals(RUN_ID, refused.params().get("sandbox_execution_id"));
        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());
    }

    // ---- what the Sandbox confirmed about idempotency

    @Test
    void anIdempotencyConflictOnTheRetryClosesTheCorrectionOnceWithItsOwnReasonAndStopsRetrying() {
        sweepEveryMinute(1, 5);
        assertEquals(EngineCorrectionStatus.PARTIAL, current().getStatus());

        idempotencyConflict.set(true);
        sweepEveryMinute(6, 200);

        EngineCorrectionEntity closed = current();
        assertEquals(EngineCorrectionStatus.ERROR, closed.getStatus());
        assertEquals(CorrectionReason.SANDBOX_IDEMPOTENCY_CONFLICT, closed.getReason());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
        // One dispatch before the conflict, the one that got it, and nothing after: it is not retried.
        verify(engineService, times(2)).dispatchOnly(any(), any(), any());
    }

    @Test
    void aFailedRunTheSandboxReplaysForTheSameKeyIsATerminalEnvironmentFailureAndIsNotSentAgain() {
        // The first hand-over reached the Sandbox but its answer was lost; the run then failed there.
        // The retry gets the same run back (same key, same content), already failed.
        sandboxUp.set(true);
        when(resultClient.fetchResult(RUN_ID)).thenReturn(SandboxExecutionResultPayload.builder()
                .status("INTERNAL_ERROR").build());

        sweepEveryMinute(1, 300);

        EngineCorrectionEntity closed = current();
        assertEquals(EngineCorrectionStatus.ERROR, closed.getStatus());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, closed.getReason());
        assertEquals(RUN_ID, closed.getExecution().getSandboxExecutionId());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
        verify(engineService, times(1)).dispatchOnly(any(), any(), any());
        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(partial.getId(), at(400)));
    }

    // ---- the sweeper and the listener race for the same correction

    @Test
    void ifTheListenerFinalizesWhileTheSweeperIsReadingTheRunNothingIsDuplicatedOrOverwritten() {
        store.recordRetry(partial.getId(), RUN_ID);
        reload();
        // The sandbox still shows the run as running to the sweeper, but its notice reaches the
        // listener while that read is in flight and the listener commits first.
        when(resultClient.fetchResult(RUN_ID)).thenAnswer(call -> {
            processor.process(SandboxResult.builder().sandboxExecutionId(RUN_ID)
                    .runnerResult(EngineFixtures.twoPassingCases()).testsTotal(2).build());
            SandboxExecutionResultPayload running = SandboxExecutionResultPayload.builder().status("RUNNING").build();
            return running;
        });

        // Older than max-age, so the sweeper decides to give up right after the stale read.
        sweeper.sweep(at(properties.getMaxAge().toMinutes() + 5));
        reload();

        EngineCorrectionEntity finalized = current();
        assertEquals(EngineCorrectionStatus.COMPLETED, finalized.getStatus());
        assertNull(finalized.getReason(), "the give-up did not overwrite the result");
        assertNotNull(finalized.getQuality());
        assertEquals(List.of(EngineCorrectionStatus.COMPLETED), announced().stream().map(Announced::status).toList());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(finalized.getId());
        assertTrue(rows.stream().noneMatch(row -> "NOT_GRADED".equals(row.getState())));
    }

    @Test
    void ifTheSweeperGivesUpFirstTheLateNoticeOfTheRunIsIgnoredUntilATeacherRequeuesIt() {
        store.recordRetry(partial.getId(), RUN_ID);
        reload();
        when(resultClient.fetchResult(RUN_ID)).thenReturn(SandboxExecutionResultPayload.builder().status("RUNNING")
                .build());
        sweeper.sweep(at(properties.getMaxAge().toMinutes() + 5));
        reload();
        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());

        assertTrue(processor.process(SandboxResult.builder().sandboxExecutionId(RUN_ID)
                .runnerResult(EngineFixtures.twoPassingCases()).testsTotal(2).build()).isEmpty());
        reload();

        assertEquals(EngineCorrectionStatus.ERROR, current().getStatus());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
    }

    private void sweepEveryMinute(int fromMinute, int toMinute) {
        for (int minute = fromMinute; minute <= toMinute; minute++) {
            sweeper.sweep(at(minute));
            reload();
        }
    }

    private Instant at(long minutesAfterCreation) {
        return created.plus(Duration.ofMinutes(minutesAfterCreation));
    }

    private SandboxExecutionResultPayload finishedRun() {
        SandboxExecutionResultPayload finished = SandboxFixtures.suiteRan(2, 0);
        finished.setStatus("COMPLETED");
        return finished;
    }

    private EngineCorrectionEntity current() {
        return correctionRepository.findById(partial.getId()).orElseThrow();
    }

    private record Announced(EngineCorrectionStatus status, BigDecimal quality, UUID correctionId) {
    }

    private List<Announced> announced() {
        return mockingDetails(motorPublisher).getInvocations().stream()
                .map(call -> new Announced(call.getArgument(1), call.getArgument(2), call.getArgument(3)))
                .toList();
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
