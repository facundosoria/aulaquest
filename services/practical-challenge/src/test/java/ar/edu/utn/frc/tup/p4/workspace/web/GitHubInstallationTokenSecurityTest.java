package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.application.RepositoryReadTokenService;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The gateway header chain of the read-only token handoff: only a service
 * holding the MS role mints a token, and the endpoint rejects a person, a
 * service without the role and an anonymous caller.
 */
@WebMvcTest(controllers = GitHubInstallationTokenController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
class GitHubInstallationTokenSecurityTest {

    private static final String PATH = "/api/practical-challenge/workspace/github/installation-tokens";

    private static final String BODY = "{\"repository\":\"2026-P4-BE/tpi-practical-challenge\"}";

    private static final String MINT_SCOPE = "practical-challenge.workspace.read-token";

    private static final String ORGANIZATION_ID = "11111111-1111-4111-8111-111111111111";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RepositoryReadTokenService readTokenService;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter runs and the MS gate is exercised end to end.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void allowsMintOnlyForAServiceHoldingTheMsRoleAndTheMintScope() throws Exception {
        when(readTokenService.mint("2026-P4-BE/tpi-practical-challenge"))
                .thenReturn(new GitHubInstallationTokenProvider.ScopedToken("ghs-token",
                        Instant.parse("2026-10-24T12:00:00Z")));

        mockMvc.perform(post(PATH).headers(service("MS," + MINT_SCOPE))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("ghs-token"))
                .andExpect(jsonPath("$.expires_at").value("2026-10-24T12:00:00Z"));
    }

    @Test
    void rejectsAServiceWithoutTheMsRole() throws Exception {
        mockMvc.perform(post(PATH).headers(service(MINT_SCOPE))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsTheSandboxPingScopeBecauseItIsNotAnInstallationTokenGrant() throws Exception {
        mockMvc.perform(post(PATH).headers(service("MS,practical-challenge.ping.read"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAPersonEvenHoldingProfessor() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "professor-1");
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);

        mockMvc.perform(post(PATH).headers(headers)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        mockMvc.perform(post(PATH).headers(organization())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "sandbox-service");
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
