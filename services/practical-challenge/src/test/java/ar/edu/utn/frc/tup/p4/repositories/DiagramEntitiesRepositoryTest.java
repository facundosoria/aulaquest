package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.OriginalityAlertEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.OriginalityAlertStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Round-trip test of the repositories for the diagram's new entities
 * (executions and correction pipeline), verifying that each relationship
 * is persisted and can be recovered correctly.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class DiagramEntitiesRepositoryTest {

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
    private ExecutionJpaRepository executionRepository;

    @Autowired
    private TestExecutionJpaRepository testExecutionRepository;

    @Autowired
    private TeacherCorrectionJpaRepository teacherCorrectionRepository;

    @Autowired
    private LlmCorrectionJpaRepository llmCorrectionRepository;

    @Autowired
    private EvaluationProfileJpaRepository evaluationProfileRepository;

    @Autowired
    private EngineCorrectionJpaRepository engineCorrectionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository correctionDimensionRepository;

    @Autowired
    private ProfileDimensionWeightJpaRepository profileDimensionWeightRepository;

    @Autowired
    private OriginalityAlertJpaRepository originalityAlertRepository;

    private AttemptEntity attempt;

    @BeforeEach
    void createsTheBaseChallengeAndAttempt() {
        LanguageEntity language = languageRepository.save(
                LanguageEntity.builder().id("java").name("JAVA").build());
        ProfileEntity profile = profileRepository.save(ProfileEntity.builder()
                .id("java-io-v1")
                .name("java-input-output")
                .language(language)
                .version(1)
                .active(true)
                .build());
        ChallengeTypeEntity challengeType = challengeTypeRepository.save(ChallengeTypeEntity.builder()
                .id("algorithms-auto-tests-v1")
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(true)
                .build());
        PracticalChallengeEntity challenge = challengeRepository.save(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId("challenge-1")
                .challengeType(challengeType)
                .statement("Read two numbers and print their sum.")
                .repositoryUrl("https://github.com/org/challenge-1")
                .versionCommitSha("abc123")
                .creationDatetime(Instant.now())
                .version(1)
                .build());
        attempt = attemptRepository.save(AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .practicalChallenge(challenge)
                .repositoryUrl("https://github.com/org/attempt-1")
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build());
    }

    @Test
    void savesAndRetrievesAnExecutionWithItsTestResults() {
        ExecutionEntity execution = executionRepository.save(ExecutionEntity.builder()
                .attempt(attempt)
                .type(ExecutionType.SUBMIT)
                .status(ExecutionStatus.DONE)
                .creationDatetime(Instant.now())
                .cheatingSuspected(false)
                .build());

        testExecutionRepository.save(TestExecutionEntity.builder()
                .execution(execution)
                .testClassname("SumTest")
                .testMethod("addTwoNumbers")
                .passed(true)
                .build());

        List<TestExecutionEntity> results = testExecutionRepository.findAllByExecutionId(execution.getId());

        assertEquals(1, executionRepository.count());
        assertEquals(1, results.size());
        assertEquals("SumTest", results.get(0).getTestClassname());
        assertTrue(results.get(0).isPassed());
    }

    @Test
    void savesAndRetrievesATeacherCorrection() {
        teacherCorrectionRepository.save(TeacherCorrectionEntity.builder()
                .attempt(attempt)
                .creationDatetime(Instant.now())
                .version(1)
                .description("Good job")
                .userId("teacher-1")
                .manualScore(9.0)
                .build());

        assertEquals(1, teacherCorrectionRepository.count());
    }

    @Test
    void savesAndRetrievesAnLlmCorrection() {
        llmCorrectionRepository.save(LlmCorrectionEntity.builder()
                .attempt(attempt)
                .llmCallId("call-1")
                .score(8.5)
                .status(LlmCorrectionStatus.DONE)
                .message("Good handling of edge cases")
                .creationDatetime(Instant.now())
                .responseDatetime(Instant.now())
                .build());

        assertEquals(1, llmCorrectionRepository.count());
    }

    @Test
    void savesAndRetrievesAPendingLlmCorrection() {
        LlmCorrectionEntity saved = llmCorrectionRepository.save(LlmCorrectionEntity.builder()
                .attempt(attempt)
                .llmCallId("call-pending-1")
                .score(null)
                .status(LlmCorrectionStatus.PENDING)
                .message("{\"reason\":\"MODEL_UNAVAILABLE\"}")
                .creationDatetime(Instant.now())
                .responseDatetime(Instant.now())
                .build());

        assertEquals(LlmCorrectionStatus.PENDING,
                llmCorrectionRepository.findById(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void savesAndRetrievesAnEngineCorrectionWithItsDimensions() {
        EvaluationProfileEntity evaluationProfile = evaluationProfileRepository.save(EvaluationProfileEntity.builder()
                .name("Default profile")
                .version(1)
                .correctnessThreshold(0.7)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .active(true)
                .build());

        EngineCorrectionEntity engineCorrection = engineCorrectionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(evaluationProfile)
                .profileVersion(1)
                .engineVersion("1.0.0")
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(BigDecimal.valueOf(80))
                .approvalThreshold(0.6)
                .creationDatetime(Instant.now())
                .build());

        correctionDimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(engineCorrection)
                .dimension("style")
                .subScore(0.9)
                .weight(0.2)
                .contribution(0.18)
                .source(CorrectionSource.STATIC)
                .state("evaluated")
                .evidence("{\"detail\":\"no warnings\"}")
                .build());

        profileDimensionWeightRepository.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(evaluationProfile)
                .dimension("style")
                .weight(20)
                .params("{}")
                .build());

        assertEquals(1, evaluationProfileRepository.count());
        assertEquals(1, engineCorrectionRepository.count());
        assertEquals(1, correctionDimensionRepository.count());
        assertEquals(1, profileDimensionWeightRepository.count());
    }

    @Test
    void savesAndRetrievesAnOriginalityAlert() {
        originalityAlertRepository.save(OriginalityAlertEntity.builder()
                .attempt(attempt)
                .maxSimilarity(0.85)
                .threshold(0.70)
                .status(OriginalityAlertStatus.PENDING)
                .affectsQuality(true)
                .creationDatetime(Instant.now())
                .build());

        assertEquals(1, originalityAlertRepository.count());
        assertEquals(OriginalityAlertStatus.PENDING,
                originalityAlertRepository.findAll().get(0).getStatus());
    }
}
