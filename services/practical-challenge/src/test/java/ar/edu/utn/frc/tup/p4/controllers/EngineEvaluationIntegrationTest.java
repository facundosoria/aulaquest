package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.SumSuite;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the evaluation endpoint in {@code app.engine.sandbox.mode=local}:
 * the whole engine wired by Spring, the real local runner compiling and running the
 * solution synchronously, and the correction stored in the schema. Each test rolls its
 * database changes back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EngineEvaluationIntegrationTest {

    private static final String EVALUATE_PATH = "/api/practical-challenge/engine/evaluate";

    private static final String STUDENT = "10000000-0000-4000-8000-000000000001";

    private static final String SUM_SOLUTION = """
            import java.util.Scanner;

            public class Main {
                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    System.out.println(scanner.nextInt() + scanner.nextInt());
                }
            }
            """;

    @MockitoBean
    private InstructorTestFilesProvider testFilesProvider;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

    @Autowired
    private CorrectionDimensionJpaRepository dimensionRepository;

    @Autowired
    private TestExecutionJpaRepository testExecutionRepository;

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
    private EvaluationProfileJpaRepository evaluationProfileRepository;

    private AttemptEntity attempt;

    @BeforeEach
    void seedsTheProfilesAndCreatesTheAttempt() {
        seeder.seed();
        attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT);
        when(testFilesProvider.fetchTestFiles(attempt.getPracticalChallenge().getId()))
                .thenReturn(SumSuite.testFiles());
    }

    @Test
    void completesSynchronouslyWithTheRealLocalRunnerAndStoresTheCorrection() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.verdict").value("PASSED"))
                .andExpect(jsonPath("$.tests_total").value(2))
                .andExpect(jsonPath("$.tests_passed").value(2))
                .andExpect(jsonPath("$.profile_id").value("introductory"))
                .andExpect(content().string(not(containsString("expectedOutput"))));

        EngineCorrectionEntity correction = onlyCorrection();
        assertEquals(EngineCorrectionStatus.COMPLETED, correction.getStatus());
        assertEquals("PASSED", correction.getSuggestedVerdict());
        assertEquals("introductory", correction.getEvaluationProfile().getName());
        assertEquals(1, correction.getProfileVersion());
        assertEquals(ExecutionStatus.DONE, correction.getExecution().getStatus());
        List<TestExecutionEntity> tests = testExecutionRepository.findAllByExecutionId(correction.getExecution().getId());
        assertEquals(2, tests.size());
        assertTrue(tests.stream().allMatch(TestExecutionEntity::isPassed));
        assertEquals(4, dimensionRepository.findAllByEngineCorrectionId(correction.getId()).size());
    }


    @Test
    void aPinnedNonDefaultProfileScoresWithItsOwnWeightsIgnoringTheRequestSelector() throws Exception {
        pinAttemptTo("advanced");
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyWithProfile(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION, "introductory")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.profile_id").value("advanced"));

        EngineCorrectionEntity correction = onlyCorrection();
        assertEquals("advanced", correction.getEvaluationProfile().getName());
        assertEquals(1, correction.getProfileVersion());
        Map<String, Double> advanced = weightsOf(correction);
        // advanced weighs the four dimensions alike; introductory weighs performance and complexity at zero
        assertTrue(advanced.get("PERFORMANCE") > 0.0);
        assertTrue(advanced.get("COMPLEXITY") > 0.0);
        assertEquals(advanced.get("CORRECTNESS"), advanced.get("STYLE"));
    }

    @Test
    void withoutAProfileTheDefaultOneIsUsedAsAnExplicitFallback() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_id").value("introductory"));

        Map<String, Double> introductory = weightsOf(onlyCorrection());
        assertEquals(0.0, introductory.get("PERFORMANCE"));
        assertEquals(0.0, introductory.get("COMPLEXITY"));
        assertTrue(introductory.get("CORRECTNESS") > introductory.get("STYLE"));
    }

    @Test
    void reportsAndStoresACompilationErrorWithoutQuality() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), "public class Main { void broken( }")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_COMPILE"))
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.compilation_error").exists());

        EngineCorrectionEntity correction = onlyCorrection();
        assertEquals(EngineCorrectionStatus.NO_COMPILE, correction.getStatus());
        assertNull(correction.getQuality());
    }

    @Test
    void aProfessorCanEvaluateAStudentsAttempt() throws Exception {
        when(teachingMembership.teachingMembershipOf(attempt.getCourseCohortId(), "20000000-0000-4000-8000-000000000001")).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership(attempt.getCourseCohortId(), "20000000-0000-4000-8000-000000000001",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void aProfessorOfAnotherCourseIsDeniedAndLeavesNoTrace() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000002", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        assertTrue(correctionsOfTheAttempt().isEmpty());
    }

    @Test
    void aStudentCannotEvaluateSomeoneElsesAttemptNorLeaveATrace() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000004", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), attempt.getPracticalChallenge().getId(), SUM_SOLUTION)))
                .andExpect(status().isNotFound());

        assertTrue(correctionsOfTheAttempt().isEmpty());
    }

    @Test
    void answersNotFoundForAnUnknownAttempt() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("no-such-attempt", "demo-sum", SUM_SOLUTION)))
                .andExpect(status().isNotFound());
    }

    @Test
    void answersBadRequestForAChallengeThatIsNotTheAttemptsAndStoresNothing() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(attempt.getId(), "nope", SUM_SOLUTION)))
                .andExpect(status().isBadRequest());

        assertTrue(correctionsOfTheAttempt().isEmpty());
    }

    @Test
    void answersBadRequestForAPathTraversalAttempt() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user(STUDENT, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submission_id\":\"" + attempt.getId() + "\",\"challenge_id\":\"" + attempt.getPracticalChallenge().getId() + "\","
                                + "\"language\":\"JAVA\",\"files\":[{\"path\":\"../Main.java\","
                                + "\"content\":\"class Main {}\"}]}"))
                .andExpect(status().isBadRequest());

        assertTrue(correctionsOfTheAttempt().isEmpty());
    }

    private EngineCorrectionEntity onlyCorrection() {
        List<EngineCorrectionEntity> corrections = correctionsOfTheAttempt();
        assertEquals(1, corrections.size());
        return corrections.get(0);
    }

    private List<EngineCorrectionEntity> correctionsOfTheAttempt() {
        return correctionRepository.findAll().stream()
                .filter(correction -> attempt.getId().equals(correction.getAttempt().getId()))
                .toList();
    }

    private String body(String attemptId, String challengeId, String code) {
        return "{\"submission_id\":\"" + attemptId + "\",\"challenge_id\":\"" + challengeId
                + "\",\"language\":\"JAVA\",\"code\":" + quote(code) + "}";
    }

    private void pinAttemptTo(String profileName) {
        EvaluationProfileEntity profile = evaluationProfileRepository.findByNameAndVersion(profileName, 1).orElseThrow();
        attempt.pinEvaluationProfile(profile.getId());
        attemptRepository.save(attempt);
    }

    private String bodyWithProfile(String attemptId, String challengeId, String code, String profileId) {
        String json = body(attemptId, challengeId, code);
        return json.substring(0, json.length() - 1) + ",\"profile_id\":\"" + profileId + "\"}";
    }

    private Map<String, Double> weightsOf(EngineCorrectionEntity correction) {
        return dimensionRepository.findAllByEngineCorrectionId(correction.getId()).stream()
                .collect(Collectors.toMap(CorrectionDimensionEntity::getDimension, CorrectionDimensionEntity::getWeight));
    }

    private String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }
}
