package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the correction read endpoint: real security filter, real
 * ownership rule and the correction rows read back from the schema. Each test
 * rolls its database changes back.
 */
@SpringBootTest(properties = {"eureka.client.enabled=false", "authz.mode=on"})
@AutoConfigureMockMvc
@Transactional
class AttemptCorrectionIntegrationTest {

    private static final String STUDENT = "10000000-0000-4000-8000-000000000001";

    private static final UUID GUEST = UUID.fromString("10000000-0000-4000-8000-000000000006");

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final Set<String> READ_PERMISSIONS = Set.of(
            "practical-challenge.attempt.read", "practical-challenge.correction.read");

    private static final String SECRET = "EXPECTED-OUTPUT-SECRET";

    /**
     * Name of a failing case of a suite that hides its individual tests. It must
     * never reach the student through any channel of their answer.
     */
    private static final String HIDDEN_CASE = "caso: reservado";

    private static final Instant BASE_TIME = Instant.parse("2026-09-25T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private EvaluationProfileJpaRepository evaluationProfileRepository;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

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

    private EvaluationProfileEntity profile;

    private AttemptFixture fixture;

    @BeforeEach
    void createsTheAttemptAndLoadsTheProfile() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            Set<String> permissions = GUEST.equals(principalId) ? Set.of() : READ_PERMISSIONS;
            return new PermissionSnapshot(principalId, ORGANIZATION, 1, permissions);
        });
        seeder.seed();
        profile = evaluationProfileRepository.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory")
                .orElseThrow();
        fixture = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository);
        attempt = fixture.createAttempt(STUDENT);
    }

    @Test
    void theOwnerReadsTheirCompletedCorrection() throws Exception {
        EngineCorrectionEntity correction = store(EngineCorrectionStatus.COMPLETED, "87.50", "PASSED",
                "Reduce the nesting\nRename the variable", null, BASE_TIME);
        dimension(correction, "CORRECTNESS", CorrectionSource.SANDBOX, "COMPLETED", 100.0, 60.0, 60.0);
        dimension(correction, "STYLE", CorrectionSource.STATIC, "COMPLETED", 75.0, 40.0, 30.0);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.verdict").value("PASSED"))
                .andExpect(jsonPath("$.quality").value(87.5))
                .andExpect(jsonPath("$.reason").value(nullValue()))
                .andExpect(jsonPath("$.feedback[0]").value("Reduce the nesting"))
                .andExpect(jsonPath("$.feedback[1]").value("Rename the variable"))
                .andExpect(jsonPath("$.dimensions", hasSize(2)))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'CORRECTNESS')].evidence.tests_passed")
                        .value(1))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'CORRECTNESS')].evidence.tests_total")
                        .value(2))
                .andExpect(jsonPath("$.profile_version").value(1))
                .andExpect(jsonPath("$.engine_version").value("1"))
                .andExpect(jsonPath("$.evaluated_at").exists());
    }

    @Test
    void summaryPinsTheCorrectionAndAnOlderCorrectionRemainsReadable() throws Exception {
        EngineCorrectionEntity old = store(EngineCorrectionStatus.COMPLETED, "50.00", "NOT_PASSED",
                "legacy", null, BASE_TIME);
        EngineCorrectionEntity current = store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED",
                "new", null, BASE_TIME.plusSeconds(30));
        mockMvc.perform(get(path() + "/summary").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(current.getId().toString()))
                .andExpect(jsonPath("$.challenge_id").value(attempt.getPracticalChallenge().motorChallengeId()))
                .andExpect(jsonPath("$.score_max").value(100))
                .andExpect(jsonPath("$.summary_items", hasSize(0)))
                .andExpect(jsonPath("$.feedback_available").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Vary", "Accept-Language"));
        String detail = path().replace("/correction", "/corrections/") + old.getId();
        mockMvc.perform(get(detail).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(old.getId().toString()))
                .andExpect(jsonPath("$.quality").value(50));
        mockMvc.perform(get(detail).headers(user("10000000-0000-4000-8000-000000000004", "STUDENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    void submissionMetadataIsIndependentOfCorrectionAndRejectsReferences() throws Exception {
        String submission = path().replace("/correction", "/submission");
        mockMvc.perform(get(submission).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attempt.getId()))
                .andExpect(jsonPath("$.submitted_sha").value(nullValue()))
                .andExpect(jsonPath("$.submitted_at").value(nullValue()))
                .andExpect(jsonPath("$.elapsed_to_submission_ms").value(nullValue()))
                .andExpect(jsonPath("$.files_available").value(false));
        mockMvc.perform(get(submission + "/files").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isConflict());
        mockMvc.perform(get(submission + "/files").param("ref", "main").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(submission).headers(user("10000000-0000-4000-8000-000000000007", "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(submission).headers(user("10000000-0000-4000-8000-000000000007", "PROFESSOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    void changingLanguageRendersSameStoredCorrectionWithoutRegrading() throws Exception {
        EngineCorrectionEntity correction = correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                .status(EngineCorrectionStatus.COMPLETED).quality(new BigDecimal("10.00"))
                .suggestedVerdict("NOT_PASSED").creationDatetime(BASE_TIME)
                .feedback("stored fallback")
                .feedbackItems("[{\"source\":\"CASE\",\"category\":\"REPORTED_CASES_PASSED\","
                        + "\"severity\":\"INFO\",\"dimension\":\"CORRECTNESS\",\"message\":\"stored fallback\","
                        + "\"message_key\":\"feedback.reportedCasesPassed\",\"message_args\":[\"10\"]}]")
                .build());
        mockMvc.perform(get(path()).header("Accept-Language", "es-AR").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback[0]").value("Todos los casos reportados aprobaron; la correctitud ponderada es 10/100."))
                .andExpect(jsonPath("$.feedback_items[0].message_key").value("feedback.reportedCasesPassed"));
        mockMvc.perform(get(path()).header("Accept-Language", "en-US").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correction_id").value(correction.getId().toString()))
                .andExpect(jsonPath("$.quality").value(10))
                .andExpect(jsonPath("$.feedback[0]").value("All reported cases passed; weighted correctness is 10/100."))
                .andExpect(jsonPath("$.feedback_items[0].message").value("All reported cases passed; weighted correctness is 10/100."));
        org.junit.jupiter.api.Assertions.assertEquals("stored fallback", correctionRepository.findById(correction.getId())
                .orElseThrow().getFeedback());
    }

    @Test
    void feedbackItemsExposeCodeAndParamsOnReadForStageOneKeysOnly() throws Exception {
        correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                .status(EngineCorrectionStatus.COMPLETED).quality(new BigDecimal("50.00"))
                .suggestedVerdict("NOT_PASSED").creationDatetime(BASE_TIME).feedback("stored")
                .feedbackItems("[{\"source\":\"CASE\",\"category\":\"CASE_FAILED\",\"severity\":\"ERROR\","
                        + "\"dimension\":\"CORRECTNESS\",\"case_name\":\"public\",\"message\":\"stored\","
                        + "\"message_key\":\"feedback.case.failed\",\"message_args\":[\"public\"]},"
                        + "{\"source\":\"STATIC\",\"category\":\"NESTING\",\"severity\":\"WARNING\","
                        + "\"dimension\":\"COMPLEXITY\",\"message\":\"stored static\","
                        + "\"message_key\":\"static.nesting\",\"message_args\":[3,3]},"
                        + "{\"source\":\"CASE\",\"category\":\"OLD\",\"severity\":\"INFO\","
                        + "\"message\":\"legacy row\"}]")
                .build());

        mockMvc.perform(get(path()).header("Accept-Language", "en").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback_items[0].code").value("PRACTICAL_FEEDBACK_CASE_FAILED"))
                .andExpect(jsonPath("$.feedback_items[0].params.caseName").value("public"))
                .andExpect(jsonPath("$.feedback_items[1].code").doesNotExist())
                .andExpect(jsonPath("$.feedback_items[1].params").doesNotExist())
                .andExpect(jsonPath("$.feedback_items[2].code").doesNotExist());
        mockMvc.perform(get(path() + "/summary").header("Accept-Language", "en").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary_items[?(@.category == 'CASE_FAILED')].code")
                        .value("PRACTICAL_FEEDBACK_CASE_FAILED"))
                .andExpect(jsonPath("$.summary_items[?(@.category == 'NESTING')].code").isEmpty());
    }

    @Test
    void pendingSummaryShowsPersistedStaticEvidenceWithoutFinalScore() throws Exception {
        correctionRepository.save(EngineCorrectionEntity.builder().attempt(attempt).evaluationProfile(profile)
                .profileVersion(profile.getVersion()).engineVersion("1").status(EngineCorrectionStatus.PARTIAL)
                .creationDatetime(BASE_TIME).feedback("stored static observation")
                .feedbackItems("[{\"source\":\"STATIC\",\"category\":\"NESTING\",\"severity\":\"WARNING\","
                        + "\"dimension\":\"COMPLEXITY\",\"file\":\"Main.java\",\"method\":\"solve\",\"line\":7,"
                        + "\"message\":\"stored static observation\",\"message_key\":\"static.nesting\","
                        + "\"message_args\":[3,3]}]").build());
        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.feedback").value(nullValue()));
        mockMvc.perform(get(path() + "/summary").header("Accept-Language", "en").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.summary_items[0].source").value("STATIC"))
                .andExpect(jsonPath("$.summary_items[0].message").value(containsString("nested control structures")))
                .andExpect(jsonPath("$.feedback_available").value(true));
    }

    @Test
    void theAnswerNeverCarriesTheEvidenceNorTheTests() throws Exception {
        EngineCorrectionEntity correction = store(EngineCorrectionStatus.COMPLETED, "50.00", "NOT_PASSED",
                "One case failed", null, BASE_TIME);
        dimension(correction, "CORRECTNESS", CorrectionSource.SANDBOX,
                "COMPLETED", 50.0, 60.0, 30.0);
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("PERFORMANCE")
                .source(CorrectionSource.SANDBOX)
                .state("COMPLETED")
                .evidence("{\"expectedOutput\":\"" + SECRET + "\",\"input\":\"secret-input\"}")
                .build());

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dimensions", hasSize(2)))
                .andExpect(content().string(not(containsString(SECRET))))
                .andExpect(content().string(not(containsString("expectedOutput"))))
                .andExpect(content().string(not(containsString("testCases"))))
                .andExpect(content().string(not(containsString("secret-input"))));
    }

    @Test
    void theEvidenceIsExposedThroughAWhitelistAndTheStructuredFeedbackComesWithIt() throws Exception {
        EngineCorrectionEntity correction = correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(profile)
                .profileVersion(profile.getVersion())
                .engineVersion("1")
                .status(EngineCorrectionStatus.COMPLETED)
                .quality(new BigDecimal("50.00"))
                .suggestedVerdict("NOT_PASSED")
                .feedback("No pasó el caso «caso: negativos».")
                .feedbackItems("[{\"source\":\"CASE\",\"category\":\"CASE_FAILED\",\"severity\":\"ERROR\","
                        + "\"dimension\":\"CORRECTNESS\",\"caseName\":\"caso: negativos\","
                        + "\"message\":\"No pasó el caso «caso: negativos».\"}]")
                .creationDatetime(BASE_TIME)
                .build());
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("CORRECTNESS")
                .source(CorrectionSource.SANDBOX)
                .state("COMPLETED")
                .subScore(50.0)
                .weight(60.0)
                .contribution(30.0)
                .evidence("{\"tests_passed\":1,\"tests_total\":2,\"failed_cases\":[\"caso: negativos\"],"
                        + "\"expectedOutput\":\"" + SECRET + "\",\"actual\":\"4\",\"testCode\":\"assertEquals\"}")
                .build());
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension("STYLE")
                .source(CorrectionSource.STATIC)
                .state("COMPLETED")
                .subScore(90.0)
                .weight(40.0)
                .contribution(36.0)
                .evidence("{\"findings\":[\"x\"],\"issues\":[{\"source\":\"STATIC\",\"category\":\"NAMING\","
                        + "\"severity\":\"WARNING\",\"dimension\":\"STYLE\",\"file\":\"Main.java\","
                        + "\"method\":\"calcular\",\"line\":4,\"message\":\"nombre\",\"expected\":\"" + SECRET
                        + "\"}]}")
                .build());

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback_items[0].category").value("CASE_FAILED"))
                .andExpect(jsonPath("$.feedback_items[0].case_name").value("caso: negativos"))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'CORRECTNESS')].evidence.tests_passed")
                        .value(1))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'CORRECTNESS')].evidence.failed_cases[0]")
                        .value("caso: negativos"))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'STYLE')].evidence.issues[0].line").value(4))
                .andExpect(jsonPath("$.dimensions[?(@.dimension == 'STYLE')].evidence.issues[0].method")
                        .value("calcular"))
                .andExpect(content().string(not(containsString(SECRET))))
                .andExpect(content().string(not(containsString("expectedOutput"))))
                .andExpect(content().string(not(containsString("testCode"))))
                .andExpect(content().string(not(containsString("actual"))))
                .andExpect(content().string(not(containsString("\"findings\""))));
    }

    @Test
    void theStudentNeverReadsTheNameOfACaseASuiteHid() throws Exception {
        EngineCorrectionEntity correction = correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt).evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                .status(EngineCorrectionStatus.COMPLETED).quality(new BigDecimal("50.00"))
                .suggestedVerdict("NOT_PASSED")
                .feedback("No pasó el caso «" + HIDDEN_CASE + "».")
                .feedbackItems("[{\"source\":\"CASE\",\"category\":\"CASE_FAILED\",\"severity\":\"ERROR\","
                        + "\"dimension\":\"CORRECTNESS\",\"caseName\":\"" + HIDDEN_CASE + "\","
                        + "\"message\":\"No pasó el caso «" + HIDDEN_CASE + "».\"}]")
                .creationDatetime(BASE_TIME)
                .build());
        dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction).dimension("CORRECTNESS").source(CorrectionSource.SANDBOX)
                .state("COMPLETED").subScore(0.0).weight(100.0).contribution(0.0)
                .evidence("{\"tests_passed\":0,\"tests_total\":1,\"failed_cases\":[\"" + HIDDEN_CASE
                        + "\"],\"hidden_failed_cases\":[\"" + HIDDEN_CASE + "\"],\"hidden_result_counts\":true,"
                        + "\"suites\":[{\"id\":\"bordes\",\"visibility\":\"SCORE\",\"approved\":false,"
                        + "\"earned\":0,\"max\":1}]}")
                .build());

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(HIDDEN_CASE))))
                .andExpect(content().string(not(containsString("hidden_failed_cases"))))
                .andExpect(content().string(not(containsString("hidden_result_counts"))))
                .andExpect(content().string(not(containsString("approved"))))
                .andExpect(content().string(not(containsString("SCORE"))));
        mockMvc.perform(get(path() + "/summary").headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(HIDDEN_CASE))));

        assignedTeacher("20000000-0000-4000-8000-000000000001");
        mockMvc.perform(get(path()).headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(HIDDEN_CASE)));
    }

    @Test
    void aCorrectionStoredBeforeTheStructuredFeedbackExistedStillReads() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedback[0]").value("Nice"))
                .andExpect(jsonPath("$.feedback_items").value(nullValue()));
    }

    @Test
    void anAttemptThatIsNotTheStudentsIsNotFoundLikeAnUnknownOne() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);

        mockMvc.perform(get(path()).headers(user("10000000-0000-4000-8000-000000000002", "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"))
                .andExpect(content().string(not(containsString("Nice"))));
        mockMvc.perform(get("/api/practical-challenge/attempts/does-not-exist/correction")
                        .headers(user("10000000-0000-4000-8000-000000000002", "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"));
    }

    @Test
    void anAssignedProfessorReadsTheAttemptWhateverTheChallengeAndTheStudent() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);
        assignedTeacher("20000000-0000-4000-8000-000000000001");

        mockMvc.perform(get(path()).headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void aProfessorOfAnotherCourseIsDeniedWithAccessDenied() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);

        mockMvc.perform(get(path()).headers(user("20000000-0000-4000-8000-000000000002", "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(content().string(not(containsString("Nice"))));
    }

    @Test
    void aCallerWithBothRolesIsAProfessorAndNeedNotOwnTheAttempt() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);
        assignedTeacher("10000000-0000-4000-8000-000000000005");

        mockMvc.perform(get(path()).headers(user("10000000-0000-4000-8000-000000000005", "STUDENT,PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mockMvc.perform(get(path()).headers(user("10000000-0000-4000-8000-000000000005", "PROFESSOR,STUDENT")))
                .andExpect(status().isOk());
    }

    @Test
    void anEvaluationInFlightDoesNotHideAGradeTheAttemptAlreadyHas() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "80.00", "PASSED", "Done", null, BASE_TIME);
        store(EngineCorrectionStatus.PARTIAL, null, null, null, null, BASE_TIME.plus(1, ChronoUnit.HOURS));

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(80.0));
    }

    @Test
    void anEvaluationInFlightIsShownWhenItIsTheOnlyOne() throws Exception {
        store(EngineCorrectionStatus.PARTIAL, null, null, null, null, BASE_TIME);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_PENDING"));
    }

    @Test
    void aClosedCorrectionShowsItsWaitingDimensionsAsNotGraded() throws Exception {
        EngineCorrectionEntity correction = store(EngineCorrectionStatus.ERROR, null, null,
                "Error del entorno", CorrectionReason.ENVIRONMENT_COMPILE_ERROR, BASE_TIME);
        dimension(correction, "STYLE", CorrectionSource.STATIC, "COMPLETED", 80.0, 40.0, 32.0);
        dimension(correction, "CORRECTNESS", CorrectionSource.SANDBOX, "NOT_GRADED", null, 60.0, null);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.dimensions[?(@.dimension=='CORRECTNESS')].state").value("NOT_GRADED"))
                .andExpect(content().string(not(containsString("PENDING_SANDBOX"))));
    }

    @Test
    void aLegacyTokenInTheStoredRowsNeverFailsTheRead() throws Exception {
        EngineCorrectionEntity correction = store(EngineCorrectionStatus.COMPLETED, "60.00", "PASSED", "ok", null,
                BASE_TIME);
        dimension(correction, "STYLE", CorrectionSource.STATIC, "COMPLETED", 80.0, 40.0, 32.0);
        dimension(correction, "OLD_DIMENSION", CorrectionSource.STATIC, "COMPLETED", 10.0, 10.0, 1.0);
        dimension(correction, "COMPLEXITY", CorrectionSource.STATIC, "SOME_OLD_STATE", 50.0, 20.0, 10.0);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dimensions", hasSize(2)))
                .andExpect(jsonPath("$.dimensions[?(@.dimension=='COMPLEXITY')].state").value("NOT_APPLICABLE"))
                .andExpect(content().string(not(containsString("OLD_DIMENSION"))));
    }

    @Test
    void anUnknownAttemptIsNotFound() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/attempts/does-not-exist/correction")
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"));
    }

    @Test
    void anAttemptWithoutCorrectionIsNotFound() throws Exception {
        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/correction-not-found"));
    }

    @Test
    void aPartialCorrectionIsInProgressWithoutQualityNorFeedback() throws Exception {
        EngineCorrectionEntity correction = store(EngineCorrectionStatus.PARTIAL, null, null,
                "static hint that must not show yet", null, BASE_TIME);
        dimension(correction, "STYLE", CorrectionSource.STATIC, "COMPLETED", 80.0, 40.0, 32.0);
        dimension(correction, "CORRECTNESS", CorrectionSource.SANDBOX, "PENDING_SANDBOX", null, null, null);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_PENDING"))
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.feedback").value(nullValue()))
                .andExpect(jsonPath("$.reason").value(nullValue()))
                .andExpect(jsonPath("$.dimensions", hasSize(2)));
    }

    @Test
    void anEnvironmentErrorReturnsItsFeedbackAndReason() throws Exception {
        store(EngineCorrectionStatus.ERROR, null, null,
                "Error del entorno: la suite de pruebas no compila. No es tu culpa.",
                CorrectionReason.ENVIRONMENT_COMPILE_ERROR, BASE_TIME);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.reason").value("ENVIRONMENT_COMPILE_ERROR"))
                .andExpect(jsonPath("$.feedback[0]").value(containsString("No es tu culpa")));
    }

    @Test
    void aJvmExitReturnsItsFeedbackAndReason() throws Exception {
        store(EngineCorrectionStatus.ERROR, null, null,
                "Your code ended the JVM with System.exit; remove it and try again.",
                CorrectionReason.STUDENT_JVM_EXIT, BASE_TIME);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("STUDENT_JVM_EXIT"))
                .andExpect(jsonPath("$.feedback[0]").value(containsString("System.exit")));
    }

    @Test
    void anOldCorrectionWithoutFeedbackNorReasonReadsAsNulls() throws Exception {
        store(EngineCorrectionStatus.COMPLETED, "70.00", "PASSED", null, null, BASE_TIME);

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quality").value(70.0))
                .andExpect(jsonPath("$.feedback").value(nullValue()))
                .andExpect(jsonPath("$.reason").value(nullValue()));
    }

    @Test
    void theNewestCorrectionWins() throws Exception {
        store(EngineCorrectionStatus.NO_COMPILE, null, "NOT_PASSED", "Does not compile",
                CorrectionReason.STUDENT_NO_COMPILE, BASE_TIME);
        store(EngineCorrectionStatus.COMPLETED, "95.00", "PASSED", "Great", null, BASE_TIME.plus(1, ChronoUnit.HOURS));

        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.quality").value(95.0));
    }

    @Test
    void theChallengeVersionIsExposedOnlyToTheCreatorOfTheChallenge() throws Exception {
        attempt = fixture.createAttemptOnChallengeOf(STUDENT, "20000000-0000-4000-8000-000000000008");
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);
        assignedTeacher("20000000-0000-4000-8000-000000000008");
        assignedTeacher("20000000-0000-4000-8000-000000000007");

        mockMvc.perform(get(path()).headers(user("20000000-0000-4000-8000-000000000008", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_version_sha").value("abc123"));
        mockMvc.perform(get(path()).headers(user("20000000-0000-4000-8000-000000000007", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_version_sha").value(nullValue()));
        mockMvc.perform(get(path()).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_version_sha").value(nullValue()));
    }

    @Test
    void aServiceCallerWithTheMsRoleReadsAnyAttemptAndSeesTheChallengeVersion() throws Exception {
        attempt = fixture.createAttemptOnChallengeOf(STUDENT, "20000000-0000-4000-8000-000000000008");
        store(EngineCorrectionStatus.COMPLETED, "90.00", "PASSED", "Nice", null, BASE_TIME);

        mockMvc.perform(get(path()).headers(service("MS,practical-challenge.ping.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.challenge_version_sha").value("abc123"));
    }

    @Test
    void aServiceCallerWithoutTheMsRoleIsRejected() throws Exception {
        mockMvc.perform(get(path()).headers(service("other.scope")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsACallerWithoutAnAllowedRole() throws Exception {
        mockMvc.perform(get(path()).headers(user(GUEST.toString(), "GUEST")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnUnauthenticatedCaller() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        mockMvc.perform(get(path()).headers(headers))
                .andExpect(status().isUnauthorized());
    }

    private String path() {
        return "/api/practical-challenge/attempts/" + attempt.getId() + "/correction";
    }

    private void assignedTeacher(String userId) {
        when(teachingMembership.teachingMembershipOf(attempt.getCourseCohortId(), userId)).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(attempt.getCourseCohortId(), userId,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private EngineCorrectionEntity store(EngineCorrectionStatus status, String quality, String verdict,
            String feedback, CorrectionReason reason, Instant createdAt) {
        return correctionRepository.save(EngineCorrectionEntity.builder()
                .attempt(attempt)
                .evaluationProfile(profile)
                .profileVersion(profile.getVersion())
                .engineVersion("1")
                .status(status)
                .quality(quality == null ? null : new BigDecimal(quality))
                .suggestedVerdict(verdict)
                .feedback(feedback)
                .reason(reason)
                .creationDatetime(createdAt)
                .build());
    }

    private CorrectionDimensionEntity dimension(EngineCorrectionEntity correction, String name,
            CorrectionSource source, String state, Double subScore, Double weight, Double contribution) {
        return dimensionRepository.save(CorrectionDimensionEntity.builder()
                .engineCorrection(correction)
                .dimension(name)
                .source(source)
                .state(state)
                .subScore(subScore)
                .weight(weight)
                .contribution(contribution)
                .evidence("{\"testsPassed\":1,\"testsTotal\":2}")
                .build());
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "motor-service");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        return headers;
    }
}
