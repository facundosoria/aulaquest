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
 * End-to-end check of the content-exists backup read: the fallback Motor
 * uses when the {@code PracticalContentPersisted} event is lost. Unlike
 * {@link ChallengeContentStatusIntegrationTest}, only the calling service
 * may reach it, and the response carries no missing-pieces detail. It runs
 * the real security chain, the real services and the in-memory provider, so
 * it also covers the identity of a service caller.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class ChallengeContentExistsIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void reportsContentDoesNotExistYetToTheCallingService() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(existsUrl(challengeId)).headers(service("MS,practical-challenge.ping.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(challengeId))
                .andExpect(jsonPath("$.content_exists").value(false));
    }

    @Test
    void reportsContentExistsOnceEveryPieceWasAuthored() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(sync(challengeId, user(professor, "PROFESSOR")))
                .andExpect(status().isOk());

        mockMvc.perform(get(existsUrl(challengeId)).headers(service("MS,practical-challenge.ping.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_id").value(challengeId))
                .andExpect(jsonPath("$.content_exists").value(true));
    }

    @Test
    void answersNotFoundForAChallengeThatDoesNotExist() throws Exception {
        mockMvc.perform(get(existsUrl(UUID.randomUUID().toString()))
                        .headers(service("MS,practical-challenge.ping.read")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsEveryCallerThatIsNotTheMsService() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(get(existsUrl(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(existsUrl(challengeId)).headers(user("student-1", "STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(existsUrl(challengeId)).headers(service("other.scope")))
                .andExpect(status().isForbidden());
        HttpHeaders anonymous = new HttpHeaders();
        anonymous.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        mockMvc.perform(get(existsUrl(challengeId)).headers(anonymous))
                .andExpect(status().isUnauthorized());
    }

    private String existsUrl(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/content-exists";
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
