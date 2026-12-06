package ar.edu.utn.frc.tup.p4.engine.sweeper;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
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
import ar.edu.utn.frc.tup.p4.services.DatabaseEvaluationProfileProvider;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;
import ar.edu.utn.frc.tup.p4.services.ExecutionMapper;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockingDetails;

/**
 * The database side of the sweeper against the real schema, and the guarantee
 * that finishing a correction is decided once: whichever of the listener (through the
 * processor) and the sweeper (through the store) finalizes it first wins, and the other
 * finds nothing partial left, so Motor is told a single time.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({PartialCorrectionStore.class, SandboxResultProcessor.class, EngineCorrectionWriter.class,
        EngineCorrectionMapper.class, ExecutionMapper.class, EvaluationProfileMapper.class, EngineProfileSeeder.class,
        DatabaseEvaluationProfileProvider.class, PartialCorrectionStoreTest.CompletionConfiguration.class})
class PartialCorrectionStoreTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private static final String NEW_EXECUTION_ID = "7c1d2e3f-0000-4000-8000-000000000002";

    @TestConfiguration
    static class CompletionConfiguration {

        @Bean
        EvaluationCompletionService evaluationCompletionService() {
            return new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                    List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                            new ComplexityEvaluator(), new StyleEvaluator()));
        }

        @Bean
        SimpleMeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired
    private SimpleMeterRegistry meterRegistry;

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

    private AttemptEntity attempt;

    private EngineCorrectionEntity partial;

    @BeforeEach
    void storesAPartialCorrection() {
        seeder.seed();
        EvaluationProfile profile = profileProvider.findProfile("advanced").orElseThrow();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        partial = writer.save(attempt, profile, EngineFixtures.pending(profile));
        partial.getExecution().recordSandboxExecutionId(EXECUTION_ID);
        reload();
    }

    @Test
    void findsThePartialCorrectionsOlderThanTheInstantWithTheirRun() {
        List<PendingRun> stale = store.findStale(Instant.now().plus(Duration.ofMinutes(1)), 10);

        assertEquals(1, stale.size());
        PendingRun run = stale.get(0);
        assertEquals(partial.getId(), run.correctionId());
        assertEquals(attempt.getId(), run.attemptId());
        assertEquals(EXECUTION_ID, run.sandboxExecutionId());
        assertEquals(0, run.retryCount());
    }

    @Test
    void readsTheRubricOfAPartialCorrectionOnDemand() {
        assertEquals("advanced", store.findProfile(partial.getId()).orElseThrow().getId());
        assertTrue(store.findProfile(UUID.randomUUID()).isEmpty());
    }

    @Test
    void doesNotFindTheCorrectionsYoungerThanTheInstant() {
        assertTrue(store.findStale(Instant.now().minus(Duration.ofMinutes(1)), 10).isEmpty());
    }

    @Test
    void doesNotFindTheCorrectionsThatAreNotPartial() {
        processor.process(result(EXECUTION_ID));
        reload();

        assertTrue(store.findStale(Instant.now().plus(Duration.ofMinutes(1)), 10).isEmpty());
    }

    @Test
    void aRetryIsCountedButTheRunIdAlreadyThereIsNeverReplaced() {
        store.recordRetry(partial.getId(), NEW_EXECUTION_ID);
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(1, correction.getRetryCount());
        assertEquals(EXECUTION_ID, correction.getExecution().getSandboxExecutionId());
        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
    }

    @Test
    void aRetryRecordsTheRunIdWhenTheCorrectionHadNone() {
        correctionRepository.findById(partial.getId()).orElseThrow().getExecution().recordSandboxExecutionId(null);
        reload();

        store.recordRetry(partial.getId(), NEW_EXECUTION_ID);
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(1, correction.getRetryCount());
        assertEquals(NEW_EXECUTION_ID, correction.getExecution().getSandboxExecutionId());
    }

    @Test
    void aRetryWithoutARunIdKeepsTheOneItAlreadyHad() {
        store.recordRetry(partial.getId(), null);
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(1, correction.getRetryCount());
        assertEquals(EXECUTION_ID, correction.getExecution().getSandboxExecutionId());
    }

    @Test
    void givingUpMarksTheCorrectionAsErrorWithoutQualityAndTellsMotor() {
        assertTrue(store.giveUp(partial.getId()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.ERROR, correction.getStatus());
        assertNull(correction.getQuality());
        assertEquals(CorrectionReason.RETRY_EXHAUSTED, correction.getReason());
        assertNotNull(correction.getFeedback());
        assertNull(correction.getSuggestedVerdict());
        List<Announced> announced = announced();
        assertEquals(1, announced.size());
        assertEquals(attempt.getId(), announced.get(0).attemptId());
        assertEquals(EngineCorrectionStatus.ERROR, announced.get(0).status());
        assertNull(announced.get(0).quality());
        assertEquals(partial.getId(), announced.get(0).correctionId());
    }

    @Test
    void givingUpLeavesNothingWaitingAndIsCounted() {
        double before = meterRegistry.counter("engine.correction.not_graded", "reason", "RETRY_EXHAUSTED").count();

        assertTrue(store.giveUp(partial.getId()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertTrue(rows.stream().noneMatch(row -> "PENDING_SANDBOX".equals(row.getState())));
        assertTrue(rows.stream().anyMatch(row -> "NOT_GRADED".equals(row.getState())));
        assertEquals(before + 1, meterRegistry.get("engine.correction.not_graded")
                .tag("reason", "RETRY_EXHAUSTED").counter().count());
    }

    @Test
    void aCorrectionThatIsNotPartialAnymoreIsNeitherGivenUpNorRetried() {
        processor.process(result(EXECUTION_ID));
        reload();

        assertFalse(store.giveUp(partial.getId()));
        store.recordRetry(partial.getId(), NEW_EXECUTION_ID);
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.COMPLETED, correction.getStatus());
        assertEquals(0, correction.getRetryCount());
        assertEquals(EXECUTION_ID, correction.getExecution().getSandboxExecutionId());
    }

    @Test
    void anUnknownCorrectionIsNotGivenUp() {
        assertFalse(store.giveUp(UUID.randomUUID()));
    }

    @Test
    void ifTheListenerFinalizesFirstTheSweeperCannotGiveUpAndMotorIsToldOnce() {
        Optional<?> completed = processor.process(result(EXECUTION_ID));
        reload();

        assertTrue(completed.isPresent());
        assertFalse(store.giveUp(partial.getId()));
        List<Announced> announced = announced();
        assertEquals(1, announced.size());
        assertEquals(EngineCorrectionStatus.COMPLETED, announced.get(0).status());
        assertEquals(attempt.getId(), announced.get(0).attemptId());
    }

    @Test
    void ifTheSweeperGivesUpFirstTheListenerCannotFinalizeAndMotorIsToldOnce() {
        assertTrue(store.giveUp(partial.getId()));
        reload();

        Optional<?> completed = processor.process(result(EXECUTION_ID));

        assertTrue(completed.isEmpty());
        List<Announced> announced = announced();
        assertEquals(1, announced.size());
        assertEquals(EngineCorrectionStatus.ERROR, announced.get(0).status());
    }

    @Test
    void finalizingACorrectionThroughTheProcessorAnnouncesItsQuality() {
        processor.process(result(EXECUTION_ID));

        List<Announced> announced = announced();
        assertEquals(1, announced.size());
        assertEquals(EngineCorrectionStatus.COMPLETED, announced.get(0).status());
        assertEquals(0, EngineFixtures.completed(profileProvider.findProfile("advanced").orElseThrow()).getQuality()
                .compareTo(announced.get(0).quality()));
    }

    @Test
    void aResultForARunNobodyRecordedAnnouncesNothing() {
        processor.process(result(NEW_EXECUTION_ID));

        assertEquals(0, announced().size());
    }

    // ---- requeue of a given-up correction

    @Test
    void requeuingAGivenUpCorrectionPutsItBackInTheQueueAsItWasBeforeGivingUp() {
        withoutRunId();
        store.recordRetry(partial.getId(), null);
        store.giveUp(partial.getId());
        reload();
        Instant requeuedAt = Instant.now().plus(Duration.ofHours(5)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);

        assertEquals(PartialCorrectionStore.RequeueResult.REQUEUED, store.requeue(partial.getId(), requeuedAt));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
        assertEquals(0, correction.getRetryCount());
        assertNull(correction.getReason());
        assertNull(correction.getFeedback());
        assertNull(correction.getQuality());
        assertEquals(requeuedAt, correction.queueClockStart());
        assertEquals(ExecutionStatus.WAITING, correction.getExecution().getStatus());
        assertNull(correction.getExecution().getSandboxExecutionId());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertTrue(rows.stream().noneMatch(row -> "NOT_GRADED".equals(row.getState())));
        assertTrue(rows.stream().anyMatch(row -> "PENDING_SANDBOX".equals(row.getState())));
        assertTrue(rows.stream().filter(row -> "PENDING_SANDBOX".equals(row.getState()))
                .allMatch(row -> row.getWeight() != null && row.getSubScore() == null));
    }

    @Test
    void requeuingIsCountedAndNothingIsAnnouncedToMotorByTheRequeueItself() {
        withoutRunId();
        store.giveUp(partial.getId());
        reload();
        double before = meterRegistry.counter("engine.correction.requeued").count();
        int announcedBefore = announced().size();

        store.requeue(partial.getId(), Instant.now());

        assertEquals(before + 1, meterRegistry.get("engine.correction.requeued").counter().count());
        assertEquals(announcedBefore, announced().size());
    }

    @Test
    void givingUpIsCountedWithItsOwnCounter() {
        double before = meterRegistry.counter("engine.correction.given_up").count();

        store.giveUp(partial.getId());

        assertEquals(before + 1, meterRegistry.get("engine.correction.given_up").counter().count());
    }

    @Test
    void requeuingTwiceChangesNothingTheSecondTime() {
        withoutRunId();
        store.giveUp(partial.getId());
        reload();
        Instant firstRequeue = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        store.requeue(partial.getId(), firstRequeue);
        reload();
        double counted = meterRegistry.get("engine.correction.requeued").counter().count();

        assertEquals(PartialCorrectionStore.RequeueResult.ALREADY_QUEUED,
                store.requeue(partial.getId(), firstRequeue.plusSeconds(60)));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
        assertEquals(firstRequeue, correction.queueClockStart(), "the clock was not restarted again");
        assertEquals(counted, meterRegistry.get("engine.correction.requeued").counter().count());
    }

    @Test
    void aCorrectionThatWasNeverGivenUpIsNotRequeueable() {
        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(partial.getId(), Instant.now()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
        assertEquals(correction.getCreationDatetime(), correction.queueClockStart());
    }

    @Test
    void aCompletedCorrectionIsNotRequeueable() {
        processor.process(result(EXECUTION_ID));
        reload();

        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(partial.getId(), Instant.now()));
        reload();

        assertEquals(EngineCorrectionStatus.COMPLETED,
                correctionRepository.findById(partial.getId()).orElseThrow().getStatus());
    }

    @Test
    void anErrorThatIsAVerdictAboutTheRunIsNotRequeueable() {
        processor.process(SandboxResult.builder().sandboxExecutionId(EXECUTION_ID)
                .ungradedReason(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT).ungradedFeedback("environment")
                .build());
        reload();
        assertEquals(EngineCorrectionStatus.ERROR,
                correctionRepository.findById(partial.getId()).orElseThrow().getStatus());

        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(partial.getId(), Instant.now()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.ERROR, correction.getStatus());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, correction.getReason());
    }

    @Test
    void anUnknownCorrectionIsNotRequeueable() {
        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(UUID.randomUUID(), Instant.now()));
    }

    @Test
    void aRequeuedCorrectionIsStaleOnlyOnceTheMinimumAgeCountedFromTheRequeueHasPassed() {
        withoutRunId();
        store.giveUp(partial.getId());
        reload();
        Instant requeuedAt = Instant.now().plus(Duration.ofHours(5)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        store.requeue(partial.getId(), requeuedAt);
        reload();

        assertTrue(store.findStale(requeuedAt.minus(Duration.ofMinutes(2)), 10).isEmpty(),
                "created long before, but queued only now");
        List<PendingRun> stale = store.findStale(requeuedAt.plus(Duration.ofMinutes(1)), 10);
        assertEquals(1, stale.size());
        assertEquals(requeuedAt, stale.get(0).queuedAt());
        assertEquals(0, stale.get(0).retryCount());
    }

    @Test
    void aGivenUpCorrectionThatAlreadyHasASandboxRunCannotBeRequeued() {
        store.giveUp(partial.getId());
        reload();
        double requeuedBefore = meterRegistry.counter("engine.correction.requeued").count();

        CorrectionHasSandboxRunException refused = assertThrows(CorrectionHasSandboxRunException.class,
                () -> store.requeue(partial.getId(), Instant.now()));
        reload();

        assertTrue(refused.getMessage().contains(EXECUTION_ID));
        assertEquals(EXECUTION_ID, refused.params().get("sandbox_execution_id"));
        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.ERROR, correction.getStatus());
        assertEquals(CorrectionReason.RETRY_EXHAUSTED, correction.getReason());
        assertEquals(requeuedBefore, meterRegistry.counter("engine.correction.requeued").count());
    }

    @Test
    void anIdempotencyConflictClosesTheCorrectionWithItsOwnReasonAndCounter() {
        double conflictsBefore = meterRegistry.counter("engine.correction.idempotency_conflict").count();
        double notGradedBefore = meterRegistry.counter("engine.correction.not_graded", "reason",
                "SANDBOX_IDEMPOTENCY_CONFLICT").count();
        double givenUpBefore = meterRegistry.counter("engine.correction.given_up").count();
        assertTrue(store.closeOnIdempotencyConflict(partial.getId()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.ERROR, correction.getStatus());
        assertEquals(CorrectionReason.SANDBOX_IDEMPOTENCY_CONFLICT, correction.getReason());
        assertNotNull(correction.getFeedback());
        assertNull(correction.getQuality());
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
        assertEquals(conflictsBefore + 1, meterRegistry.get("engine.correction.idempotency_conflict").counter().count());
        assertEquals(notGradedBefore + 1, meterRegistry.get("engine.correction.not_graded")
                .tag("reason", "SANDBOX_IDEMPOTENCY_CONFLICT").counter().count());
        assertEquals(givenUpBefore, meterRegistry.counter("engine.correction.given_up").count());
    }

    @Test
    void aWebStackThatCouldNotTravelClosesTheCorrectionWithItsOwnReasonAndCounter() {
        double notGradedBefore = meterRegistry.counter("engine.correction.not_graded", "reason",
                "WEB_STACK_NOT_DISPATCHABLE").count();
        double givenUpBefore = meterRegistry.counter("engine.correction.given_up").count();
        assertTrue(store.closeNotDispatchable(partial.getId()));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(partial.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.ERROR, correction.getStatus());
        assertEquals(CorrectionReason.WEB_STACK_NOT_DISPATCHABLE, correction.getReason());
        assertNotNull(correction.getFeedback());
        assertNull(correction.getQuality());
        assertEquals(List.of(EngineCorrectionStatus.ERROR), announced().stream().map(Announced::status).toList());
        assertEquals(notGradedBefore + 1, meterRegistry.get("engine.correction.not_graded")
                .tag("reason", "WEB_STACK_NOT_DISPATCHABLE").counter().count());
        assertEquals(givenUpBefore, meterRegistry.counter("engine.correction.given_up").count());
        assertFalse(store.closeNotDispatchable(partial.getId()), "an ERROR is not closed twice");
    }

    @Test
    void aCorrectionClosedByAnIdempotencyConflictIsNotRequeueableAndIsNotClosedTwice() {
        store.closeOnIdempotencyConflict(partial.getId());
        reload();

        assertEquals(PartialCorrectionStore.RequeueResult.NOT_REQUEUEABLE, store.requeue(partial.getId(), Instant.now()));
        assertFalse(store.closeOnIdempotencyConflict(partial.getId()));
        assertEquals(1, announced().size());
    }

    @Test
    void theGiveUpFeedbackIsWrittenForTheStudentInSpanish() {
        assertTrue(store.giveUp(partial.getId()));
        reload();

        assertStudentFeedbackIsInSpanish();
    }

    @Test
    void theIdempotencyConflictFeedbackIsWrittenForTheStudentInSpanish() {
        assertTrue(store.closeOnIdempotencyConflict(partial.getId()));
        reload();

        assertStudentFeedbackIsInSpanish();
    }

    @Test
    void theNotDispatchableFeedbackIsWrittenForTheStudentInSpanish() {
        assertTrue(store.closeNotDispatchable(partial.getId()));
        reload();

        assertStudentFeedbackIsInSpanish();
    }

    private void assertStudentFeedbackIsInSpanish() {
        String feedback = correctionRepository.findById(partial.getId()).orElseThrow().getFeedback();
        assertTrue(feedback.contains("No se pudo completar la corrección"));
        assertTrue(feedback.contains("docente"));
        assertFalse(feedback.contains("The correction could not be completed"));
    }

    private void withoutRunId() {
        correctionRepository.findById(partial.getId()).orElseThrow().getExecution().recordSandboxExecutionId(null);
        reload();
    }

    private record Announced(String attemptId, EngineCorrectionStatus status, BigDecimal quality,
            UUID correctionId) {
    }

    private List<Announced> announced() {
        return mockingDetails(motorPublisher).getInvocations().stream()
                .map(call -> new Announced(call.getArgument(0), call.getArgument(1), call.getArgument(2),
                        call.getArgument(3)))
                .toList();
    }

    private SandboxResult result(String sandboxExecutionId) {
        return SandboxResult.builder().sandboxExecutionId(sandboxExecutionId)
                .runnerResult(EngineFixtures.twoPassingCases()).testsTotal(2).build();
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
