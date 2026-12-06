package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end check of the template snapshot endpoint through the real security
 * chain, the real services and the in-memory provider.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.toolchain.java.frontend.angular.base-template-repository=https://git.test/org/base-template-java-angular",
        "app.toolchain.java.frontend.angular.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class TemplateSnapshotIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final UUID STUDENT_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    private static final Set<String> PROFESSOR_PERMISSIONS = Set.of(
            "practical-challenge.challenge-authoring.read");

    private static final String URL =
            "/api/practical-challenge/challenge-types/ALGORITHMS_WITH_AUTOMATIC_TESTS/template-snapshot";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsTemplateSnapshotReadPermission() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> {
            UUID principalId = invocation.getArgument(0);
            Set<String> permissions = STUDENT_ID.equals(principalId) ? Set.of() : PROFESSOR_PERMISSIONS;
            return new PermissionSnapshot(principalId, ORGANIZATION_ID, 1, permissions);
        });
    }

    @Test
    void aProfessorReadsTheSnapshotInSnakeCase() throws Exception {
        mockMvc.perform(get(URL).headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_id").value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
                .andExpect(jsonPath("$.base_repository").value("https://git.test/org/base-template"))
                .andExpect(jsonPath("$.tree_sha").isNotEmpty())
                .andExpect(jsonPath("$.files[0].path").value("template/Main.java"))
                .andExpect(jsonPath("$.files[0].content").value("class Main {}"))
                .andExpect(jsonPath("$.snapshotId").doesNotExist());
    }

    @Test
    void explicitNoneKeepsTheLegacyJavaTemplate() throws Exception {
        mockMvc.perform(get(URL).param("frontend_kind", "none")
                        .headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base_repository").value("https://git.test/org/base-template"));
    }

    @Test
    void anAngularSelectionReadsTheCompositeBaseRepository() throws Exception {
        mockMvc.perform(get(URL).param("frontend_kind", "angular")
                        .headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.base_repository")
                        .value("https://git.test/org/base-template-java-angular"))
                .andExpect(jsonPath("$.snapshot_id")
                        .value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
    }

    @Test
    void anUnknownFrontendKindIsRejected() throws Exception {
        mockMvc.perform(get(URL).param("frontend_kind", "unknown")
                        .headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/frontend-kind-unknown"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("FRONTEND_KIND_UNKNOWN"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Unknown frontend_kind: unknown"))
                .andExpect(jsonPath("$.instance").value(URL));
    }

    @Test
    void theMotorServiceMayReadItTooWithItsExplicitOrganization() throws Exception {
        mockMvc.perform(get(URL).param("organization_id", ORGANIZATION_ID.toString())
                        .headers(service("practical-challenge.challenge-authoring.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_id").value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
    }

    @Test
    void aMotorServiceWithoutItsOrganizationIsNotFound() throws Exception {
        mockMvc.perform(get(URL).headers(service("practical-challenge.challenge-authoring.read")))
                .andExpect(status().isNotFound());
    }

    @Test
    void aSecondReadAnswersTheSameSnapshot() throws Exception {
        mockMvc.perform(get(URL).headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR"))).andExpect(status().isOk());

        mockMvc.perform(get(URL).headers(user("20000000-0000-4000-8000-000000000004", "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot_id").value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
    }

    @Test
    void aStudentIsForbiddenAndAnAnonymousCallerIsUnauthenticated() throws Exception {
        mockMvc.perform(get(URL).headers(user(STUDENT_ID.toString(), "STUDENT"))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL).headers(service("other.scope"))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownTypeIsAProblemNotFound() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/challenge-types/NOPE/template-snapshot")
                        .headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/template-snapshot-not-found"));
    }

    @Test
    void aTypeSolvedInTheBrowserHasNoTemplateRepository() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/challenge-types/CODE_COMPLETION/template-snapshot")
                        .headers(user("20000000-0000-4000-8000-000000000003", "PROFESSOR")))
                .andExpect(status().isNotFound());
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
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS," + scopes);
        return headers;
    }
}
