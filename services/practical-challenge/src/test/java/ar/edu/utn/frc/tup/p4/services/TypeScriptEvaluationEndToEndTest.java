package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.workspace.application.SubmissionReadPolicy;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * A language with no static analyzer, end to end: the engine leaves the static
 * and performance dimensions {@code NOT_APPLICABLE}, the persisted correction
 * keeps the renormalized weights, and {@code CorrectionResponse} reads the same
 * dimensions while its {@code rubric} block keeps the raw percentages of the
 * rubric the correction was scored with.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({EngineCorrectionWriter.class, EngineCorrectionMapper.class, ExecutionMapper.class,
        EvaluationProfileMapper.class, EngineProfileSeeder.class, DatabaseEvaluationProfileProvider.class,
        TypeScriptEvaluationEndToEndTest.CompletionConfiguration.class})
class TypeScriptEvaluationEndToEndTest {

    private static final String STUDENT = "student-1";

    @TestConfiguration
    static class CompletionConfiguration {

        @Bean
        EvaluationCompletionService completion() {
            return new EvaluationCompletionService(new QualityAggregator(), new FeedbackGenerator(),
                    List.of(new CorrectnessEvaluator(), new PerformanceEvaluator(), new ComplexityEvaluator(),
                            new StyleEvaluator()));
        }
    }

    @Autowired
    private EngineCorrectionWriter writer;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider profileProvider;

    @Autowired
    private EvaluationCompletionService completion;

    @Autowired
    private EvaluationProfileMapper profileMapper;

    @Autowired
    private EvaluationProfileJpaRepository evaluationProfiles;

    @Autowired
    private ProfileDimensionWeightJpaRepository weightRepository;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private EntityManager entityManager;

    private AttemptEntity attempt;

    private CorrectionQueryService queries;

