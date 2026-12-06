package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression check of the bug a PR #49 reviewer reproduced against a live
 * backend: {@code POST /attempts/{id}/submit} answering 500 with a
 * {@code LazyInitializationException} because {@link
 * ar.edu.utn.frc.tup.p4.services.AttemptExecutionService#execute} used to
 * resolve {@code practicalChallenge -> challengeType -> profile -> language}
 * through plain lazy navigation on an attempt read via {@code findById},
 * after {@link ar.edu.utn.frc.tup.p4.services.SubmitService} had already
 * frozen the attempt in its own, separate, already-committed transaction.
 *
 * <p>Deliberately NOT {@code @Transactional}, and deliberately setting
 * {@code spring.jpa.open-in-view=false} (the {@code dev} profile's setting,
 * see {@code application-dev.properties}): both are required to reproduce the
 * bug. {@link ar.edu.utn.frc.tup.p4.controllers.EngineEvaluationIntegrationTest}
 * and {@code WorkspaceIntegrationTest#aSecondSubmissionIsRejected} already
 * exercise {@code /submit} against a real, unmocked {@code
 * AttemptJpaRepository}, but under a test-level transaction (or the test
 * profile's default {@code open-in-view=true}) that keeps the Hibernate
 * session open across the whole request — masking exactly this bug, the same
 * way it went unnoticed until a real deployment hit it. This test uses the
 * full web layer through a real HTTP-shaped {@code MockMvc} call with no
 * enclosing transaction, so the attempt is read back the same way production
 * does: through a short-lived, already-closed repository transaction.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class SubmitEvaluationContextIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void submitResolvesTheEvaluationContextWithoutASessionAndDoesNotOrphanTheAttempt() throws Exception {
        String professorId = UUID.randomUUID().toString();
        String studentId = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professorId);
        syncTheTemplate(challengeId, professorId);
        String attemptId = startAttemptFor(challengeId, studentId);

        mockMvc.perform(post(ATTEMPTS + "/" + attemptId + "/submit")
                        .headers(user(studentId, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId))
                .andExpect(jsonPath("$.status").exists())
                .andExpect(jsonPath("$.commit_sha").exists())
                .andExpect(jsonPath("$.submission_datetime").exists());
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                        + "\"statement\":\"Read two numbers and print their sum.\","
                        + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                        + "\"language\":\"JAVA\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private void syncTheTemplate(String challengeId, String professorId) throws Exception {
        HttpHeaders headers = user(professorId, "PROFESSOR");
        String files = "["
                + "{\"path\":\"template/consigna.md\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"template/starter/Main.java\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"template/tests/public/SumaParesTest.java\",\"content\":\"class SumaParesTest {}\"}]";
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challengeId, headers, files)))
                .andExpect(status().isOk());
    }

    private String startAttemptFor(String challengeId, String studentId) throws Exception {
        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\""
                        + challengeId + "\",\"student_id\":\"" + studentId + "\","
                        + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}"))
                .andExpect(status().isCreated());
        return attemptId;
    }

    private String body() {
        return "{\"files\":[{\"path\":\"template/Main.java\",\"content\":\"class Main {}\"}]}";
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
