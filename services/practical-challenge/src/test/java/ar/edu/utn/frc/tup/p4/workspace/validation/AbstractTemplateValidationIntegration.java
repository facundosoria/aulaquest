package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

/**
 * Shared flow of the end-to-end checks of the validation: the real security chain, the real services and the
 * in-memory Git provider. A professor creates a challenge, saves a template from the web editor and reads what the
 * validation said; the subclasses differ only in the deployment mode of the validation.
 */
abstract class AbstractTemplateValidationIntegration {

    static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String COURSE_ID = "course-1";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected PracticalChallengeJpaRepository challenges;

    String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES).headers(user(professorId)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                        + "\"statement\":\"Read two numbers and print their sum.\","
                        + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                        + "\"language\":\"JAVA\",\"course_id\":\"" + COURSE_ID + "\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    void saveTemplate(String challengeId, String professorId, String extraFile) throws Exception {
        HttpHeaders headers = user(professorId);
        String files = "["
                + "{\"path\":\"template/consigna.md\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"template/starter/Main.java\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"template/tests/public/SumaParesTest.java\",\"content\":\"class SumaParesTest {}\"}"
                + extraFile + "]";
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync").headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(TemplateSyncRequests.body(mockMvc, CHALLENGES, challengeId, headers, files)))
                .andExpect(status().isOk());
    }

    MockHttpServletRequestBuilder validationOf(String challengeId, String professorId) {
        return get(CHALLENGES + "/" + challengeId + "/template/validation").headers(user(professorId));
    }

    MockHttpServletRequestBuilder revalidate(String challengeId, String professorId) {
        return post(CHALLENGES + "/" + challengeId + "/template/validation").headers(user(professorId));
    }

    HttpHeaders user(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    boolean certified(String challengeId) {
        return challenges.findById(challengeId).orElseThrow().getSanitizedTemplateCommitSha() != null;
    }
}