    @BeforeEach
    void seedsThePresetsAndCreatesTheAttempt() {
        seeder.seed();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT);
        queries = new CorrectionQueryService(attemptRepository, correctionRepository, dimensionRepository,
                new EngineCorrectionMapper(), new CorrectionRubricMapper(evaluationProfiles, weightRepository),
                new AttemptReadAccessPolicy(mock(TeachingCourseAccessPolicy.class)),
                mock(SubmissionReadPolicy.class), mock(LlmGradingFeedbackService.class),
                mock(AttemptGradeAdjustmentService.class), new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))),
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry());
    }

    @Test
    void thePresetIsSeededForTypeScriptWithOnlyCorrectnessWeighted() {
        EvaluationProfile typescript = profileProvider.findProfile("typescript-correctness").orElseThrow();

        assertThat(typescript.getLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(typescript.getStyleChecks()).isEmpty();
        assertThat(typescript.weightOf(DimensionType.CORRECTNESS)).isEqualByComparingTo("100");
        assertThat(typescript.weightOf(DimensionType.PERFORMANCE)).isEqualByComparingTo("0");
        assertThat(typescript.weightOf(DimensionType.COMPLEXITY)).isEqualByComparingTo("0");
        assertThat(typescript.weightOf(DimensionType.STYLE)).isEqualByComparingTo("0");
    }

    @Test
    void theJavaPresetsAreSeededAsBeforeNextToIt() {
        EvaluationProfile introductory = profileProvider.findProfile("introductory").orElseThrow();

        assertThat(introductory.getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(introductory.getStyleChecks()).hasSize(3);
        assertThat(introductory.weightOf(DimensionType.CORRECTNESS)).isEqualByComparingTo("80");
        assertThat(introductory.weightOf(DimensionType.STYLE)).isEqualByComparingTo("20");
    }

    @Test
    void anEvaluationWithoutAnalyzerLeavesTheStaticAndPerformanceDimensionsNotApplicable() {
        EvaluationProfile typescript = profileProvider.findProfile("typescript-correctness").orElseThrow();

        EngineResult result = completion.complete(null, typescript, remoteRun(80), 2);

        assertThat(statesOf(result.getDimensionResults())).containsEntry(DimensionType.CORRECTNESS,
                DimensionState.COMPLETED).containsEntry(DimensionType.PERFORMANCE, DimensionState.NOT_APPLICABLE)
                .containsEntry(DimensionType.COMPLEXITY, DimensionState.NOT_APPLICABLE)
                .containsEntry(DimensionType.STYLE, DimensionState.NOT_APPLICABLE);
        assertThat(result.getQuality()).isEqualByComparingTo("80.00");
    }

    @Test
    void theCorrectionKeepsTheRenormalizedWeightsAndTheResponseReadsThemWithTheRubricBlock() {
        EvaluationProfile typescript = profileProvider.findProfile("typescript-correctness").orElseThrow();
        writer.save(attempt, typescript, completion.complete(null, typescript, remoteRun(80), 2));
        entityManager.flush();
        entityManager.clear();

        CorrectionResponse response = queries.findLatest(attempt.getId(), STUDENT, true, false);

        Map<DimensionType, EvaluationResponse.DimensionResponse> byDimension = response.getDimensions().stream()
                .collect(Collectors.toMap(EvaluationResponse.DimensionResponse::getDimension, d -> d));
        assertThat(byDimension).hasSize(4);
        assertThat(byDimension.get(DimensionType.CORRECTNESS).getState()).isEqualTo(DimensionState.COMPLETED);
        assertThat(byDimension.get(DimensionType.CORRECTNESS).getWeight()).isEqualByComparingTo("100.00");
        assertThat(byDimension.get(DimensionType.CORRECTNESS).getContribution()).isEqualByComparingTo("80.00");
        for (DimensionType notApplicable : List.of(DimensionType.PERFORMANCE, DimensionType.COMPLEXITY,
                DimensionType.STYLE)) {
            assertThat(byDimension.get(notApplicable).getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
            assertThat(byDimension.get(notApplicable).getWeight()).isEqualByComparingTo("0.00");
            assertThat(byDimension.get(notApplicable).getSubScore()).isNull();
            assertThat(byDimension.get(notApplicable).getContribution()).isNull();
        }
        assertThat(response.getQuality()).isEqualByComparingTo("80.00");
        assertThat(response.getRubric().mode()).isEqualTo("preset");
        assertThat(response.getRubric().presetName()).isEqualTo("typescript-correctness");
        assertThat(response.getRubric().profileName()).isEqualTo("typescript-correctness");
        assertThat(response.getRubric().correctnessThreshold()).isEqualTo(50.0);
        assertThat(response.getRubric().styleChecks()).isEmpty();
        assertThat(response.getRubric().weights()).hasToString(
                "Weights[correctness=100, performance=0, complexity=0, style=0]");
    }

    @Test
    void aCustomRubricKeepsItsRawPercentagesWhileTheDimensionsAreRenormalized() {
        EvaluationProfileEntity base = evaluationProfiles
                .findByNameAndVersionAndOwnerChallengeIdIsNull("typescript-correctness", 1).orElseThrow();
        EvaluationProfileEntity custom = evaluationProfiles.save(EvaluationProfileEntity.builder()
                .name("challenge-" + attempt.getPracticalChallenge().getId()).version(1)
                .ownerChallengeId(attempt.getPracticalChallenge().getId()).baseProfileId(base.getId())
                .correctnessThreshold(base.getCorrectnessThreshold()).language(ProgrammingLanguage.TYPESCRIPT)
                .sandboxImageId(base.getSandboxImageId()).styleChecks("").active(true).build());
        Map<DimensionType, Integer> raw = Map.of(DimensionType.CORRECTNESS, 70, DimensionType.PERFORMANCE, 30,
                DimensionType.COMPLEXITY, 0, DimensionType.STYLE, 0);
        raw.forEach((dimension, weight) -> weightRepository.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(custom).dimension(dimension.name()).weight(weight).build()));
        EvaluationProfile profile = profileMapper.toProfile(custom,
                weightRepository.findAllByEvaluationProfileId(custom.getId()));

        writer.save(attempt, profile, completion.complete(null, profile, remoteRun(60), 2));
        entityManager.flush();
        entityManager.clear();
        CorrectionResponse response = queries.findLatest(attempt.getId(), STUDENT, true, false);

        EvaluationResponse.DimensionResponse correctness = response.getDimensions().stream()
                .filter(d -> d.getDimension() == DimensionType.CORRECTNESS).findFirst().orElseThrow();
        EvaluationResponse.DimensionResponse performance = response.getDimensions().stream()
                .filter(d -> d.getDimension() == DimensionType.PERFORMANCE).findFirst().orElseThrow();
        assertThat(performance.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(performance.getWeight()).isEqualByComparingTo("0.00");
        assertThat(correctness.getWeight()).isEqualByComparingTo("100.00");
        assertThat(response.getRubric().mode()).isEqualTo("custom");
        assertThat(response.getRubric().presetName()).isEqualTo("typescript-correctness");
        assertThat(response.getRubric().weights()).hasToString(
                "Weights[correctness=70, performance=30, complexity=0, style=0]");
    }

    private static Map<DimensionType, DimensionState> statesOf(
            List<ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult> results) {
        return results.stream().collect(Collectors.toMap(
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult::getDimensionType,
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult::getState));
    }

    private static RunnerResult remoteRun(int score) {
        return RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("a").passed(true).build(),
                CaseResult.builder().caseId("b").passed(false).build()), BigDecimal.valueOf(score));
    }

}
