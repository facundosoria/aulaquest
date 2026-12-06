package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLocalizer;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultProcessor;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Real persistence and existing asynchronous completion, with external boundaries mocked. */
@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false"})
@Import({EvaluationRubricService.class, EngineProfileSeeder.class, EvaluationProfileMapper.class,
        CriteriaRubricSupport.class, ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator.class,
        ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec.class,
        ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration.class,
        EngineCorrectionWriter.class, EngineCorrectionMapper.class, ExecutionMapper.class,
        SandboxResultProcessor.class, AttemptTemplateBindingService.class,
        AttemptFreezeService.class, EvaluationService.class, PartialCorrectionStore.class,
        AttemptReadAccessPolicy.class, ChallengeAccessPolicy.class, RequestTeachingMemberships.class,
        ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper.class,
        EvaluationRubricLifecycleTest.Configuration.class})
class EvaluationRubricLifecycleTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort memberships;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService bugFixBaselines;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading bugFixGrading;
    @TestConfiguration
    static class Configuration {
        @Bean
        StaticAnalyzerRegistry analyzers() {
            return new StaticAnalyzerRegistry();
        }

        @Bean
        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry toolchains() {
            return new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(
                    List.of(new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule()));
        }

        @Bean
        org.springframework.transaction.support.TransactionTemplate transactions(
                org.springframework.transaction.PlatformTransactionManager manager) {
            return new org.springframework.transaction.support.TransactionTemplate(manager);
        }

        @Bean
        EvaluationCompletionService completion() {
            return new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                    List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(),
                            new ComplexityEvaluator(), new StyleEvaluator()));
        }
    }

    @MockitoBean
    private WorkspaceService workspaceService;

    @MockitoBean
    private EngineService engine;
    @MockitoBean
    private MotorCorrectionPublisher publisher;
    @MockitoBean
    private ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher events;
    @MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy teaching;
    @MockitoBean
    private ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider instructorTests;
    @Autowired
    private EntityManager em;
    @Autowired
    private EvaluationRubricService rubrics;
    @Autowired
    private EngineProfileSeeder seeder;
    @Autowired
    private EvaluationProfileJpaRepository profiles;
    @Autowired
    private PracticalChallengeJpaRepository challenges;
    @Autowired
    private AttemptJpaRepository attempts;
    @Autowired
    private EngineCorrectionWriter writer;
    @Autowired
    private EngineCorrectionJpaRepository corrections;
    @Autowired
    private CorrectionDimensionJpaRepository dimensions;
    @Autowired
    private ProfileDimensionWeightJpaRepository weights;
    @Autowired
    private EvaluationCompletionService completion;
    @Autowired
    private SandboxResultProcessor processor;
    @Autowired
    private AttemptTemplateBindingService templateBindings;
    @Autowired
    private StaticAnalyzerRegistry analyzers;
    @Autowired
    private AttemptFreezeService freeze;
    @Autowired
    private EvaluationService evaluation;
    @Autowired
    private PartialCorrectionStore partialStore;
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void prepare() {
        seeder.seed();
        // The challenge belongs to its cohort: its teacher edits it as an active professor of that cohort.
        when(memberships.teachingMembershipOf("cohort", "teacher")).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership(
                        "cohort", "teacher",
                        ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(bugFixGrading.apply(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenReturn(List.of(new WorkspaceFile("Main.java", "public class Main { }")));
        LanguageEntity language = LanguageEntity.builder().id(id()).name("JAVA").build();
        em.persist(language);
        ProfileEntity technical = ProfileEntity.builder().id(id()).name("technical").language(language)
                .version(1).active(true).build();
        em.persist(technical);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(id()).profile(technical).version(1)
                .active(true).modificationDatetime(Instant.now()).build();
        em.persist(type);
        challenge = challenges.save(PracticalChallengeEntity.builder().id(id()).challengeType(type)
                .statement("Print the answer").repositoryUrl("local://template").versionCommitSha("template-sha")
                .sanitizedTemplateCommitSha("template-sha").userCreatorId("teacher").courseId("course")
                .courseCohortId("cohort").creationDatetime(Instant.now()).version(1).build());
    }

    @Test
    void insertionTransactionPinsRubricAndLaterEditsOnlyAffectNewAttempts() {
        EvaluationRubricResponse first = select(100, 0, 0, 0);
        AttemptEntity old = startThroughBinding();
        assertEquals(first.evaluationProfileId(), old.getEvaluationProfileId());
        select(70, 0, 20, 10);
        AttemptEntity next = startThroughBinding();
        em.flush();
        em.clear();
        assertEquals(first.evaluationProfileId(), attempts.findById(old.getId()).orElseThrow().getEvaluationProfileId());
        assertNotEquals(first.evaluationProfileId(), next.getEvaluationProfileId());
        EvaluationProfile frozen = rubrics.forEvaluation(old.getId(), ProgrammingLanguage.JAVA);
        assertEquals(1, frozen.getVersion());
        assertEquals(100, frozen.weightOf(DimensionType.CORRECTNESS).intValueExact());
        assertEquals(frozen, rubrics.forEvaluation(old.getId(), ProgrammingLanguage.JAVA));
        assertThrows(IllegalStateException.class, () -> old.pinEvaluationProfile(next.getEvaluationProfileId()));
    }

    @Test
    void pendingCorrectionKeepsExactRubricEvidenceAndLocalizedFeedbackAfterEditingAndRetry() {
        EvaluationRubricResponse first = select(100, 0, 0, 0);
        AttemptEntity attempt = startThroughBinding();
        EvaluationProfile pinned = rubrics.forEvaluation(attempt.getId(), ProgrammingLanguage.JAVA);
        StaticAnalysisReport report = report();
        assertFalse(report.getStyleIssues().isEmpty());
        EngineCorrectionEntity pending = writer.save(attempt, pinned, completion.pending(report, pinned, 2));
        writer.recordSandboxExecutionId(pending.getId(), "rubric-run");
        select(70, 0, 20, 10);
        em.flush();
        em.clear();
        assertEquals(pinned, partialStore.findProfile(pending.getId()).orElseThrow());
        EngineResult completed = processor.process(SandboxResult.builder().sandboxExecutionId("rubric-run")
                .runnerResult(remoteRun(80)).testsTotal(2).build()).orElseThrow();
        assertEquals(new BigDecimal("80.00"), completed.getQuality());
        assertTrue(completed.getDimensionResults().stream().anyMatch(d -> d.getDimensionType() == DimensionType.STYLE
                && d.getWeight().signum() == 0 && d.getSubScore() != null));
        assertTrue(completed.getFeedbackItems().stream().anyMatch(item -> item.dimension() == DimensionType.STYLE));
        var english = FeedbackLocalizer.localize(completed.getFeedbackItems(), "en");
        var spanish = FeedbackLocalizer.localize(completed.getFeedbackItems(), "es");
        assertNotEquals(english, spanish);
        assertTrue(processor.process(SandboxResult.builder().sandboxExecutionId("rubric-run")
                .runnerResult(remoteRun(80)).testsTotal(2).build()).isEmpty());
        em.flush();
        em.clear();
        EngineCorrectionEntity stored = corrections.findById(pending.getId()).orElseThrow();
        assertEquals(first.evaluationProfileId(), stored.getEvaluationProfile().getId());
        assertEquals(new BigDecimal("80.00"), stored.getQuality());
        var style = dimensions.findAllByEngineCorrectionId(stored.getId()).stream()
                .filter(row -> "STYLE".equals(row.getDimension())).findFirst().orElseThrow();
        assertNotNull(style.getEvidence());
        assertEquals(0.0, style.getContribution());
        assertEquals(pinned, rubrics.forEvaluation(attempt.getId(), ProgrammingLanguage.JAVA));
    }

    @Test
    void legacyCorrectionTakesPrecedenceOverLaterChallengeSelectionAndPinsOnce() {
        AttemptEntity legacy = attempts.save(attempt());
        EvaluationProfileEntity advanced = profiles.findByNameAndVersion("advanced", 1).orElseThrow();
        EvaluationProfile historic = new EvaluationProfileMapper().toProfile(advanced,
                weights.findAllByEvaluationProfileId(advanced.getId()));
        writer.save(legacy, historic, completion.complete(report(), historic, remoteRun(80), 2));
        select(100, 0, 0, 0);
        EvaluationProfile pinned = rubrics.forEvaluation(legacy.getId(), ProgrammingLanguage.JAVA);
        assertEquals("advanced", pinned.getId());
        select(70, 0, 20, 10);
        assertEquals(pinned, rubrics.forEvaluation(legacy.getId(), ProgrammingLanguage.JAVA));
    }

    @Test
    void legacyDefaultIsPinnedOnceAndNewerPresetDoesNotMoveIt() {
        AttemptEntity legacy = attempts.save(attempt());
        EvaluationProfile first = rubrics.forEvaluation(legacy.getId(), ProgrammingLanguage.JAVA);
        profiles.save(EvaluationProfileEntity.builder().name("introductory").version(2).language(ProgrammingLanguage.JAVA)
                .correctnessThreshold(99.0).active(true).build());
        assertEquals("introductory", first.getId());
        assertEquals(1, first.getVersion());
        assertEquals(first, rubrics.forEvaluation(legacy.getId(), ProgrammingLanguage.JAVA));
    }

    @Test
    void rejectsUnavailableWrongLanguageAndForeignScopeBeforePinning() {
        EvaluationProfileEntity inactive = profiles.save(EvaluationProfileEntity.builder().name("inactive").version(1)
                .language(ProgrammingLanguage.JAVA).active(false).build());
        assertThrows(InvalidEvaluationRubricException.class, () -> rubrics.select(challenge.getId(), "teacher",
                new EvaluationRubricRequest("preset", inactive.getName(), BigDecimal.ONE, null)));
        org.springframework.test.util.ReflectionTestUtils.setField(
                challenge.getChallengeType().getProfile().getLanguage(), "name", "UNSUPPORTED");
        assertThrows(InvalidEvaluationRubricException.class, () -> rubrics.select(challenge.getId(), "teacher",
                new EvaluationRubricRequest("preset", "introductory", BigDecimal.ONE, null)));
        org.springframework.test.util.ReflectionTestUtils.setField(
                challenge.getChallengeType().getProfile().getLanguage(), "name", "JAVA");
        EvaluationProfileEntity foreign = profiles.save(EvaluationProfileEntity.builder().name("private").version(1)
                .ownerChallengeId("other").language(ProgrammingLanguage.JAVA).active(true).build());
        challenge.selectEvaluationProfile(foreign);
        AttemptEntity next = attempt();
        assertThrows(InvalidEvaluationRubricException.class, () -> rubrics.pinNewAttempt(next, challenge));
        assertNull(next.getEvaluationProfileId());
    }

    @Test
    void rejectsExclusivelyRemotePerformanceWithoutEnablingItForAdvanced() {
        when(engine.isAsynchronous()).thenReturn(true);
        assertThrows(InvalidEvaluationRubricException.class, () -> select(0, 100, 0, 0));
        var advanced = rubrics.select(challenge.getId(), "teacher",
                new EvaluationRubricRequest("preset", "advanced", BigDecimal.ONE, null));
        AttemptEntity attempt = startThroughBinding();
        EvaluationProfile profile = rubrics.forEvaluation(attempt.getId(), ProgrammingLanguage.JAVA);
        EngineResult result = completion.complete(report(), profile, remoteRun(80), 2);
        assertEquals(25, advanced.weights().performance());
        assertTrue(result.getDimensionResults().stream().anyMatch(d -> d.getDimensionType() == DimensionType.PERFORMANCE
                && d.getState() == DimensionState.NOT_APPLICABLE && d.getWeight().signum() == 0));
    }

    @Test
    void sameEvidenceUsesSelectedWeightsAndPreservesCapAndNaReweighting() {
        select(70, 0, 20, 10);
        AttemptEntity attempt = startThroughBinding();
        EvaluationProfile profile = rubrics.forEvaluation(attempt.getId(), ProgrammingLanguage.JAVA);
        StaticAnalysisReport known = StaticAnalysisReport.builder().complexityScore(BigDecimal.valueOf(60))
                .styleScore(BigDecimal.valueOf(40)).complexityFindings(List.of()).styleFindings(List.of()).build();
        assertEquals(new BigDecimal("72.00"), completion.complete(known, profile, remoteRun(80), 2).getQuality());
        assertEquals(new BigDecimal("28.00"), completion.complete(known, profile, remoteRun(40), 2).getQuality());
        assertEquals(new BigDecimal("80.00"), completion.complete(null, profile, remoteRun(80), 2).getQuality());
    }

    @Test
    void freezeAndDirectEvaluationIgnoreStudentProfileOverrideAndPersistThePinnedCorrection() {
        EvaluationRubricResponse selected = select(100, 0, 0, 0);
        AttemptEntity attempt = startThroughBinding();
        select(70, 0, 20, 10);
        freeze.freeze(attempt.getId(), "submitted-sha");
        assertEquals(selected.evaluationProfileId(), attempt.getEvaluationProfileId());
        when(instructorTests.fetchTestFiles(challenge.getId())).thenReturn(List.of(
                ar.edu.utn.frc.tup.p4.sandbox.FileContent.builder().path("MainTest.java").content("class MainTest {}")
                    .build()));
        when(engine.evaluate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenAnswer(invocation ->
                    completion.complete(report(), invocation.getArgument(3), remoteRun(80), 2));
        var request = ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest.builder().submissionId(attempt.getId())
                .challengeId(challenge.getId()).language(ProgrammingLanguage.JAVA).code("class Main {}")
                .profileId("advanced").build();
        assertEquals(new BigDecimal("80.00"), evaluation.evaluate(request, "student", true).getQuality());
        em.flush();
        em.clear();
        var stored = corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(attempt.getId()).orElseThrow();
        assertEquals(selected.evaluationProfileId(), stored.getEvaluationProfile().getId());
        assertEquals(1, stored.getProfileVersion());
    }

    @Test
    void anAttemptPinnedToARetiredLibraryProfileStillResolvesAndNewSelectionsAreRejected() {
        EvaluationRubricResponse saved = rubrics.createLibraryProfile("teacher",
                new ar.edu.utn.frc.tup.p4.dtos.EvaluationProfileLibraryRequest("Reusable", "introductory",
                        BigDecimal.ONE, Map.of("correctness", BigDecimal.valueOf(70), "performance", BigDecimal.ZERO,
                                "complexity", BigDecimal.valueOf(20), "style", BigDecimal.valueOf(10)), null));
        EvaluationRubricRequest request = new EvaluationRubricRequest("library", null, null, null, null,
                saved.evaluationProfileId());
        rubrics.select(challenge.getId(), "teacher", request);
        AttemptEntity pinned = startThroughBinding();
        assertEquals(saved.evaluationProfileId(), pinned.getEvaluationProfileId());
        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.EvaluationProfileInUseException.class,
                () -> rubrics.deleteLibraryProfile("teacher", saved.evaluationProfileId()));
        rubrics.select(challenge.getId(), "teacher",
                new EvaluationRubricRequest("preset", "introductory", BigDecimal.ONE, null));

        rubrics.deleteLibraryProfile("teacher", saved.evaluationProfileId());
        em.flush();
        em.clear();

        assertFalse(profiles.findById(saved.evaluationProfileId()).orElseThrow().isActive());
        assertEquals(0, rubrics.libraryOf("teacher").size());
        EvaluationProfile frozen = rubrics.forEvaluation(pinned.getId(), ProgrammingLanguage.JAVA);
        assertEquals(70, frozen.weightOf(DimensionType.CORRECTNESS).intValueExact());
        assertThrows(InvalidEvaluationRubricException.class, () -> rubrics.select(challenge.getId(), "teacher", request));
    }

    private AttemptEntity startThroughBinding() {
        ResolvedBaseTemplate template = new ResolvedBaseTemplate("local://template", "template-sha");
        PreparedTemplateBinding prepared = templateBindings.prepare(challenge, template);
        return templateBindings.persist(attempt(), prepared,
                new VerifiedTemplateSnapshot("template-sha", "workspace-sha", "tree-sha"));
    }

    private AttemptEntity attempt() {
        return AttemptEntity.builder().id(id()).practicalChallenge(challenge).repositoryUrl("local://attempt")
                .studentId("student").courseCohortId("cohort").creationDatetime(Instant.now()).build();
    }

    private EvaluationRubricResponse select(int correctness, int performance, int complexity, int style) {
        return rubrics.select(challenge.getId(), "teacher", new EvaluationRubricRequest("custom", "introductory",
                BigDecimal.ONE, Map.of("correctness", BigDecimal.valueOf(correctness),
                    "performance", BigDecimal.valueOf(performance), "complexity", BigDecimal.valueOf(complexity),
                    "style", BigDecimal.valueOf(style))));
    }

    private StaticAnalysisReport report() {
        return analyzers.find(ProgrammingLanguage.JAVA).orElseThrow().analyze(List.of(
                ar.edu.utn.frc.tup.p4.engine.SourceFile.builder().path("Main.java")
                    .content("class Main { int Bad_name(int x) { return x; } }").build()));
    }

    private RunnerResult remoteRun(int score) {
        return RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("a").passed(true).build(),
                CaseResult.builder().caseId("b").passed(false).build()), BigDecimal.valueOf(score));
    }

    private String id() {
        return UUID.randomUUID().toString();
    }
}
