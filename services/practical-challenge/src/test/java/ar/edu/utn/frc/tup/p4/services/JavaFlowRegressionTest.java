package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineConfiguration;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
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
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * The Java flow, pinned to the values it had before languages could be added.
 * It runs the registry through the production wiring with the properties of a
 * deployment that never heard of them, and takes one correction from the engine
 * to {@code CorrectionResponse}: if a value here moves, a Java challenge would
 * have changed.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({EngineCorrectionWriter.class, EngineCorrectionMapper.class, ExecutionMapper.class,
        EvaluationProfileMapper.class, EngineProfileSeeder.class, DatabaseEvaluationProfileProvider.class,
        JavaFlowRegressionTest.CompletionConfiguration.class})
class JavaFlowRegressionTest {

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

    private ToolchainRegistry production;

    @BeforeEach
    void wiresTheEngineLikeProductionAndCreatesTheAttempt() {
        EngineConfiguration configuration = new EngineConfiguration();
        production = configuration.toolchainRegistry(List.of(configuration.javaToolchainModule(),
                configuration.javascriptToolchainModule(), configuration.typescriptToolchainModule()),
                ToolchainProperties.from(new MockEnvironment()));
        seeder.seed();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT);
    }

    @Test
    void aDeploymentWithoutPropertiesServesJavaAloneWithTheValuesItAlwaysHad() {
        assertThat(production.enabledLanguages()).containsExactly(ProgrammingLanguage.JAVA);
        ToolchainDescriptor java = production.find(ProgrammingLanguage.JAVA).orElseThrow().descriptor();
        assertThat(java.sandboxProfileId()).isEqualTo("java21-junit");
        assertThat(java.sandboxImageId()).isEqualTo("java-21-sandbox");
        assertThat(java.defaultSolutionFile()).isEqualTo("Main.java");
        assertThat(java.extensions()).containsExactly("java");
        assertThat(production.layoutOf(ProgrammingLanguage.JAVA)).isSameAs(JavaProjectLayout.INSTANCE);
    }

    @Test
    void aSolutionSentAsOneStringStillTakesMainJava() {
        SandboxRequestMapper mapper = new SandboxRequestMapper(production);
        EvaluationRequest request = new EvaluationRequest();
        request.setLanguage(ProgrammingLanguage.JAVA);
        request.setCode("class Main {}");

        List<SourceFile> files = mapper.toSourceFiles(request);

        assertThat(files).extracting(SourceFile::getPath).containsExactly("Main.java");
    }

    @Test
    void theJavaPresetsKeepTheirWeightsThresholdAndTheThreeOriginalCriteria() {
        EvaluationProfile advanced = profileProvider.findProfile("advanced").orElseThrow();

        assertThat(advanced.getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(advanced.getCorrectnessThreshold()).isEqualByComparingTo("60");
        for (DimensionType dimension : new DimensionType[] {DimensionType.CORRECTNESS, DimensionType.PERFORMANCE,
                DimensionType.COMPLEXITY, DimensionType.STYLE}) {
            assertThat(advanced.weightOf(dimension)).isEqualByComparingTo("25");
        }
        assertThat(advanced.hasCriteria()).isFalse();
        assertThat(advanced.getStyleChecks()).hasSize(3);
    }

    @Test
    void aJavaCorrectionReachesTheResponseWithTheWeightsItAlwaysHad() {
        EvaluationProfile advanced = profileProvider.findProfile("advanced").orElseThrow();
        StaticAnalysisReport report = StaticAnalysisReport.builder().complexityScore(BigDecimal.valueOf(60))
                .styleScore(BigDecimal.valueOf(30)).complexityFindings(List.of()).styleFindings(List.of()).build();
        EngineResult result = completion.complete(report, advanced, remoteRun(90), 2);
        writer.save(attempt, advanced, result);
        entityManager.flush();
        entityManager.clear();
        CorrectionResponse response = new CorrectionQueryService(attemptRepository, correctionRepository,
                dimensionRepository, new EngineCorrectionMapper(),
                new CorrectionRubricMapper(evaluationProfiles, weightRepository),
                new AttemptReadAccessPolicy(mock(TeachingCourseAccessPolicy.class)),
                mock(SubmissionReadPolicy.class), mock(LlmGradingFeedbackService.class),
                mock(AttemptGradeAdjustmentService.class), new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))),
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry()).findLatest(attempt.getId(), STUDENT, true, false);

        Map<DimensionType, EvaluationResponse.DimensionResponse> byDimension = response.getDimensions().stream()
                .collect(Collectors.toMap(EvaluationResponse.DimensionResponse::getDimension, d -> d));
        assertThat(byDimension.get(DimensionType.CORRECTNESS).getState()).isEqualTo(DimensionState.COMPLETED);
        assertThat(byDimension.get(DimensionType.COMPLEXITY).getState()).isEqualTo(DimensionState.COMPLETED);
        assertThat(byDimension.get(DimensionType.STYLE).getState()).isEqualTo(DimensionState.COMPLETED);
        assertThat(byDimension.get(DimensionType.PERFORMANCE).getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(byDimension.get(DimensionType.CORRECTNESS).getWeight()).isEqualByComparingTo("33.33");
        assertThat(byDimension.get(DimensionType.COMPLEXITY).getWeight()).isEqualByComparingTo("33.33");
        assertThat(byDimension.get(DimensionType.STYLE).getWeight()).isEqualByComparingTo("33.33");
        assertThat(byDimension.get(DimensionType.PERFORMANCE).getWeight()).isEqualByComparingTo("0.00");
        assertThat(response.getQuality()).isEqualByComparingTo("60.00");
        assertThat(response.getRubric().mode()).isEqualTo("preset");
        assertThat(response.getRubric().presetName()).isEqualTo("advanced");
        assertThat(response.getRubric().correctnessThreshold()).isEqualTo(60.0);
        assertThat(response.getRubric().styleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
        assertThat(response.getRubric().weights()).hasToString(
                "Weights[correctness=25, performance=25, complexity=25, style=25]");
    }

    private static RunnerResult remoteRun(int score) {
        return RunnerResult.fromSandbox(null, List.of(CaseResult.builder().caseId("a").passed(true).build(),
                CaseResult.builder().caseId("b").passed(false).build()), BigDecimal.valueOf(score));
    }
}
