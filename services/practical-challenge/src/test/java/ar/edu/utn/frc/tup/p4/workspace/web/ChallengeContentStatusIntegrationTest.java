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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the content readiness read: the professor sees what is
 * left to configure and the challenge microservice can gate a publication on
 * it. It runs the real security chain, the real services and the in-memory
 * provider, so it also covers the identity of a service caller.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class ChallengeContentStatusIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void reportsTheMissingPiecesToTheProfessor() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        // The first missing piece is the required production source root, not the Main.java scaffold sample.
        mockMvc.perform(get(statusUrl(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.missing[0]").value("src/main/java/"))
                .andExpect(jsonPath("$.missing[1]").value("pom.xml"))
                .andExpect(jsonPath("$.missing[2]").value("README.md"))
                .andExpect(jsonPath("$.missing[3]").value("tests/grading.yml"))
                .andExpect(jsonPath("$.missing[4]").value("tests/src/test/java/ar/edu/utn/hidden/"));
    }

    @Test
    void reportsCompleteOnceTheProfessorAuthoredEveryPiece() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(sync(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk());

        mockMvc.perform(get(statusUrl(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(true))
                .andExpect(jsonPath("$.missing").isEmpty());
    }

    @Test
    void letsTheChallengeServiceReadTheStatusAndNobodyElseWithoutATeachingRole() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(statusUrl(challengeId)).headers(service("MS,practical-challenge.ping.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false));
        mockMvc.perform(get(statusUrl(challengeId))
                        .headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(statusUrl(challengeId)).headers(user("student-1", "STUDENT")))
                .andExpect(status().isForbidden());
        HttpHeaders anonymous = new HttpHeaders();
        anonymous.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        mockMvc.perform(get(statusUrl(challengeId)).headers(anonymous))
                .andExpect(status().isUnauthorized());
    }

    private String statusUrl(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/content/status";
    }

    private MockHttpServletRequestBuilder sync(String challengeId, HttpHeaders headers) throws Exception {
        String files = "["
                + "{\"path\":\"template/consigna.md\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"template/starter/Main.java\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"template/tests/public/SumaParesTest.java\",\"content\":\"class SumaParesTest {}\"}]";
        return post(CHALLENGES + "/" + challengeId + "/template/sync")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                        mockMvc, CHALLENGES, challengeId, headers, files));
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                        + "\"statement\":\"Read two numbers and print their sum.\","
                        + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                        + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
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
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
