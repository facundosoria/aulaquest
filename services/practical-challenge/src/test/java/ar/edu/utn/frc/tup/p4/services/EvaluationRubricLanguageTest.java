package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.NotApplicableRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringRubricChangedEvent;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import org.springframework.context.ApplicationEventPublisher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Rubrics resolved per language: the dimensions and style criteria that apply,
 * what is rejected for a language with no static analyzer, and what the
 * catalog lists while a language is switched off. Java keeps its answers.
 */
class EvaluationRubricLanguageTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String CREATOR_ID = "professor-1";

    private EvaluationProfileJpaRepository profiles;
    private ProfileDimensionWeightJpaRepository weights;
    private PracticalChallengeJpaRepository challenges;
    private EvaluationProfileMapper mapper;
    private EngineService engine;
    private EvaluationProfileEntity javaPreset;
    private EvaluationProfileEntity typescriptPreset;

    @BeforeEach
    void setUp() {
        profiles = mock(EvaluationProfileJpaRepository.class);
        weights = mock(ProfileDimensionWeightJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        mapper = mock(EvaluationProfileMapper.class);
        engine = mock(EngineService.class);
        when(engine.isAsynchronous()).thenReturn(false);
        javaPreset = preset("introductory", ProgrammingLanguage.JAVA, "NAMING,LONG_METHOD,DUPLICATE_LITERAL");
        typescriptPreset = preset("typescript-correctness", ProgrammingLanguage.TYPESCRIPT, "");
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("introductory", 1))
                .thenReturn(Optional.of(javaPreset));
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("typescript-correctness", 1))
                .thenReturn(Optional.of(typescriptPreset));
        when(profiles.findById(javaPreset.getId())).thenReturn(Optional.of(javaPreset));
        when(profiles.findById(typescriptPreset.getId())).thenReturn(Optional.of(typescriptPreset));
        when(profiles.save(any())).thenAnswer(call -> call.getArgument(0));
        when(mapper.toProfile(any(), any())).thenAnswer(call -> engineProfile(call.getArgument(0)));
    }

    private static ar.edu.utn.frc.tup.p4.services.CriteriaRubricSupport support(ToolchainRegistry registry) {
        return ar.edu.utn.frc.tup.p4.support.CriteriaSupportFixture.support(new StaticAnalyzerRegistry(), registry);
    }

    private ToolchainRegistry registry(boolean typescriptOn) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.toolchain.typescript.enabled", String.valueOf(typescriptOn));
        return new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule(),
                new TypeScriptToolchainModule()), ToolchainProperties.from(environment));
    }

    private EvaluationRubricService service(boolean typescriptOn) {
        return new EvaluationRubricService(profiles, weights, challenges, mock(AttemptJpaRepository.class),
                mock(EngineCorrectionJpaRepository.class), mapper, new StaticAnalyzerRegistry(), engine,
                registry(typescriptOn), support(registry(typescriptOn)), policy());
    }

    private static ChallengeAccessPolicy policy() {
        return new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class)));
    }

    private void givenTheJavaScriptPreset() {
        EvaluationProfileEntity javascript = preset("javascript-correctness", ProgrammingLanguage.JAVASCRIPT, "");
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("javascript-correctness", 1))
                .thenReturn(Optional.of(javascript));
        when(profiles.findById(javascript.getId())).thenReturn(Optional.of(javascript));
    }

    private EvaluationRubricService javascriptService() {
        ToolchainRegistry javascriptOn = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()),
                ToolchainProperties.from(new MockEnvironment().withProperty("app.toolchain.javascript.enabled", "true")));
        return new EvaluationRubricService(profiles, weights, challenges, mock(AttemptJpaRepository.class),
                mock(EngineCorrectionJpaRepository.class), mapper, new StaticAnalyzerRegistry(), engine, javascriptOn,
                support(javascriptOn), policy());
    }

    private EvaluationRubricService javascriptRefactoringService() {
        EvaluationRubricService service = javascriptService();
        service.setRefactoringStaticAnalysis(
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis(
                        List.of(new ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer())));
        return service;
    }

    @Test
    void aJavaScriptRefactoringRubricAcceptsTheStaticWeights() {
        givenTheJavaScriptPreset();
        own(refactoringChallengeOf("JAVASCRIPT"));

        EvaluationRubricResponse response = javascriptRefactoringService().select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "javascript-correctness", BigDecimal.ONE,
                        weights(40, 0, 40, 20)));

        assertThat(response.applicableDimensions()).containsExactly("correctness", "complexity", "style");
        assertThat(response.availableStyleChecks()).contains("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void aJavaScriptRefactoringRubricAcceptsTheOfferedStyleChecks() {
        givenTheJavaScriptPreset();
        own(refactoringChallengeOf("JAVASCRIPT"));

        javascriptRefactoringService().select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "javascript-correctness", BigDecimal.ONE,
                        weights(40, 0, 40, 20), List.of("UNUSED_CODE", "LARGE_CLASS")));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getStyleChecks()).isEqualTo("UNUSED_CODE,LARGE_CLASS");
    }

    @Test
    void aJavaScriptRefactoringRubricWithoutStyleChecksStoresTheRefactoringDefaults() {
        givenTheJavaScriptPreset();
        own(refactoringChallengeOf("JAVASCRIPT"));

        javascriptRefactoringService().select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "javascript-correctness", BigDecimal.ONE,
                        weights(40, 0, 40, 20)));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getStyleChecks()).isEqualTo("NAMING,LONG_METHOD,DUPLICATE_LITERAL");
    }

    @Test
    void refactoringRejectsAPositivePerformanceWeight() {
        givenTheJavaScriptPreset();
        own(refactoringChallengeOf("JAVASCRIPT"));

        assertThatThrownBy(() -> javascriptRefactoringService().select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "javascript-correctness", BigDecimal.ONE,
                        weights(40, 20, 20, 20))))
                .isInstanceOf(NotApplicableRubricException.class)
                .hasMessageContaining("performance");
    }

    @Test
    void aRefactoringRubricChangeRequestsABaselineRevalidation() {
        givenTheJavaScriptPreset();
        own(refactoringChallengeOf("JAVASCRIPT"));
        EvaluationRubricService service = javascriptRefactoringService();
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        service.setEvents(events);

        service.select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom",
                "javascript-correctness", BigDecimal.ONE, weights(40, 0, 40, 20)));

        verify(events).publishEvent(any(RefactoringRubricChangedEvent.class));
    }

    @Test
    void aJavaScriptAlgorithmsRubricRejectsTheStaticWeights() {
        givenTheJavaScriptPreset();
        own(challengeOf("JAVASCRIPT"));

        assertThatThrownBy(() -> javascriptService().select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "javascript-correctness", BigDecimal.ONE,
                        weights(40, 0, 40, 20))))
                .isInstanceOf(NotApplicableRubricException.class);
    }

    @Test
    void theCatalogListsOnlyThePresetsOfEnabledLanguages() {
        when(profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc())
                .thenReturn(List.of(javaPreset, typescriptPreset));

        assertThat(service(false).catalog()).extracting(EvaluationRubricResponse::language)
                .containsExactly(ProgrammingLanguage.JAVA);
        assertThat(service(true).catalog()).extracting(EvaluationRubricResponse::language)
                .containsExactlyInAnyOrder(ProgrammingLanguage.JAVA, ProgrammingLanguage.TYPESCRIPT);
    }

    @Test
    void aJavaPresetOffersAllFourDimensionsAndTheSevenStyleCriteria() {
        when(profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc())
                .thenReturn(List.of(javaPreset));

        EvaluationRubricResponse java = service(false).catalog().get(0);

        assertThat(java.applicableDimensions()).containsExactly("correctness", "performance", "complexity", "style");
        assertThat(java.availableStyleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL",
                "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
        assertThat(java.styleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void aTypeScriptPresetOffersNoStaticDimensionAndNoStyleCriterion() {
        when(profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc())
                .thenReturn(List.of(typescriptPreset));

        EvaluationRubricResponse typescript = service(true).catalog().get(0);

        assertThat(typescript.applicableDimensions()).containsExactly("correctness");
        assertThat(typescript.availableStyleChecks()).isEmpty();
        assertThat(typescript.styleChecks()).isEmpty();
        assertThat(typescript.weights().complexity()).isZero();
        assertThat(typescript.weights().style()).isZero();
    }

    @Test
    void aTypeScriptChallengeSelectsItsPreset() {
        own(challengeOf("TYPESCRIPT"));

        EvaluationRubricResponse selected = service(true).select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "typescript-correctness", BigDecimal.ONE, null));

        assertThat(selected.language()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(selected.mode()).isEqualTo("preset");
    }

    @Test
    void aCustomTypeScriptRubricWithCorrectnessAloneIsAccepted() {
        own(challengeOf("TYPESCRIPT"));

        service(true).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom",
                "typescript-correctness", BigDecimal.ONE, weights(100, 0, 0, 0), List.of()));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getLanguage()).isEqualTo(ProgrammingLanguage.TYPESCRIPT);
        assertThat(saved.getValue().getStyleChecks()).isEmpty();
    }

    @Test
    void aCustomTypeScriptRubricWithoutStyleChecksGetsNoDefaultCriteria() {
        own(challengeOf("TYPESCRIPT"));

        service(true).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom",
                "typescript-correctness", BigDecimal.ONE, weights(100, 0, 0, 0)));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getStyleChecks()).isEmpty();
    }

    @Test
    void weightOnAStaticDimensionIsRejectedForTypeScriptWithItsOwnCode() {
        own(challengeOf("TYPESCRIPT"));
        EvaluationRubricService service = service(true);

        for (Map<String, BigDecimal> rejected : List.of(weights(80, 0, 0, 20), weights(80, 0, 20, 0),
                weights(80, 20, 0, 0), weights(50, 0, 25, 25))) {
            assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom",
                    "typescript-correctness", BigDecimal.ONE, rejected)))
                    .isInstanceOf(NotApplicableRubricException.class)
                    .hasMessageContaining("TYPESCRIPT");
        }
    }

    @Test
    void styleCriteriaAreRejectedForTypeScript() {
        own(challengeOf("TYPESCRIPT"));

        assertThatThrownBy(() -> service(true).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom",
                "typescript-correctness", BigDecimal.ONE, weights(100, 0, 0, 0), List.of("NAMING"))))
                .isInstanceOf(NotApplicableRubricException.class)
                .hasMessageContaining("no static analyzer");
    }

    @Test
    void theRejectionCarriesTheNotApplicableCodeAndPlainInvalidKeepsItsOwn() {
        assertThat(new NotApplicableRubricException("x").code())
                .isEqualTo(PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_NOT_APPLICABLE);
        assertThat(new InvalidEvaluationRubricException("x").code())
                .isEqualTo(PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_INVALID);
        assertThat(new NotApplicableRubricException("x")).isInstanceOf(InvalidEvaluationRubricException.class);
    }

    @Test
    void aJavaCustomRubricKeepsAcceptingEveryOneOfTheSevenCriteria() {
        own(challengeOf("JAVA"));

        service(false).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom", "introductory",
                BigDecimal.ONE, weights(40, 20, 20, 20), List.of("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL",
                        "UNUSED_CODE", "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS")));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getStyleChecks()).isEqualTo(
                "NAMING,LONG_METHOD,DUPLICATE_LITERAL,UNUSED_CODE,EMPTY_OR_BROAD_CATCH,SYSTEM_OUT_OUTSIDE_MAIN,LARGE_CLASS");
    }

    @Test
    void aJavaCustomRubricWithoutStyleChecksKeepsTheThreeOriginalOnes() {
        own(challengeOf("JAVA"));

        service(false).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest("custom", "introductory",
                BigDecimal.ONE, weights(40, 20, 20, 20)));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        assertThat(saved.getValue().getStyleChecks()).isEqualTo("NAMING,LONG_METHOD,DUPLICATE_LITERAL");
    }

    @Test
    void anUnknownStyleCriterionKeepsTheJavaMessage() {
        own(challengeOf("JAVA"));

        assertThatThrownBy(() -> service(false).select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest(
                "custom", "introductory", BigDecimal.ONE, weights(40, 20, 20, 20), List.of("NOPE"))))
                .isInstanceOf(InvalidEvaluationRubricException.class)
                .isNotInstanceOf(NotApplicableRubricException.class)
                .hasMessage("Unknown style check 'NOPE'; allowed: NAMING, LONG_METHOD, DUPLICATE_LITERAL, "
                        + "UNUSED_CODE, EMPTY_OR_BROAD_CATCH, SYSTEM_OUT_OUTSIDE_MAIN, LARGE_CLASS");
    }

    @Test
    void selectingARubricOnAChallengeWhoseLanguageIsOffIsRefusedWithTheStableLanguageError() {
        own(challengeOf("TYPESCRIPT"));

        assertThatThrownBy(() -> service(false).select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "typescript-correctness", BigDecimal.ONE, null)))
                .isInstanceOf(UnsupportedLanguageException.class);
    }

    @Test
    void anAttemptOnAChallengeWhoseLanguageIsOffIsRefusedBeforeAnythingIsProvisioned() {
        EvaluationRubricService off = service(false);
        PracticalChallengeEntity typescript = challengeOf("TYPESCRIPT");

        assertThatThrownBy(() -> off.requireServedLanguage(typescript))
                .isInstanceOf(UnsupportedLanguageException.class);
        off.requireServedLanguage(challengeOf("JAVA"));
        service(true).requireServedLanguage(typescript);
    }

    @Test
    void aLegacyChallengeWithoutLanguageIsServedAsJava() {
        service(false).requireServedLanguage(PracticalChallengeEntity.builder().id(CHALLENGE_ID).build());
    }

    @Test
    void aJavaScriptChallengeWithoutSelectionReadsItsOwnDefault() {
        EvaluationProfileEntity javascript = preset("javascript-correctness", ProgrammingLanguage.JAVASCRIPT, "");
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("javascript-correctness"))
                .thenReturn(Optional.of(javascript));
        PracticalChallengeEntity challenge = challengeOf("JAVASCRIPT");
        own(challenge);

        EvaluationRubricResponse result = service(false).read(CHALLENGE_ID, CREATOR_ID);

        assertThat(result.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
        assertThat(result.weights().correctness()).isEqualTo(100);
        assertThat(challenge.getEvaluationProfileId()).isEqualTo(javascript.getId());
    }

    @Test
    void aTypeScriptChallengeWithoutSelectionReadsItsOwnDefault() {
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("typescript-correctness"))
                .thenReturn(Optional.of(typescriptPreset));
        own(challengeOf("TYPESCRIPT"));

        assertThat(service(true).read(CHALLENGE_ID, CREATOR_ID).language())
                .isEqualTo(ProgrammingLanguage.TYPESCRIPT);
    }

    @Test
    void aJavaScriptChallengeCanSaveACustomRubricWithCorrectnessAlone() {
        own(challengeOf("JAVASCRIPT"));
        givenTheJavaScriptPreset();

        EvaluationRubricResponse saved = javascriptService().select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest(
                "custom", "javascript-correctness", BigDecimal.ONE, weights(100, 0, 0, 0), List.of()));

        assertThat(saved.language()).isEqualTo(ProgrammingLanguage.JAVASCRIPT);
        assertThat(saved.applicableDimensions()).containsExactly("correctness");
        assertThat(saved.weights().correctness()).isEqualTo(100);
    }

    @Test
    void aJavaScriptChallengeCannotWeighPerformance() {
        own(challengeOf("JAVASCRIPT"));
        givenTheJavaScriptPreset();

        assertThatThrownBy(() -> javascriptService().select(CHALLENGE_ID, CREATOR_ID, new EvaluationRubricRequest(
                "custom", "javascript-correctness", BigDecimal.ONE, weights(80, 20, 0, 0), List.of())))
                .isInstanceOf(NotApplicableRubricException.class)
                .hasMessageContaining("performance");
    }

    @Test
    void anExplicitIncompatibleLegacyNameIsNeverReplacedByALanguageDefault() {
        PracticalChallengeEntity challenge = challengeOf("JAVASCRIPT");
        challenge.assignEvaluationProfile("introductory");
        own(challenge);
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory"))
                .thenReturn(Optional.of(javaPreset));

        assertThatThrownBy(() -> service(false).read(CHALLENGE_ID, CREATOR_ID))
                .isInstanceOf(InvalidEvaluationRubricException.class);
    }

    private void own(PracticalChallengeEntity challenge) {
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

    private static PracticalChallengeEntity challengeOf(String languageName) {
        return challengeOf(languageName, "-algorithms-auto-tests-v1");
    }

    private static PracticalChallengeEntity refactoringChallengeOf(String languageName) {
        return challengeOf(languageName, "-refactoring-v1");
    }

    private static PracticalChallengeEntity challengeOf(String languageName, String typeSuffix) {
        LanguageEntity language = LanguageEntity.builder().id(languageName.toLowerCase()).name(languageName).build();
        ProfileEntity profile = ProfileEntity.builder().id("io").name("io").language(language).version(1)
                .active(true).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(languageName.toLowerCase() + typeSuffix)
                .profile(profile).version(1).active(true).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).challengeType(type).statement("statement")
                .userCreatorId(CREATOR_ID).build();
    }

    private static EvaluationProfileEntity preset(String name, ProgrammingLanguage language, String styleChecks) {
        return EvaluationProfileEntity.builder().id(UUID.randomUUID()).name(name).version(1).language(language)
                .sandboxImageId("img").active(true).correctnessThreshold(50.0).styleChecks(styleChecks).build();
    }

    /** The engine rubric the mapper returns for a stored profile: its language and its stored criteria. */
    private static EvaluationProfile engineProfile(EvaluationProfileEntity entity) {
        boolean statics = entity.getLanguage() == ProgrammingLanguage.JAVA;
        return EvaluationProfile.builder().id(entity.getName()).version(entity.getVersion())
                .language(entity.getLanguage()).sandboxImageId("img")
                .correctnessThreshold(BigDecimal.valueOf(50))
                .styleChecks(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.fromStored(entity.getStyleChecks()))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(statics ? 40 : 100))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(statics ? 20 : 0))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(statics ? 20 : 0))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(statics ? 20 : 0))
                .build();
    }

    private static Map<String, BigDecimal> weights(int correctness, int performance, int complexity, int style) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        map.put("correctness", BigDecimal.valueOf(correctness));
        map.put("performance", BigDecimal.valueOf(performance));
        map.put("complexity", BigDecimal.valueOf(complexity));
        map.put("style", BigDecimal.valueOf(style));
        return map;
    }
}
