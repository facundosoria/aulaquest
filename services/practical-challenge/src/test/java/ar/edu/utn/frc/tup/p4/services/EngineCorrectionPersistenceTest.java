package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Round trip of an evaluation through the real writer, mappers and schema:
 * what is stored is what the engine produced, and a partial correction can be
 * completed in place.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({EngineCorrectionWriter.class, EngineCorrectionMapper.class, ExecutionMapper.class,
        EvaluationProfileMapper.class, EngineProfileSeeder.class, DatabaseEvaluationProfileProvider.class})
class EngineCorrectionPersistenceTest {

    @Autowired
    private EngineCorrectionWriter writer;

    @Autowired
    private EngineCorrectionMapper correctionMapper;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private DatabaseEvaluationProfileProvider profileProvider;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private ExecutionJpaRepository executionRepository;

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

    private AttemptEntity attempt;

    private EvaluationProfile profile;

    @BeforeEach
    void seedsTheProfilesAndCreatesTheAttempt() {
        seeder.seed();
        profile = profileProvider.findProfile("advanced").orElseThrow();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("student-1");
    }

    @Test
    void storesACompletedEvaluationWithItsExecutionTestsAndDimensions() {
        EngineResult result = EngineFixtures.completed(profile);

        EngineCorrectionEntity saved = writer.save(attempt, profile, result);
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(saved.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.COMPLETED, correction.getStatus());
        assertEquals(0, result.getQuality().compareTo(correction.getQuality()));
        assertEquals("PASSED", correction.getSuggestedVerdict());
        assertEquals(60.0, correction.getApprovalThreshold());
        assertEquals(1, correction.getProfileVersion());
        assertEquals("advanced", correction.getEvaluationProfile().getName());
        assertEquals(attempt.getId(), correction.getAttempt().getId());
        assertNotNull(correction.getVersion());
        assertNotNull(correction.getFeedback());
        assertNull(correction.getReason());

        ExecutionEntity execution = correction.getExecution();
        assertEquals(ExecutionStatus.DONE, execution.getStatus());
        assertEquals(50L, execution.getExecutionTime());
        List<TestExecutionEntity> tests = testExecutionRepository.findAllByExecutionId(execution.getId());
        assertEquals(2, tests.size());
        assertTrue(tests.stream().allMatch(TestExecutionEntity::isPassed));

        assertEquals(4, dimensionRepository.findAllByEngineCorrectionId(saved.getId()).size());
        assertEquals(saved.getId(), correctionRepository.findByExecutionId(execution.getId()).orElseThrow().getId());
    }

    @Test
    void storesTheStaticFindingsAsJsonEvidenceThatRebuildsTheReport() {
        EngineCorrectionEntity saved = writer.save(attempt, profile, EngineFixtures.completed(profile));
        reload();

        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(saved.getId());

        StaticAnalysisReport report = correctionMapper.toStaticReport(rows).orElseThrow();
        assertEquals(List.of(EngineFixtures.COMPLEXITY_FINDING), report.getComplexityFindings());
        assertEquals(List.of(EngineFixtures.STYLE_FINDING), report.getStyleFindings());
        assertEquals(List.of(EngineFixtures.COMPLEXITY_ISSUE), report.getComplexityIssues());
        assertEquals(List.of(EngineFixtures.STYLE_ISSUE), report.getStyleIssues());
    }

    @Test
    void storesANoCompileEvaluationWithoutQualityNorTests() {
        EngineCorrectionEntity saved = writer.save(attempt, profile, EngineFixtures.noCompile(profile));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(saved.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.NO_COMPILE, correction.getStatus());
        assertNull(correction.getQuality());
        assertEquals(CorrectionReason.STUDENT_NO_COMPILE, correction.getReason());
        assertTrue(correction.getFeedback().contains("No compila"));
        assertEquals("NOT_PASSED", correction.getSuggestedVerdict());
        assertTrue(testExecutionRepository.findAllByExecutionId(correction.getExecution().getId()).isEmpty());
        assertEquals(2, dimensionRepository.findAllByEngineCorrectionId(saved.getId()).size());
    }

    @Test
    void storesAPartialEvaluationWaitingForTheSandbox() {
        EngineCorrectionEntity saved = writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(saved.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
        assertNull(correction.getQuality());
        assertEquals(ExecutionStatus.WAITING, correction.getExecution().getStatus());
        List<CorrectionDimensionEntity> rows = dimensionRepository.findAllByEngineCorrectionId(saved.getId());
        assertEquals(2, rows.stream().filter(row -> "PENDING_SANDBOX".equals(row.getState())).count());
    }

    @Test
    void aPartialCorrectionIsCompletedInPlaceAndItsVersionAdvances() {
        EngineCorrectionEntity saved = writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();
        EngineCorrectionEntity pending = correctionRepository.findById(saved.getId()).orElseThrow();
        Long versionBefore = pending.getVersion();

        pending.applyOutcome(EngineCorrectionStatus.COMPLETED, BigDecimal.valueOf(93.5), "PASSED", pending.getExecution());
        pending.getExecution().applyResult(ExecutionStatus.DONE, 1024L, 50L);
        dimensionRepository.findAllByEngineCorrectionId(saved.getId()).stream()
                .filter(row -> "PENDING_SANDBOX".equals(row.getState()))
                .forEach(row -> row.applyScore(100.0, 25.0, 25.0, "COMPLETED", null));
        correctionRepository.flush();
        reload();

        EngineCorrectionEntity completed = correctionRepository.findById(saved.getId()).orElseThrow();
        assertEquals(EngineCorrectionStatus.COMPLETED, completed.getStatus());
        assertEquals(0, BigDecimal.valueOf(93.5).compareTo(completed.getQuality()));
        assertEquals(ExecutionStatus.DONE, completed.getExecution().getStatus());
        assertEquals(versionBefore + 1, completed.getVersion());
        assertTrue(dimensionRepository.findAllByEngineCorrectionId(saved.getId()).stream()
                .noneMatch(row -> "PENDING_SANDBOX".equals(row.getState())));
    }

    @Test
    void failsWhenTheProfileVersionIsNotStored() {
        EvaluationProfile unknown = EvaluationProfile.builder()
                .id("advanced").version(99).language(profile.getLanguage()).build();

        assertThrows(IllegalStateException.class,
                () -> writer.save(attempt, unknown, EngineFixtures.completed(profile)));
    }

    @Test
    void recordsTheSandboxExecutionIdOnThePendingExecution() {
        EngineCorrectionEntity saved = writer.save(attempt, profile, EngineFixtures.pending(profile));
        reload();

        writer.recordSandboxExecutionId(saved.getId(), "sandbox-run-7");
        reload();

        EngineCorrectionEntity correction = correctionRepository.findById(saved.getId()).orElseThrow();
        assertEquals("sandbox-run-7", correction.getExecution().getSandboxExecutionId());
    }

    @Test
    void failsToRecordASandboxExecutionIdWhenTheCorrectionIsNotStored() {
        assertThrows(IllegalStateException.class,
                () -> writer.recordSandboxExecutionId(UUID.randomUUID(), "sandbox-run-7"));
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
