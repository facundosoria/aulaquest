package ar.edu.utn.frc.tup.p4.workspace.web;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the Git workspace web layer: gateway headers, real
 * security chain, real service and real persistence, with the in-memory
 * provider. The course has no organization configured, so the pre-flight
 * check reports the workspace as not configured.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class WorkspaceIntegrationTest {

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    private static final String STATUS = "/api/practical-challenge/workspace/git/status";

    private static final int DEFAULT_VERSIONS_LIMIT = 20;

    private static final int MAX_VERSIONS_LIMIT = 100;

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String OWNER_STUDENT_ID = "1f7c8e2a-9b3d-4a6f-8c1e-2d5f7a9b3c6e";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @Test
    void aRequestWithoutIdentityIsUnauthorized() throws Exception {
        String attempt = UUID.randomUUID().toString();

        mockMvc.perform(post(ATTEMPTS + "/" + attempt + "/workspace/sync")
                        .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(ATTEMPTS + "/" + attempt + "/workspace/files")
                        .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aStudentCannotUseTheWorkspaceOfAnotherStudent() throws Exception {
        String attempt = startAttemptOwnedBy(OWNER_STUDENT_ID);

        mockMvc.perform(sync(attempt, user("10000000-0000-4000-8000-000000000031", "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void aStudentSavesTheirWorkspaceAndReadsTheProjection() throws Exception {
        String attempt = startAttemptOwnedBy(STUDENT_ID);

        mockMvc.perform(sync(attempt, user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").value(matchesPattern("[0-9a-f]{40}")))
                .andExpect(jsonPath("$.branch").value("main"))
                .andExpect(jsonPath("$.timestamp").exists());

        MvcResult projection = mockMvc.perform(get(ATTEMPTS + "/" + attempt + "/workspace/files")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].path").value("template/Main.java"))
                .andExpect(jsonPath("$[0].repositoryUrl").doesNotExist())
                .andExpect(jsonPath("$[0].httpUrl").doesNotExist())
                .andExpect(jsonPath("$[0].id").doesNotExist())
                .andReturn();
        assertThat(projection.getResponse().getContentAsString()).doesNotContain("local://");
    }

    @Test
    void aCourseWithoutOrganizationIsReportedAsNotConfigured() throws Exception {
        String cohort = UUID.randomUUID().toString();
        when(teachingMembership.teachingMembershipOf(cohort, "10000000-0000-4000-8000-000000000032")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(cohort, "10000000-0000-4000-8000-000000000032",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));

        mockMvc.perform(get(STATUS).param("courseId", cohort).headers(user("10000000-0000-4000-8000-000000000032", "PROFESSOR")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/workspace-not-configured"));
    }

    @Test
    void theProfessorAuthoringFlowIsRestrictedToTheCreator() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);

        mockMvc.perform(get(templateFiles(challenge)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].path").value("template/Main.java"));
        mockMvc.perform(get(templateFiles(challenge)).headers(user(UUID.randomUUID().toString(), "PROFESSOR")))
                .andExpect(status().isNotFound());

        mockMvc.perform(post(templateSync(challenge)).headers(user(professor, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateBody(challenge, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").value(matchesPattern("[0-9a-f]{40}")))
                .andExpect(jsonPath("$.branch").value("main"));
        mockMvc.perform(post(templateSync(challenge)).headers(user(UUID.randomUUID().toString(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"template/Main.java\",\"content\":\"class Main {}\"}],"
                                + "\"commit_message\":\"Save content\","
                                + "\"expected_refs\":[{\"ref\":\"refs/heads/main\",\"sha\":\""
                                + "a".repeat(40) + "\"}]}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void theOwnerReadsTheVersionHistoryNewestFirstWithOnlyTheFourFields() throws Exception {
        WorkspaceFixture fixture = attemptFor(UUID.randomUUID().toString(), OWNER_STUDENT_ID);

        MvcResult history = mockMvc.perform(get(versions(fixture.attemptId()))
                        .headers(user(OWNER_STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(DEFAULT_VERSIONS_LIMIT))
                .andExpect(jsonPath("$[0].commit_sha").value("local-commit-000"))
                .andExpect(jsonPath("$[0].message").value("Local commit 0"))
                .andExpect(jsonPath("$[0].author").value("student-local"))
                .andExpect(jsonPath("$[0].committed_at").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$[1].commit_sha").value("local-commit-001"))
                .andExpect(jsonPath("$[0].content").doesNotExist())
                .andExpect(jsonPath("$[0].path").doesNotExist())
                .andExpect(jsonPath("$[0].repositoryUrl").doesNotExist())
                .andExpect(jsonPath("$[0].repositoryId").doesNotExist())
                .andExpect(jsonPath("$[0].id").doesNotExist())
                .andExpect(jsonPath("$[0].branch").doesNotExist())
                .andReturn();
        assertThat(history.getResponse().getContentAsString())
                .doesNotContain("local://")
                .doesNotContain("class Main {}");
    }

    @Test
    void aForeignStudentCannotReadTheVersionHistory() throws Exception {
        WorkspaceFixture fixture = attemptFor(UUID.randomUUID().toString(), OWNER_STUDENT_ID);

        mockMvc.perform(get(versions(fixture.attemptId())).headers(user("10000000-0000-4000-8000-000000000031", "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void theChallengeCreatorReadsTheVersionHistory() throws Exception {
        WorkspaceFixture fixture = attemptFor("10000000-0000-4000-8000-000000000033", OWNER_STUDENT_ID);

        mockMvc.perform(get(versions(fixture.attemptId())).headers(user("10000000-0000-4000-8000-000000000033", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].commit_sha").value("local-commit-000"));
    }

    @Test
    void aForeignProfessorCannotReadTheVersionHistory() throws Exception {
        WorkspaceFixture fixture = attemptFor("10000000-0000-4000-8000-000000000033", OWNER_STUDENT_ID);

        mockMvc.perform(get(versions(fixture.attemptId())).headers(user("10000000-0000-4000-8000-000000000034", "PROFESSOR")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anUnknownAttemptHistoryIsNotFound() throws Exception {
        mockMvc.perform(get(versions(UUID.randomUUID().toString())).headers(user(OWNER_STUDENT_ID, "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void aVersionHistoryWithoutIdentityIsUnauthorized() throws Exception {
        HttpHeaders anonymous = new HttpHeaders();
        anonymous.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        mockMvc.perform(get(versions(UUID.randomUUID().toString())).headers(anonymous))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aSecondSubmissionIsRejected() throws Exception {
        WorkspaceFixture fixture = attemptFor(UUID.randomUUID().toString(), STUDENT_ID);
        mockMvc.perform(post(templateSync(fixture.challengeId())).headers(user(fixture.professorId(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateBody(fixture.challengeId(), fixture.professorId())))
                .andExpect(status().isOk());
        HttpHeaders headers = user(STUDENT_ID, "STUDENT");

        mockMvc.perform(submit(fixture.attemptId(), headers))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commit_sha").value(matchesPattern("[0-9a-f]{40}")))
                .andExpect(jsonPath("$.branch").value("main"))
                .andExpect(jsonPath("$.submission_datetime").exists());

        mockMvc.perform(submit(fixture.attemptId(), headers))
                .andExpect(status().isConflict());
    }

    @Test
    void theVersionHistoryRespectsTheLimitAndTheCap() throws Exception {
        WorkspaceFixture fixture = attemptFor(UUID.randomUUID().toString(), STUDENT_ID);

        mockMvc.perform(get(versions(fixture.attemptId()))
                        .param("limit", "1").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get(versions(fixture.attemptId()))
                        .param("limit", "1000").headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(MAX_VERSIONS_LIMIT));
    }

    @Test
    void theOwnerReadsTheVersionHistoryOfADeliveredAttempt() throws Exception {
        WorkspaceFixture fixture = attemptFor(UUID.randomUUID().toString(), STUDENT_ID);

        mockMvc.perform(post(templateSync(fixture.challengeId()))
                        .headers(user(fixture.professorId(), "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateBody(fixture.challengeId(), fixture.professorId())))
                .andExpect(status().isOk());
        mockMvc.perform(submit(fixture.attemptId(), user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk());

        mockMvc.perform(get(versions(fixture.attemptId())).headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].commit_sha").exists())
                .andExpect(jsonPath("$[0].message").exists())
                .andExpect(jsonPath("$[0].committed_at").exists());
    }

    private String startAttemptOwnedBy(String ownerId) throws Exception {
        String professorId = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professorId);
        syncCompleteTemplate(challengeId, professorId);
        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\""
                                + challengeId + "\",\"student_id\":\"" + ownerId + "\","
                                + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}"))
                .andExpect(status().isCreated());
        return attemptId;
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

    /**
     * Creates a challenge as the given professor and starts an attempt owned by
     * the given student, so a version-history test can address both the attempt
     * and the creator of its challenge.
     * @param professorId the creator of the challenge
     * @param studentId the owner of the attempt
     * @return the ids of the created attempt and challenge
     */
    private WorkspaceFixture attemptFor(String professorId, String studentId) throws Exception {
        String challengeId = createChallengeAs(professorId);
        syncCompleteTemplate(challengeId, professorId);
        String attemptId = UUID.randomUUID().toString();
        mockMvc.perform(post(ATTEMPTS)
                        .headers(service("MS,practical-challenge.attempt.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attempt_id\":\"" + attemptId + "\",\"practical_challenge_id\":\""
                                + challengeId + "\",\"student_id\":\"" + studentId + "\","
                                + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}"))
                .andExpect(status().isCreated());
        return new WorkspaceFixture(attemptId, challengeId, professorId, studentId);
    }

    private String versions(String attemptId) {
        return ATTEMPTS + "/" + attemptId + "/workspace/versions";
    }

    private MockHttpServletRequestBuilder sync(String attemptId, HttpHeaders headers) {
        return post(ATTEMPTS + "/" + attemptId + "/workspace/sync")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body());
    }

    private MockHttpServletRequestBuilder submit(String attemptId, HttpHeaders headers) {
        return post(ATTEMPTS + "/" + attemptId + "/submit")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body());
    }

    private String templateFiles(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/template/files";
    }

    private String templateSync(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/template/sync";
    }

    private String body() {
        return "{\"files\":[{\"path\":\"template/Main.java\",\"content\":\"class Main {}\"}]}";
    }

    /**
     * Complete authoring content: the template save rejects anything that would
     * leave the content incomplete.
     * @return the request body with a complete content
     */
    private String templateBody(String challengeId, String professorId) throws Exception {
        HttpHeaders headers = user(professorId, "PROFESSOR");
        String files = "["
                + "{\"path\":\"template/consigna.md\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"template/starter/Main.java\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"template/tests/public/SumaParesTest.java\",\"content\":\"class SumaParesTest {}\"}]";
        return ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                mockMvc, CHALLENGES, challengeId, headers, files);
    }

    private void syncCompleteTemplate(String challengeId, String professorId) throws Exception {
        mockMvc.perform(post(templateSync(challengeId)).headers(user(professorId, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateBody(challengeId, professorId)))
                .andExpect(status().isOk());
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

    /**
     * Ids of a started attempt and its challenge, with the professor that
     * created the challenge and the student that owns the attempt.
     * @param attemptId the attempt id
     * @param challengeId the challenge id
     * @param professorId the creator of the challenge
     * @param studentId the owner of the attempt
     */
    private record WorkspaceFixture(String attemptId, String challengeId, String professorId, String studentId) {
    }
}
