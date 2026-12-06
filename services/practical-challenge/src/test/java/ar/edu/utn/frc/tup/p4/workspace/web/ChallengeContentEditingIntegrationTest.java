package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the authoring round trip: the creator loads the current
 * content of a challenge for editing, saves a modification and reads it back,
 * while the student projection keeps the tests out. It runs the real security
 * chain, the real services and the in-memory provider, whose projection now
 * mirrors the real adapter.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class ChallengeContentEditingIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final Set<String> AUTHORIZED_PERMISSIONS = Set.of(
            "practical-challenge.attempt.read",
            "practical-challenge.my-workspace.read",
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.challenge-authoring.read");

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String ATTEMPTS = "/api/practical-challenge/attempts";

    private static final String COURSE_ID = "course-1";

    private static final String STATEMENT_PATH = "template/consigna.md";

    private static final String STARTER_PATH = "template/starter/Main.java";

    private static final String PUBLIC_CASE_PATH = "template/tests/public/SumaParesTest.java";

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String RESERVED_CASE_PATH = "template/tests/private/ReservedTest.java";

    private static final String RESERVED_MARKER = "reserved-case-marker";

    /**
     * The reserved case is a valid authored case whose expected output carries
     * the marker, so the publish derives the runnable suite from it.
     */
    private static final String RESERVED_CASE_CONTENT =
            "class ReservedTest { /* " + RESERVED_MARKER + " */ }";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsAuthoringAndAttemptReadPermissions() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            return new PermissionSnapshot(principalId, ORGANIZATION_ID, 1, AUTHORIZED_PERMISSIONS);
        });
    }

    @Test
    void theCreatorLoadsTheWholeContentForEditing() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(save(challengeId, professor, "# text written in the editor", "class Main {}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(STATEMENT_PATH)))
                .andExpect(content().string(containsString("Read two numbers and print their sum.")))
                .andExpect(content().string(not(containsString("# text written in the editor"))))
                .andExpect(content().string(containsString(STARTER_PATH)))
                .andExpect(content().string(containsString(PUBLIC_CASE_PATH)))
                .andExpect(content().string(containsString(RESERVED_CASE_PATH)));
    }

    @Test
    void anEditIsSavedAndTheNextLoadShowsIt() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);

        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class First {}"))
                .andExpect(status().isOk());
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Edited {}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class Edited {}")))
                .andExpect(content().string(not(containsString("class First {}"))));
    }

    @Test
    void theStudentProjectionKeepsTheTestsOutOfTheEditor() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Main {}"))
                .andExpect(status().isOk());

        String attemptId = openAttemptAs(professor, challengeId);

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/files")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(STATEMENT_PATH)))
                .andExpect(content().string(containsString(STARTER_PATH)))
                .andExpect(content().string(not(containsString(PUBLIC_CASE_PATH))))
                .andExpect(content().string(not(containsString(RESERVED_MARKER))));
    }

    @Test
    void editingTheStatementReDerivesTheConsignaFileAndKeepsTheContent() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# text written in the editor", "class Main {}"))
                .andExpect(status().isOk());

        mockMvc.perform(editStatement(challengeId, professor, "# Edited statement"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statement").value("# Edited statement"));

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("# Edited statement")))
                .andExpect(content().string(not(containsString("# text written in the editor"))))
                .andExpect(content().string(containsString(STARTER_PATH)))
                .andExpect(content().string(containsString(PUBLIC_CASE_PATH)));
    }

    @Test
    void editingTheStatementKeepsThePreviousAttemptAvailable() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Main {}"))
                .andExpect(status().isOk());
        String attemptId = openAttemptAs(professor, challengeId);

        mockMvc.perform(editStatement(challengeId, professor, "# Edited statement"))
                .andExpect(status().isOk());

        mockMvc.perform(get(ATTEMPTS + "/" + attemptId + "/workspace/files")
                        .headers(user(STUDENT_ID, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(STATEMENT_PATH)))
                .andExpect(content().string(containsString(STARTER_PATH)));
    }

    @Test
    void aStatementEditCertifiesTheNewMainForANewAttempt() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Main {}"))
                .andExpect(status().isOk());

        mockMvc.perform(editStatement(challengeId, professor, "# Edited statement"))
                .andExpect(status().isOk());

        openAttemptAs(professor, challengeId);
    }

    @Test
    void removingACaseDeletesItFromTheTemplateAndKeepsTheRest() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Main {}"))
                .andExpect(status().isOk());

        org.springframework.http.HttpHeaders headers = user(professor, "PROFESSOR");
        String files = "["
                + "{\"path\":\"" + STARTER_PATH + "\",\"content\":\"class Main {}\"},"
                + "{\"path\":\"" + PUBLIC_CASE_PATH + "\",\"content\":\"class SumaParesTest {}\"}]";
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challengeId, headers, files,
                                "[\"" + RESERVED_CASE_PATH + "\"]")))
                .andExpect(status().isOk());

        mockMvc.perform(get(templateFiles(challengeId)).headers(user(professor, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(RESERVED_CASE_PATH))))
                .andExpect(content().string(containsString(PUBLIC_CASE_PATH)))
                .andExpect(content().string(containsString(STARTER_PATH)));
    }

    @Test
    void removingTheOnlyPublicCaseIsRejectedAsIncomplete() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "# Add two numbers", "class Main {}"))
                .andExpect(status().isOk());

        org.springframework.http.HttpHeaders headers = user(professor, "PROFESSOR");
        String files = "[" + "{\"path\":\"" + STARTER_PATH + "\",\"content\":\"class Main {}\"}]";
        mockMvc.perform(post(CHALLENGES + "/" + challengeId + "/template/sync")
                        .headers(headers)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                                mockMvc, CHALLENGES, challengeId, headers, files,
                                "[\"" + PUBLIC_CASE_PATH + "\"]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/incomplete-challenge-content"))
                .andExpect(jsonPath("$.message").value(containsString("template/tests/public")))
                .andExpect(jsonPath("$.detail").value(containsString("template/tests/public")));
    }

    private String templateFiles(String challengeId) {
        return CHALLENGES + "/" + challengeId + "/template/files";
    }

    private MockHttpServletRequestBuilder editStatement(String challengeId,
            String professor, String statement) throws Exception {
        org.springframework.http.HttpHeaders headers = user(professor, "PROFESSOR");
        String mainSha = mockMvc.perform(get(templateFiles(challengeId)).headers(headers))
                .andReturn().getResponse().getHeader("X-Template-Main-Sha");
        return patch(CHALLENGES + "/" + challengeId)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"statement\":\"" + statement + "\",\"expected_main_sha\":\""
                        + mainSha + "\"}");
    }

    private MockHttpServletRequestBuilder save(String challengeId,
            String professor, String statement, String starter) throws Exception {
        org.springframework.http.HttpHeaders headers = user(professor, "PROFESSOR");
        String files = "["
                + "{\"path\":\"" + STATEMENT_PATH + "\",\"content\":\"" + statement + "\"},"
                + "{\"path\":\"" + STARTER_PATH + "\",\"content\":\"" + starter + "\"},"
                + "{\"path\":\"" + PUBLIC_CASE_PATH + "\",\"content\":\"class SumaParesTest {}\"},"
                + "{\"path\":\"" + RESERVED_CASE_PATH + "\",\"content\":\"" + RESERVED_CASE_CONTENT + "\"}]";
        return post(CHALLENGES + "/" + challengeId + "/template/sync")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests.body(
                        mockMvc, CHALLENGES, challengeId, headers, files));
    }

    private String openAttemptAs(String professor, String challengeId) throws Exception {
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
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-service");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        return headers;
    }
}
