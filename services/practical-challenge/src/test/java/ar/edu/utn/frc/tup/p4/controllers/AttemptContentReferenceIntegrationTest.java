package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check that only the creator of a challenge receives the
 * content repository references through the attempt endpoints, and that the
 * attempt detail is restricted to the student who owns it or an assigned
 * teacher of its course: gateway headers, real security chain, real services
 * and real persistence. Every test creates its own data with unique ids.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class AttemptContentReferenceIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    private static final String VERSION_COMMIT_SHA_PREFIX = "b10b";

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String TEMPLATE_MARKER_PATH = "src/main/java/ar/edu/utn/Main.java";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @Test
    void theCreatorReceivesTheReferencesInTheDetail() throws Exception {
        String professor = UUID.randomUUID().toString();
        String attempt = startAttemptOnAChallengeOf(professor);
        asAssignedTeacherOf(professor);

        mockMvc.perform(get(ATTEMPTS + "/" + attempt).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_repository_url").value(
                        "local://" + challengeRepositorySlugOf(attempt)))
                .andExpect(jsonPath("$.challenge_version_commit_sha").value(startsWith(VERSION_COMMIT_SHA_PREFIX)));
    }

    @Test
    void theOwningStudentReceivesNoContentReferencesInTheDetail() throws Exception {
        String attempt = startAttemptOnAChallengeOf(UUID.randomUUID().toString());

        mockMvc.perform(get(ATTEMPTS + "/" + attempt).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_title").value("Add two numbers"))
                .andExpect(jsonPath("$.challenge_repository_url").value(nullValue()))
                .andExpect(jsonPath("$.challenge_version_commit_sha").value(nullValue()));
    }

    @Test
    void anotherProfessorIsDeniedWithAccessDenied() throws Exception {
        String attempt = startAttemptOnAChallengeOf(UUID.randomUUID().toString());

        mockMvc.perform(get(ATTEMPTS + "/" + attempt).headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    void anotherStudentIsDeniedWithAccessDeniedAndAnUnknownAttemptIsNotFound() throws Exception {
        String attempt = startAttemptOnAChallengeOf(UUID.randomUUID().toString());

        mockMvc.perform(get(ATTEMPTS + "/" + attempt).headers(user("10000000-0000-4000-8000-000000000013", "STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        mockMvc.perform(get(ATTEMPTS + "/" + UUID.randomUUID()).headers(user("10000000-0000-4000-8000-000000000013", "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/route-not-found"));
    }

    /**
     * Confirms the professor as an assigned teacher of any cohort, which is the
     * only thing the read policy asks of the course source.
     * @param professor the professor to confirm
     */
    private void asAssignedTeacherOf(String professor) {
        when(teachingMembership.teachingMembershipOf(any(), eq(professor))).thenReturn(
                Optional.of(new TeachingMembershipPort.TeachingMembership("cohort", professor,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private String startAttemptOnAChallengeOf(String professorId) throws Exception {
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
        org.springframework.http.HttpHeaders headers = user(professorId, "PROFESSOR");
        String files = "["
                + "{\"path\":\"README.md\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"pom.xml\",\"content\":\"<project/>\"},"
                + "{\"path\":\"" + TEMPLATE_MARKER_PATH + "\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"tests/grading.yml\",\"content\":\"profile: java21-junit\\n# fixture\"},"
                + "{\"path\":\"tests/src/test/java/ar/edu/utn/hidden/SumaParesTest.java\","
                + "\"content\":\"class SumaParesTest {}\"}]";
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challengeId, headers, files)))
                .andExpect(status().isOk());
        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\""
                        + challengeId + "\",\"student_id\":\"" + STUDENT_ID + "\","
                        + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}"))
                .andExpect(status().isCreated());
        return attemptId;
    }

    private String challengeRepositorySlugOf(String attemptId) {
        return jdbcTemplate.queryForObject(
                "select c.repository_slug from attempts a join practical_challenges c "
                        + "on c.practical_challenge_id = a.practical_challenge_id where a.attempt_id = ?",
                String.class, attemptId);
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
