package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialConfiguration;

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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without the configured canonical external origin the creation fails safely
 * and leaves no bootstrap behind. Host and forwarded-host headers cannot stand
 * in for the missing configuration.
 */
@WebMvcTest(controllers = TeacherGitAuthorizationController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, TeacherGitCredentialConfiguration.class})
@TestPropertySource(properties = "app.teacher-git.base-url=")
class TeacherGitMissingBaseUrlControllerTest {

    private static final String AUTHORIZATIONS =
            "/api/practical-challenge/challenges/challenge-1/git-local/authorizations";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeacherGitCredentialService service;

    @MockitoBean
    private TeacherGitCloneCommandFactory commandFactory;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void createFailsWithoutPersistingABootstrapAndIgnoresForwardedHosts() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .header(HttpHeaders.HOST, "attacker.example")
                        .header("X-Forwarded-Host", "attacker.example")
                        .header("X-Forwarded-Proto", "https")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teacher-git-base-url-not-configured"));

        verifyNoInteractions(service, commandFactory);
    }

    private static HttpHeaders professor() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "professor-1");
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
