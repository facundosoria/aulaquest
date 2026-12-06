package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.VerifiedGitHubInstallation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The gateway identity chain of the verification endpoint: it needs a service
 * with the MS role and the verification scope, and neither half is enough.
 */
@WebMvcTest(controllers = GitHubInstallationVerificationController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
class GitHubInstallationVerificationSecurityTest {

    private static final String PATH = "/api/practical-challenge/internal/github/app-installations/42";

    private static final String VERIFY_SCOPE = "practical-challenge.github.installation.verify";

    private static final String ORGANIZATION_ID = "11111111-1111-4111-8111-111111111111";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GitHubInstallationTokenProvider tokenProvider;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter and the method security rule run end to end.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void acceptsAServiceWithTheMsRoleAndTheVerificationScope() throws Exception {
        when(tokenProvider.verifyInstallation(42L))
                .thenReturn(new VerifiedGitHubInstallation(42L, "canonical-organization", "Organization"));

        mockMvc.perform(get(PATH).headers(service("MS," + VERIFY_SCOPE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installation_id").value(42));
    }

    @Test
    void rejectsAServiceWithTheMsRoleButWithoutTheScope() throws Exception {
        mockMvc.perform(get(PATH).headers(service("MS")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAServiceWithTheScopeButWithoutTheMsRole() throws Exception {
        mockMvc.perform(get(PATH).headers(service(VERIFY_SCOPE)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAPersonEvenWhenItClaimsTheMsRoleAndTheScope() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "professor-1");
        headers.add(IdentityHeaders.USER_ROLES, "MS,PROFESSOR");
        headers.add(IdentityHeaders.SERVICE_SCOPES, VERIFY_SCOPE);

        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        mockMvc.perform(get(PATH).headers(headers))
                .andExpect(status().isForbidden());

        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        mockMvc.perform(get(PATH).headers(organization()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(tokenProvider);
    }

    @Test
    void rejectsAPrincipalThatIsNotAServiceOrAUser() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, "attempt-1");
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, "MS," + VERIFY_SCOPE);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);

        mockMvc.perform(get(PATH).headers(headers))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(tokenProvider);
    }

    private static HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "courses-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    private static HttpHeaders organization() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }
}
