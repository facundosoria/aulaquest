package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.SumSuite;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The synchronous engine end to end with no external system: the Git provider is
 * the in-memory one and the sandbox mode is {@code local}, so the real runner
 * compiles and runs the solution in the JVM. It walks the real endpoints with the
 * identity carried in the gateway headers: a professor creates the challenge and
 * authors its secret tests, the attempts service starts the attempt, the student
 * submits a solution and the correction is read back. Nothing is mocked.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.engine.sandbox.mode=local"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class EngineEndToEndInMemoryTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String COURSE_ID = "course-1";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String CORRECT_SOLUTION = """
            import java.util.Scanner;

            public class Main {
                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    System.out.println(scanner.nextInt() + scanner.nextInt());
                }
            }
            """;

    private static final String WRONG_SOLUTION = """
            import java.util.Scanner;

            public class Main {
                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    System.out.println(scanner.nextInt() * scanner.nextInt());
                }
            }
            """;

    private static final String BROKEN_SOLUTION = """
            public class Main {
                public static void main(String[] args) {
                    int total = "not a number";
                    System.out.println(total)
                }
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EngineProfileSeeder seeder;

    @BeforeEach
    void seedsTheEvaluationProfiles() {
        seeder.seed();
    }

    @Test
    void aCorrectSolutionIsCompletedAndPassedWithHighQuality() throws Exception {
        String attemptId = startAttemptOnAChallengeWithTests();

        submit(attemptId, CORRECT_SOLUTION).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        JsonNode correction = readCorrection(attemptId);
        assertEquals("COMPLETED", correction.get("status").asString());
        assertEquals("PASSED", correction.get("verdict").asString());
        assertTrue(correction.get("quality").decimalValue().doubleValue() >= 80.0,
                "quality should be high but was " + correction.get("quality"));
        assertEquals(100.0, dimensionScore(correction, "CORRECTNESS"), 0.001);
        assertTrue(correction.get("reason").isNull());
    }

    @Test
    void aSolutionThatCompilesButPrintsTheWrongOutputIsCompletedAndNotPassed() throws Exception {
        String attemptId = startAttemptOnAChallengeWithTests();

        submit(attemptId, WRONG_SOLUTION).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        JsonNode correction = readCorrection(attemptId);
        assertEquals("COMPLETED", correction.get("status").asString());
        assertEquals("NOT_PASSED", correction.get("verdict").asString());
        assertTrue(dimensionScore(correction, "CORRECTNESS") < 50.0,
                "correctness should be low but was " + dimensionScore(correction, "CORRECTNESS"));
        assertTrue(correction.get("quality").decimalValue().doubleValue() < 80.0);
    }

    @Test
    void aSolutionThatDoesNotCompileIsNoCompileWithTheCompilerMessageInTheFeedback() throws Exception {
        String attemptId = startAttemptOnAChallengeWithTests();

        submit(attemptId, BROKEN_SOLUTION).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_COMPILE"));

        mockMvc.perform(get(correctionPath(attemptId)).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId))
                .andExpect(jsonPath("$.status").value("NO_COMPILE"))
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.feedback", hasSize(org.hamcrest.Matchers.greaterThan(0))))
                .andExpect(jsonPath("$.feedback").value(hasItem(containsString("Main.java"))));
    }

    /**
     * Creates the challenge as a professor, authors its secret tests and the starter
     * template, and starts the attempt of the student as another microservice would.
     * @return the id of the started attempt
     */
    private String startAttemptOnAChallengeWithTests() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateBody(challengeId, professor)))
                .andExpect(status().isOk());

        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\"" + challengeId
                                + "\",\"student_id\":\"" + STUDENT + "\","
                                + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}"))
                .andExpect(status().isCreated());
        return attemptId;
    }

    /**
     * The canonical Maven template the professor authors: the student project
     * lives at the repository root and the private evaluation suite on the
     * {@code tests} branch, under the {@code tests/} wrapper the sandbox
     * overlays. That is exactly the branch the in-memory provider now serves
     * when {@code WorkspaceService} reads the private tests, so the suite is
     * never relocated onto the main branch. The seeded {@code template/Main.java}
     * is deleted so the frozen tree the compiler reads carries a single
     * {@code Main} instead of two.
     */
    private String templateBody(String challengeId, String professorId) throws Exception {
        org.springframework.http.HttpHeaders headers = user(professorId, "PROFESSOR");
        String files = JSON.writeValueAsString(List.of(
                Map.of("path", "README.md", "content", "# Add two numbers"),
                Map.of("path", "pom.xml", "content", "<project/>"),
                Map.of("path", "src/main/java/ar/edu/utn/Main.java",
                        "content", "public class Main { public static void main(String[] args) { } }"),
                Map.of("path", "tests/grading.yml", "content", "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n"),
                Map.of("path", "tests/src/test/java/ar/edu/utn/hidden/SumTest.java",
                        "content", SumSuite.SOURCE)));
        return ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                mockMvc, CHALLENGES, challengeId, headers, files, "[\"template/Main.java\"]");
    }
    private ResultActions submit(String attemptId, String solution) throws Exception {
        return mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/submit")
                .headers(user(STUDENT, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(java.util.Map.of("files",
                        java.util.List.of(java.util.Map.of("path", "src/main/java/ar/edu/utn/Main.java",
                                "content", solution))))));
    }

    private JsonNode readCorrection(String attemptId) throws Exception {
        String body = mockMvc.perform(get(correctionPath(attemptId)).headers(user(STUDENT, "STUDENT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body);
    }

    private double dimensionScore(JsonNode correction, String dimension) {
        for (JsonNode candidate : correction.get("dimensions")) {
            if (dimension.equals(candidate.get("dimension").asString())) {
                return candidate.get("sub_score").asDouble();
            }
        }
        throw new AssertionError("The correction has no " + dimension + " dimension: " + correction);
    }

    private String correctionPath(String attemptId) {
        return ATTEMPTS + "/" + attemptId + "/correction";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private HttpHeaders service() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.attempt.write");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
