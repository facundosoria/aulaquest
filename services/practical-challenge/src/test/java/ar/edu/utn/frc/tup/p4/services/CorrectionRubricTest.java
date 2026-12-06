package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionRubricResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.SubmissionReadPolicy;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The rubric block of a stored correction: it comes from the profile linked to
 * that correction, whatever the challenge selects afterwards.
 */
class CorrectionRubricTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final String STUDENT_ID = "student-1";

    private static final String DEFAULT_STYLE = "NAMING,LONG_METHOD,DUPLICATE_LITERAL";

    private EvaluationProfileJpaRepository profileRepository;

    private ProfileDimensionWeightJpaRepository weightRepository;

    private EngineCorrectionJpaRepository correctionRepository;

    private CorrectionQueryService service;

    private PracticalChallengeEntity challenge;

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        profileRepository = mock(EvaluationProfileJpaRepository.class);
        weightRepository = mock(ProfileDimensionWeightJpaRepository.class);
        correctionRepository = mock(EngineCorrectionJpaRepository.class);
        AttemptJpaRepository attemptRepository = mock(AttemptJpaRepository.class);
        CorrectionDimensionJpaRepository dimensionRepository = mock(CorrectionDimensionJpaRepository.class);
        service = new CorrectionQueryService(attemptRepository, correctionRepository, dimensionRepository,
                new EngineCorrectionMapper(), new CorrectionRubricMapper(profileRepository, weightRepository),
                new AttemptReadAccessPolicy(mock(TeachingCourseAccessPolicy.class)),
                mock(SubmissionReadPolicy.class), mock(LlmGradingFeedbackService.class),
                mock(AttemptGradeAdjustmentService.class), new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))),
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry());
        challenge = PracticalChallengeEntity.builder().id("challenge-1").userCreatorId("teacher-1").build();
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).practicalChallenge(challenge).studentId(STUDENT_ID)
                .creationDatetime(Instant.now()).build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(dimensionRepository.findAllByEngineCorrectionId(any())).thenReturn(List.of());
    }

    @Test
    void presetCorrectionDescribesThePublishedPreset() {
        EvaluationProfileEntity preset = profile("java-default", 2, null, null, DEFAULT_STYLE);
        weights(preset, 60, 10, 15, 15);

        CorrectionRubricResponse rubric = read(correctionWith(preset)).getRubric();

        assertThat(rubric.mode()).isEqualTo("preset");
        assertThat(rubric.presetName()).isEqualTo("java-default");
        assertThat(rubric.presetVersion()).isEqualTo(2);
        assertThat(rubric.profileName()).isEqualTo("java-default");
        assertThat(rubric.profileVersion()).isEqualTo(2);
        assertThat(rubric.correctnessThreshold()).isEqualTo(70.0);
        assertThat(rubric.weights()).hasToString("Weights[correctness=60, performance=10, complexity=15, style=15]");
        assertThat(rubric.styleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void customCorrectionKeepsItsBaseAndItsNonDefaultStyleChecks() {
        EvaluationProfileEntity base = profile("java-default", 2, null, null, DEFAULT_STYLE);
        EvaluationProfileEntity custom = profile("challenge-challenge-1", 3, "challenge-1", base.getId(),
                "LARGE_CLASS,UNUSED_CODE,SYSTEM_OUT_OUTSIDE_MAIN");
        weights(custom, 50, 0, 20, 30);
        when(profileRepository.findById(base.getId())).thenReturn(Optional.of(base));

        CorrectionRubricResponse rubric = read(correctionWith(custom)).getRubric();

        assertThat(rubric.mode()).isEqualTo("custom");
        assertThat(rubric.presetName()).isEqualTo("java-default");
        assertThat(rubric.presetVersion()).isEqualTo(2);
        assertThat(rubric.profileName()).isEqualTo("challenge-challenge-1");
        assertThat(rubric.profileVersion()).isEqualTo(3);
        assertThat(rubric.weights()).hasToString("Weights[correctness=50, performance=0, complexity=20, style=30]");
        assertThat(rubric.styleChecks()).containsExactly("UNUSED_CODE", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS");
    }

    @Test
    void aRubricChangedAfterTheCorrectionDoesNotChangeTheAnswer() {
        EvaluationProfileEntity used = profile("challenge-challenge-1", 1, "challenge-1", null, "NAMING");
        weights(used, 70, 10, 10, 10);
        EngineCorrectionEntity correction = correctionWith(used);

        EvaluationProfileEntity later = profile("challenge-challenge-1", 2, "challenge-1", null, "");
        weights(later, 100, 0, 0, 0);
        challenge.selectEvaluationProfile(later);

        CorrectionRubricResponse rubric = read(correction).getRubric();

        assertThat(rubric.profileVersion()).isEqualTo(1);
        assertThat(rubric.weights()).hasToString("Weights[correctness=70, performance=10, complexity=10, style=10]");
        assertThat(rubric.styleChecks()).containsExactly("NAMING");
    }

    @Test
    void anOldCorrectionWithoutALinkedProfileHasNoRubric() {
        CorrectionResponse response = read(correctionWith(null));

        assertThat(response.getRubric()).isNull();
    }

    @Test
    void membersThatCannotBeRebuiltAreNullInsteadOfInvented() {
        EvaluationProfileEntity custom = profile("challenge-challenge-1", 1, "challenge-1", UUID.randomUUID(),
                "NAMING,NO_LONGER_IN_THE_CATALOG");
        weights(custom, 50, 50);

        CorrectionRubricResponse rubric = read(correctionWith(custom)).getRubric();

        assertThat(rubric.mode()).isEqualTo("custom");
        assertThat(rubric.presetName()).isNull();
        assertThat(rubric.presetVersion()).isNull();
        assertThat(rubric.weights()).isNull();
        assertThat(rubric.styleChecks()).isNull();
        assertThat(rubric.profileVersion()).isEqualTo(1);
    }

    @Test
    void theSummaryDoesNotCarryTheRubric() {
        EvaluationProfileEntity preset = profile("java-default", 2, null, null, DEFAULT_STYLE);
        weights(preset, 60, 10, 15, 15);
        correctionWith(preset);

        assertThat(service.findLatest(ATTEMPT_ID, STUDENT_ID, true, false).getRubric()).isNotNull();
        assertThat(Arrays.stream(CorrectionSummaryResponse.class.getRecordComponents()).map(c -> c.getName()))
                .doesNotContain("rubric");
    }

    @Test
    void theWireNamesAreSnakeCaseAndHoldNothingAboutTheTests() throws Exception {
        EvaluationProfileEntity preset = profile("java-default", 2, null, null, DEFAULT_STYLE);
        weights(preset, 60, 10, 15, 15);

        String json = new ObjectMapper().writeValueAsString(read(correctionWith(preset)).getRubric());

        assertThat(json).contains("\"preset_name\"", "\"preset_version\"", "\"profile_name\"", "\"profile_version\"",
                "\"correctness_threshold\"", "\"style_checks\"", "\"weights\"")
                .doesNotContain("evaluation_profile_id", "language", "sandbox", "test");
    }

    private CorrectionResponse read(EngineCorrectionEntity correction) {
        return service.findById(ATTEMPT_ID, correction.getId(), STUDENT_ID, true, false);
    }

    private EngineCorrectionEntity correctionWith(EvaluationProfileEntity profile) {
        EngineCorrectionEntity correction = EngineCorrectionEntity.builder().id(UUID.randomUUID()).attempt(attempt)
                .evaluationProfile(profile).status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("90.00")).creationDatetime(Instant.now()).build();
        when(correctionRepository.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
                ATTEMPT_ID, EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(correction));
        when(correctionRepository.findByIdAndAttemptId(correction.getId(), ATTEMPT_ID))
                .thenReturn(Optional.of(correction));
        return correction;
    }

    private EvaluationProfileEntity profile(String name, int version, String owner, UUID baseId, String styleChecks) {
        return EvaluationProfileEntity.builder().id(UUID.randomUUID()).name(name).version(version)
                .ownerChallengeId(owner).baseProfileId(baseId).styleChecks(styleChecks)
                .correctnessThreshold(70.0).language(ProgrammingLanguage.JAVA).active(true).build();
    }

    /** Stores the weights in the order correctness, performance, complexity, style; fewer than four leaves a gap. */
    private void weights(EvaluationProfileEntity profile, int... values) {
        String[] dimensions = {"CORRECTNESS", "PERFORMANCE", "COMPLEXITY", "STYLE", "CUSTOM_CRITERIA"};
        List<ProfileDimensionWeightEntity> rows = new ArrayList<>();
        for (int index = 0; index < values.length; index++) {
            rows.add(ProfileDimensionWeightEntity.builder().evaluationProfile(profile)
                    .dimension(dimensions[index]).weight(values[index]).build());
        }
        when(weightRepository.findAllByEvaluationProfileId(profile.getId())).thenReturn(rows);
    }

    @Test
    void theHistoricalRubricKeepsTheCustomCriteriaWeight() {
        EvaluationProfileEntity used = profile("challenge-challenge-1", 1, "challenge-1", null, "NAMING");
        weights(used, 60, 0, 0, 0, 40);

        CorrectionRubricResponse rubric = read(correctionWith(used)).getRubric();

        assertThat(rubric.weights().customCriteria()).isEqualTo(40);
        assertThat(rubric.weights().correctness()).isEqualTo(60);
    }
}
