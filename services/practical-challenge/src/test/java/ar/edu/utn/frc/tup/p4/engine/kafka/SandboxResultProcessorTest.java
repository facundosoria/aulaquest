package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;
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
import org.springframework.boot.test.context.TestConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Finalization of a partial correction from a sandbox result, against the real
 * schema: the same aggregation as the synchronous mode, applied in place, and
 * idempotent.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({SandboxResultProcessor.class, EngineCorrectionWriter.class, EngineCorrectionMapper.class,
        ExecutionMapper.class, EvaluationProfileMapper.class, EngineProfileSeeder.class,
        DatabaseEvaluationProfileProvider.class, SandboxResultProcessorTest.CompletionConfiguration.class,
        ar.edu.utn.frc.tup.p4.services.RepositoryGradingEvidenceListener.class})
class SandboxResultProcessorTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private static final String OTHER_EXECUTION_ID = "7c1d2e3f-0000-4000-8000-000000000002";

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
    private SandboxResultProcessor processor;

    @Autowired
    private EngineCorrectionWriter writer;

    @MockitoBean
    private MotorCorrectionPublisher motorPublisher;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.services.RepositoryGradingRouteTrigger routeTrigger;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider profileProvider;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private TestExecutionJpaRepository testExecutionRepository;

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

    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository executions;

    private AttemptEntity attempt;

    private EvaluationProfile profile;

    @BeforeEach
    void storesAPartialCorrection() {
        seeder.seed();
        profile = profileProvider.findProfile("advanced").orElseThrow();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
        writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();
        recordRunId(latest(EngineCorrectionStatus.PARTIAL).orElseThrow(), EXECUTION_ID);
    }

    @Test
    void completesThePartialCorrectionWithTheSameResultAsTheSynchronousMode() {
        EngineResult expected = EngineFixtures.completed(profile);

        EngineResult result = processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
        reload();

        assertEquals(expected.getStatus(), result.getStatus());
        assertEquals(0, expected.getQuality().compareTo(result.getQuality()));
        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals(0, expected.getQuality().compareTo(correction.getQuality()));
        assertEquals("PASSED", correction.getSuggestedVerdict());
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        assertEquals(EXECUTION_ID, correction.getExecution().getSandboxExecutionId());
        assertEquals(50L, correction.getExecution().getExecutionTime());
        assertEquals(2, testExecutionRepository.findAllByExecutionId(correction.getExecution().getId()).size());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertEquals(4, rows.size());
        assertTrue(rows.stream().allMatch(row -> "COMPLETED".equals(row.getState())));
        assertTrue(row(rows, "COMPLEXITY").getEvidence().contains(EngineFixtures.COMPLEXITY_FINDING));
        assertTrue(row(rows, "CORRECTNESS").getEvidence().contains("\"tests_passed\":2"));
    }

    @Test
    void anUnchangedSubmissionIsClosedWithQualityZeroAndAFailedGateAndThatIsWhatMotorIsTold() {
        var changes = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionChangeService.class);
        org.mockito.Mockito.when(changes.findUnchanged(attempt.getId())).thenReturn(Optional.of(Boolean.TRUE));
        processor.setUnchangedSubmissionGrading(
                new ar.edu.utn.frc.tup.p4.engine.completion.UnchangedSubmissionGrading(changes));

        EngineResult result;
        try {
            result = processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
        } finally {
            processor.setUnchangedSubmissionGrading(null);
        }
        reload();

        assertEquals(0, BigDecimal.ZERO.compareTo(result.getQuality()));
        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(correction.getQuality()));
        assertEquals("NOT_PASSED", correction.getSuggestedVerdict());
        assertEquals(Boolean.FALSE, correction.getTypeGateMet());
        verify(motorPublisher).publish(org.mockito.ArgumentMatchers.eq(attempt.getId()),
                org.mockito.ArgumentMatchers.eq(EngineCorrectionStatus.COMPLETED),
                org.mockito.ArgumentMatchers.argThat(quality -> quality.signum() == 0),
                org.mockito.ArgumentMatchers.eq(correction.getId()));
    }

    @Test
    void completesTheNewestOfSeveralDuplicateExecutionsAndClosesTheOlderOnesWithoutPublishing() {
        java.util.UUID olderId = latest(EngineCorrectionStatus.PARTIAL).orElseThrow().getId();
        java.util.UUID newerId = storeDuplicateOfTheRun();
        java.time.Instant created = java.time.Instant.parse("2026-10-23T19:02:35Z");
        setCreated(olderId, created);
        setCreated(newerId, created.plusSeconds(1));
        assertEquals(2, executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(EXECUTION_ID).size());
        assertTrue(processor.hasPending(EXECUTION_ID));
        assertEquals(2, stalePartialCorrections());

        processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
        reload();

        EngineCorrectionEntity effective = correctionRepository.findById(newerId).orElseThrow();
        EngineCorrectionEntity duplicate = correctionRepository.findById(olderId).orElseThrow();
        assertEquals(EngineCorrectionStatus.COMPLETED, effective.getStatus());
        assertFalse(effective.isEvidenceOnly());
        assertEquals(EngineCorrectionStatus.ERROR, duplicate.getStatus());
        assertTrue(duplicate.isEvidenceOnly());
        assertEquals(ExecutionStatus.DONE, duplicate.getExecution().getStatus());
        assertTrue(dimensionRepository.findAllByEngineCorrectionId(olderId).stream()
                .noneMatch(row -> "WAITING".equals(row.getState())));
        verify(motorPublisher).publish(org.mockito.ArgumentMatchers.eq(attempt.getId()),
                org.mockito.ArgumentMatchers.eq(EngineCorrectionStatus.COMPLETED),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(newerId));
        org.mockito.Mockito.verifyNoMoreInteractions(motorPublisher);
        assertFalse(processor.hasPending(EXECUTION_ID));
        assertTrue(processor.process(result(EngineFixtures.twoPassingCases(), 2)).isEmpty());
        // The sweeper has nothing left to look at: one pass settled the whole group.
        assertEquals(0, stalePartialCorrections());
        // The readers of an attempt still see exactly one effective correction: the completed one.
        assertEquals(newerId, correctionRepository
                .findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attempt.getId(),
                        EngineCorrectionStatus.PARTIAL).orElseThrow().getId());
        assertEquals(newerId, correctionRepository
                .findFirstByAttemptIdAndEvidenceOnlyFalseOrderByCreationDatetimeDesc(attempt.getId())
                .orElseThrow().getId());
        assertEquals(1, correctionRepository.findAll().stream()
                .filter(c -> c.getAttempt().getId().equals(attempt.getId()))
                .filter(c -> !c.isEvidenceOnly()).count());
    }

    @Test
    void theExecutionIdBreaksTheTieOfDuplicatesCreatedAtTheSameInstant() {
        java.util.UUID firstId = latest(EngineCorrectionStatus.PARTIAL).orElseThrow().getId();
        java.util.UUID secondId = storeDuplicateOfTheRun();
        java.time.Instant created = java.time.Instant.parse("2026-10-23T19:02:35Z");
        setCreated(firstId, created);
        setCreated(secondId, created);
        boolean firstHasTheGreaterExecutionId = correctionRepository.findById(firstId).orElseThrow()
                .getExecution().getId().compareTo(correctionRepository.findById(secondId).orElseThrow()
                        .getExecution().getId()) > 0;
        java.util.UUID expected = firstHasTheGreaterExecutionId ? firstId : secondId;

        processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
        reload();

        assertEquals(EngineCorrectionStatus.COMPLETED, correctionRepository.findById(expected).orElseThrow().getStatus());
        assertEquals(1, completedOfAttempt());
        assertFalse(processor.hasPending(EXECUTION_ID));
    }

    @Test
    void gradesWithTheRuleVersionPinnedToTheAttemptBinding() {
        ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading grading =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading.class);
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> invocation.<EngineResult>getArgument(1));
        ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService bindings =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService.class);
        org.mockito.Mockito.when(bindings.typeRuleVersion(org.mockito.ArgumentMatchers.any())).thenReturn(1);
        processor.setBugFixGrading(grading);
        processor.setTemplateBindings(bindings);
        try {
            processor.process(result(EngineFixtures.twoPassingCases(), 2));

            org.mockito.Mockito.verify(grading).apply(org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(1));
        } finally {
            processor.setBugFixGrading(null);
            processor.setTemplateBindings(null);
        }
    }

    @Test
    void storesTheQualityTheBugFixRuleLeaves() {
        ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading grading =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading.class);
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> invocation.<EngineResult>getArgument(1)
                .toBuilder().quality(java.math.BigDecimal.ZERO).build());
        processor.setBugFixGrading(grading);
        try {
            processor.process(result(EngineFixtures.twoPassingCases(), 2));
            reload();

            EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
            assertEquals(0, java.math.BigDecimal.ZERO.compareTo(correction.getQuality()));
        } finally {
            processor.setBugFixGrading(null);
        }
    }

    @Test
    void storesTheEvidenceTheRefactoringRuleLeaves() {
        RefactoringGrading grading = org.mockito.Mockito.mock(RefactoringGrading.class);
        String baselineId = java.util.UUID.randomUUID().toString();
        String evidence = "{\"refactoring\":{\"behavior\":{\"preserved\":true}}}";
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> invocation.<EngineResult>getArgument(1)
                .toBuilder().evaluatedRefactoringBaselineId(baselineId).refactoringEvidence(evidence).build());
        processor.setRefactoringGrading(grading);
        try {
            processor.process(result(EngineFixtures.twoPassingCases(), 2));
            reload();

            EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
            assertEquals(baselineId, correction.getEvaluatedRefactoringBaselineId().toString());
            assertEquals(evidence, correction.getRefactoringEvidence());
        } finally {
            processor.setRefactoringGrading(null);
        }
    }

    @Test
    void storesAFailedMandatoryGateWithTheCorrection() {
        RefactoringGrading grading = org.mockito.Mockito.mock(RefactoringGrading.class);
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(invocation ->
                invocation.<EngineResult>getArgument(1).toBuilder().typeGateMet(false).build());
        processor.setRefactoringGrading(grading);
        try {
            processor.process(result(EngineFixtures.twoPassingCases(), 2));
            reload();

            assertEquals(Boolean.FALSE, latest(EngineCorrectionStatus.COMPLETED).orElseThrow().getTypeGateMet());
        } finally {
            processor.setRefactoringGrading(null);
        }
    }

    @Test
    void aCorrectionWithoutAnyGateKeepsTheGateEmpty() {
        processor.process(result(EngineFixtures.twoPassingCases(), 2));
        reload();

        assertEquals(null, latest(EngineCorrectionStatus.COMPLETED).orElseThrow().getTypeGateMet());
    }

    @Test
    void sendsToTheTeacherARunItCannotStatisticallyAnalyze() {
        RefactoringGrading grading = org.mockito.Mockito.mock(RefactoringGrading.class);
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenThrow(
                        new ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException(
                                org.springframework.http.HttpStatus.CONFLICT,
                                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode
                                        .PRACTICAL_REFACTORING_METRICS_UNAVAILABLE,
                                "The submitted solution has no deterministic static analysis to compare"));
        processor.setRefactoringGrading(grading);
        try {
            EngineResult result = processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
            reload();

            assertEquals(EngineResultStatus.ERROR, result.getStatus());
            EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
            assertEquals(CorrectionReason.REFACTORING_METRICS_UNAVAILABLE, stored.getReason());
            verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.ERROR, null, stored.getId());
        } finally {
            processor.setRefactoringGrading(null);
        }
    }

    @Test
    void sendsToTheTeacherARunItsBugFixBaselineCanNoLongerGrade() {
        ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading grading =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading.class);
        org.mockito.Mockito.when(grading.apply(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenThrow(
                        new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException(
                                org.springframework.http.HttpStatus.CONFLICT,
                                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                                "The evaluated attempt references a baseline that does not match its pinned commits"));
        processor.setBugFixGrading(grading);
        try {
            EngineResult result = processor.process(result(EngineFixtures.twoPassingCases(), 2)).orElseThrow();
            reload();

            assertEquals(EngineResultStatus.ERROR, result.getStatus());
            EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
            assertEquals(CorrectionReason.BUG_FIX_BASELINE_UNAVAILABLE, stored.getReason());
            assertEquals(SandboxResultProcessor.BASELINE_UNAVAILABLE_FEEDBACK, stored.getFeedback());
            verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.ERROR, null, stored.getId());
        } finally {
            processor.setBugFixGrading(null);
        }
    }

    @Test
    void aFailingCaseCapsTheOtherDimensionsInTheStoredRows() {
        RunnerResult failing = RunnerResult.of(null, List.of(
                EngineFixtures.aCase("MainTest#adds", true, false), EngineFixtures.aCase("MainTest#subtracts", false, false)));

        processor.process(result(failing, 2));
        reload();

        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals("NOT_PASSED", correction.getSuggestedVerdict());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertEquals(0.0, row(rows, "STYLE").getContribution());
        assertEquals("MainTest", testExecutionRepository.findAllByExecutionId(correction.getExecution().getId())
                .get(0).getTestClassname());
    }

    @Test
    void aSolutionThatDidNotCompileEndsAsNoCompileWithOnlyTheStaticDimensions() {
        processor.process(result(RunnerResult.of("Main.java:3: error", List.of()), 0));
        reload();

        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        assertNull(correction.getQuality());
        assertEquals("NOT_PASSED", correction.getSuggestedVerdict());
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        assertNull(correction.getExecution().getExecutionTime());
        assertTrue(testExecutionRepository.findAllByExecutionId(correction.getExecution().getId()).isEmpty());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(row -> "COMPLETED".equals(row.getState())));
    }

    @Test
    void aSecondDeliveryOfTheSameResultIsIgnored() {
        assertTrue(processor.process(result(EngineFixtures.twoPassingCases(), 2)).isPresent());
        reload();
        Long versionAfterFirst = latest(EngineCorrectionStatus.COMPLETED).orElseThrow().getVersion();

        Optional<EngineResult> second = processor.process(result(EngineFixtures.twoPassingCases(), 2));
        reload();

        assertTrue(second.isEmpty());
        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals(versionAfterFirst, correction.getVersion());
        assertEquals(2, testExecutionRepository.findAllByExecutionId(correction.getExecution().getId()).size());
    }

    @Test
    @org.springframework.test.annotation.DirtiesContext(methodMode = org.springframework.test.annotation.DirtiesContext.MethodMode.AFTER_METHOD)
    void llmEvidenceNeverPublishesTheInternalGradeAndRemainsRecoverable() {
        createLlmAttempt();
        String run = java.util.UUID.randomUUID().toString();
        var evidence = writer.save(attempt, profile, EngineFixtures.pending(profile));
        assertTrue(evidence.isEvidenceOnly());
        recordRunId(evidence, run);
        processor.process(result(run, EngineFixtures.twoPassingCases(), 2));
        reload();
        assertTrue(latest(EngineCorrectionStatus.COMPLETED).orElseThrow().isEvidenceOnly());
        verifyNoInteractions(motorPublisher, routeTrigger);
        assertTrue(executions.findUnroutedGradingRuns(org.springframework.data.domain.PageRequest.of(0, 20))
                .contains(run));
        org.springframework.test.context.transaction.TestTransaction.flagForCommit();
        org.springframework.test.context.transaction.TestTransaction.end();
        verify(routeTrigger).afterInternalCorrection(run);
    }

    @Test
    void llmCompilationFailurePublishesOnlyADeterministicZeroWithoutInference() {
        createLlmAttempt();
        var evidence = writer.save(attempt, profile, EngineFixtures.pending(profile));
        recordRunId(evidence, OTHER_EXECUTION_ID);
        var completed = processor.process(result(OTHER_EXECUTION_ID,
                RunnerResult.of("Main.java:3: error", List.of()), 0)).orElseThrow();
        reload();
        var correction = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        assertFalse(correction.isEvidenceOnly());
        assertNull(correction.getQuality()); // NO_COMPILE maps to final_quality=0 through the existing Motor contract.
        verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.NO_COMPILE,
                completed.getQuality(), correction.getId());
        verifyNoInteractions(routeTrigger);
    }

    private void createLlmAttempt() {
        var rubricId = java.util.UUID.randomUUID();
        entityManager.persist(ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity.builder()
                .id(rubricId).practicalChallengeId(attempt.getPracticalChallenge().getId()).version(1)
                .promptTemplateVersion("test-v1").rubricContent("{}").createdAt(java.time.Instant.now()).build());
        var llmAttempt = AttemptEntity.builder().id(java.util.UUID.randomUUID().toString())
                .practicalChallenge(attempt.getPracticalChallenge()).studentId("llm-student")
                .repositoryUrl(attempt.getRepositoryUrl()).creationDatetime(java.time.Instant.now()).build();
        llmAttempt.pinLlmGradingVersion(rubricId);
        llmAttempt.pinGradingEvaluator(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        attempt = attemptRepository.saveAndFlush(llmAttempt);
    }

    @Test
    void aResultForARunNobodyRecordedIsIgnored() {
        SandboxResult unknown = result(OTHER_EXECUTION_ID, EngineFixtures.twoPassingCases(), 2);

        assertTrue(processor.process(unknown).isEmpty());
        assertTrue(latest(EngineCorrectionStatus.PARTIAL).isPresent());
    }

    @Test
    void theResultCompletesOnlyTheCorrectionOfItsRunAndLeavesTheOthersPartial() throws InterruptedException {
        EngineCorrectionEntity first = latest(EngineCorrectionStatus.PARTIAL).orElseThrow();
        Thread.sleep(5);
        writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();
        recordRunId(latest(EngineCorrectionStatus.PARTIAL).orElseThrow(), OTHER_EXECUTION_ID);

        processor.process(result(EngineFixtures.twoPassingCases(), 2));
        reload();

        assertEquals(first.getId(), latest(EngineCorrectionStatus.COMPLETED).orElseThrow().getId());
        assertNotEquals(first.getId(), latest(EngineCorrectionStatus.PARTIAL).orElseThrow().getId());
    }

    @Test
    void aPartialCorrectionIsPendingUntilItsRunIsCompleted() {
        assertTrue(processor.hasPending(EXECUTION_ID));
        assertFalse(processor.hasPending(OTHER_EXECUTION_ID));

        processor.process(result(EngineFixtures.twoPassingCases(), 2));
        reload();

        assertFalse(processor.hasPending(EXECUTION_ID));
    }

    @Test
    void aRunCutShortIsCompletedWithTheDynamicDimensionsAtZero() {
        EngineResult result = processor.process(new SandboxResultAdapter().cutShort(EXECUTION_ID)).orElseThrow();
        reload();

        assertEquals(EngineResultStatus.COMPLETED, result.getStatus());
        EngineCorrectionEntity correction = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals("NOT_PASSED", correction.getSuggestedVerdict());
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(correction.getId());
        assertEquals(0.0, row(rows, "CORRECTNESS").getContribution());
        assertEquals(0.0, row(rows, "PERFORMANCE").getContribution());
    }

    @Test
    void theFeedbackOfACompletedCorrectionIsPersisted() {
        processor.process(result(EngineFixtures.twoPassingCases(), 2));
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertFalse(stored.getFeedback().isBlank());
        assertNull(stored.getReason());
    }

    @Test
    void aSolutionThatDoesNotCompileKeepsTheCompilerOutputAsFeedbackAndItsReason() {
        processor.process(new SandboxResultAdapter().toResult(EXECUTION_ID,
                SandboxFixtures.finished(40, "Main.java:3: error")));
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        assertTrue(stored.getFeedback().contains("Main.java:3: error"));
        assertEquals(CorrectionReason.STUDENT_NO_COMPILE, stored.getReason());
    }

    @Test
    void theAsynchronousCompletionRetainsTheRawRunnerOutcomeAsTheOriginalFact() {
        processor.process(new SandboxResultAdapter().toResult(EXECUTION_ID,
                SandboxFixtures.finished(40, "Main.java:3: error")));
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        var retained = ar.edu.utn.frc.tup.p4.services.StoredRunnerResult
                .read(stored.getExecution().getRunnerResult()).orElseThrow();
        assertEquals("Main.java:3: error", retained.compilationError());
    }

    @Test
    void aRunThatCannotBeGradedGoesToTheTeacherAsErrorInsteadOfStayingPartial() {
        SandboxResult environmentFailure = new SandboxResultAdapter().toResult(EXECUTION_ID,
                SandboxFixtures.finished(0, ""));

        EngineResult result = processor.process(environmentFailure).orElseThrow();
        reload();

        assertEquals(EngineResultStatus.ERROR, result.getStatus());
        assertNull(result.getQuality());
        assertTrue(result.getFeedback().get(0).contains("Error del entorno"));
        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, stored.getReason());
        assertTrue(stored.getFeedback().contains("Error del entorno"));
        assertFalse(processor.hasPending(EXECUTION_ID));
        verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.ERROR, null, stored.getId());
    }

    @Test
    void aRunThatCannotBeGradedLeavesNothingWaiting() {
        double before = meterRegistry.counter("engine.correction.not_graded", "reason",
                "ENVIRONMENT_UNEXPECTED_EXIT").count();
        SandboxResult environmentFailure = new SandboxResultAdapter().toResult(EXECUTION_ID,
                SandboxFixtures.finished(0, ""));

        processor.process(environmentFailure).orElseThrow();
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
        assertEquals(ExecutionStatus.DONE, stored.getExecution().getStatus());
        assertNull(stored.getExecution().getRamUsage());
        assertNull(stored.getExecution().getExecutionTime());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(stored.getId());
        assertTrue(rows.stream().noneMatch(row -> "PENDING_SANDBOX".equals(row.getState())));
        assertEquals("NOT_GRADED", row(rows, "CORRECTNESS").getState());
        assertEquals("NOT_GRADED", row(rows, "PERFORMANCE").getState());
        assertNull(row(rows, "CORRECTNESS").getSubScore());
        assertEquals("COMPLETED", row(rows, "STYLE").getState());
        assertEquals(before + 1, meterRegistry.get("engine.correction.not_graded")
                .tag("reason", "ENVIRONMENT_UNEXPECTED_EXIT").counter().count());
    }

    @Test
    void aRunWhoseReportsHaveNoCasesGoesToTheTeacherAsAnEnvironmentProblem() {
        SandboxResult empty = new SandboxResultAdapter().toResult(EXECUTION_ID, SandboxFixtures.finished(0, "",
                List.of(SandboxFixtures.report("TEST-Main.xml", "<testsuite tests=\"0\"/>"))));

        processor.process(empty).orElseThrow();
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, stored.getReason());
        assertFalse(stored.getFeedback().contains("System.exit"));
    }

    @Test
    void aNonZeroExitCodeWithNoCasesGoesThroughTheNoCompilePathInsteadOfTheTeacher() {
        SandboxResult exited = new SandboxResultAdapter().toResult(EXECUTION_ID, SandboxFixtures.finished(46, ""));

        EngineResult result = processor.process(exited).orElseThrow();
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        assertEquals(CorrectionReason.STUDENT_NO_COMPILE, stored.getReason());
        verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.NO_COMPILE, result.getQuality(),
                stored.getId());
    }

    @Test
    void twoDeliveriesRacingForTheSameCorrectionCannotBothWin() {
        EngineCorrectionEntity loaded = correctionRepository
                .findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(attempt.getId(), EngineCorrectionStatus.PARTIAL)
                .orElseThrow();
        entityManager.createNativeQuery("update engine_corrections set version = version + 5").executeUpdate();

        loaded.applyOutcome(EngineCorrectionStatus.COMPLETED, BigDecimal.TEN, "PASSED", loaded.getExecution());

        assertThrows(OptimisticLockingFailureException.class, () -> correctionRepository.flush());
    }

    private int stalePartialCorrections() {
        return correctionRepository.findByStatusQueuedBefore(EngineCorrectionStatus.PARTIAL,
                java.time.Instant.parse("2099-01-01T00:00:00Z"), org.springframework.data.domain.PageRequest.of(0, 10))
                .size();
    }

    private java.util.UUID storeDuplicateOfTheRun() {
        java.util.Set<java.util.UUID> known = correctionRepository.findAll().stream()
                .map(EngineCorrectionEntity::getId).collect(java.util.stream.Collectors.toSet());
        writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();
        EngineCorrectionEntity stored = correctionRepository.findAll().stream()
                .filter(c -> !known.contains(c.getId())).findFirst().orElseThrow();
        recordRunId(stored, EXECUTION_ID);
        return stored.getId();
    }

    private void setCreated(java.util.UUID correctionId, java.time.Instant created) {
        entityManager.flush();
        entityManager.createNativeQuery("update engine_corrections set creation_datetime = :created "
                + "where engine_correction_id = :id")
                .setParameter("created", java.sql.Timestamp.from(created)).setParameter("id", correctionId)
                .executeUpdate();
        entityManager.createNativeQuery("update executions set creation_datetime = :created where execution_id = "
                + "(select execution_id from engine_corrections where engine_correction_id = :id)")
                .setParameter("created", java.sql.Timestamp.from(created)).setParameter("id", correctionId)
                .executeUpdate();
        entityManager.clear();
    }

    private long completedOfAttempt() {
        return correctionRepository.findAll().stream()
                .filter(c -> c.getAttempt().getId().equals(attempt.getId()))
                .filter(c -> c.getStatus() == EngineCorrectionStatus.COMPLETED).count();
    }

    private Optional<EngineCorrectionEntity> latest(EngineCorrectionStatus status) {
        return correctionRepository.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(attempt.getId(), status);
    }

    @Test
    void explicitCompilationFailureFinishesWithoutQualityOrPendingWork() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-not-compiled.json");
        body.setExecutionId(EXECUTION_ID);
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("FAILED"));
        body.setSuites(null);
        body.setTests(null);

        EngineResult result = processor.process(new SandboxResultAdapter().toResultGradingJob(EXECUTION_ID, body))
                .orElseThrow();
        reload();

        assertEquals(EngineResultStatus.NO_COMPILE, result.getStatus());
        assertNull(result.getQuality());
        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.NO_COMPILE).orElseThrow();
        assertNull(stored.getQuality());
        assertEquals(CorrectionReason.STUDENT_NO_COMPILE, stored.getReason());
        assertFalse(processor.hasPending(EXECUTION_ID));
        assertTrue(stored.getFeedback().contains("The solution did not compile."));
    }

    @Test
    void weightedCorrectnessIsPersistedAndMissingTestsCannotBypassTheCorrectnessCap() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.setExecutionId(EXECUTION_ID);
        body.setTests(List.of(body.getTests().get(0)));
        body.setSuites(List.of());
        body.setScore(new SandboxGradingJobPayload.ScorePayload(BigDecimal.TEN, new BigDecimal("100")));

        processor.process(new SandboxResultAdapter().toResultGradingJob(EXECUTION_ID, body)).orElseThrow();
        reload();

        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.COMPLETED).orElseThrow();
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(stored.getId());
        assertEquals(10.0, row(rows, "CORRECTNESS").getSubScore());
        assertEquals(0.0, row(rows, "STYLE").getContribution());
        assertEquals("NOT_PASSED", stored.getSuggestedVerdict());
    }

    @Test
    void successfulCompilationWithoutCasesFinishesAsEnvironmentErrorWithoutQuality() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-not-compiled.json");
        body.setExecutionId(EXECUTION_ID);
        body.setCompilation(new SandboxGradingJobPayload.CompilationPayload("OK"));

        EngineResult result = processor.process(new SandboxResultAdapter().toResultGradingJob(EXECUTION_ID, body))
                .orElseThrow();
        reload();

        assertEquals(EngineResultStatus.ERROR, result.getStatus());
        assertNull(result.getQuality());
        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
        assertNull(stored.getQuality());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, stored.getReason());
        assertFalse(processor.hasPending(EXECUTION_ID));
        verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.ERROR, null, stored.getId());
    }

    @Test
    void missingWeightedScoreFinishesAsEnvironmentErrorAndNotifiesMotor() {
        SandboxGradingJobPayload body = SandboxContractFixtures.gradingJob("get-execution-completed.json");
        body.setExecutionId(EXECUTION_ID);
        body.setScore(null);

        EngineResult result = processor.process(new SandboxResultAdapter().toResultGradingJob(EXECUTION_ID, body))
                .orElseThrow();
        reload();

        assertEquals(EngineResultStatus.ERROR, result.getStatus());
        EngineCorrectionEntity stored = latest(EngineCorrectionStatus.ERROR).orElseThrow();
        assertNull(stored.getQuality());
        assertEquals(CorrectionReason.ENVIRONMENT_UNEXPECTED_EXIT, stored.getReason());
        assertFalse(processor.hasPending(EXECUTION_ID));
        verify(motorPublisher).publish(attempt.getId(), EngineCorrectionStatus.ERROR, null, stored.getId());
    }

    private SandboxResult result(RunnerResult runnerResult, int total) {
        return result(EXECUTION_ID, runnerResult, total);
    }

    private SandboxResult result(String sandboxExecutionId, RunnerResult runnerResult, int total) {
        return SandboxResult.builder().sandboxExecutionId(sandboxExecutionId).runnerResult(runnerResult)
                .testsTotal(total).build();
    }

    /**
     * What the component that sends the code to the sandbox does: it writes
     * the id of the run, which the 202 answered, in the pending execution.
     */
    private void recordRunId(EngineCorrectionEntity correction, String sandboxExecutionId) {
        correction.getExecution().recordSandboxExecutionId(sandboxExecutionId);
        reload();
    }

    private CorrectionDimensionEntity row(List<CorrectionDimensionEntity> rows, String dimension) {
        return rows.stream().filter(row -> dimension.equals(row.getDimension())).findFirst().orElseThrow();
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
