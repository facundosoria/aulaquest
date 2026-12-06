package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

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

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract and security of the professor Git eligibility preflight: a trusted
 * MS service gets 204 for a complete identity, 422 for a missing Git account,
 * 503 for a Users outage, 400 for an invalid UUID and 403/401 otherwise.
 */
@WebMvcTest(controllers = ProfessorGitEligibilityController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class})
class ProfessorGitEligibilityControllerTest {

    private static final String PATH = "/api/practical-challenge/internal/professors/";
    private static final String SUFFIX = "/git-authoring-eligibility";
    private static final String PROFESSOR_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProfessorIdentityProvider professorIdentities;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter and the method security rule run end to end.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void acceptsAnMsServiceWhenTheIdentityIsComplete() throws Exception {
        when(professorIdentities.professorIdentityFor(PROFESSOR_ID))
                .thenReturn(new ProfessorIdentity("professor-login", "professor@example.edu"));

        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX).headers(service("MS")))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(professorIdentities).professorIdentityFor(PROFESSOR_ID);
    }

    @Test
    void rejectsAProfessorWithoutTheGitIdentityAsUnprocessable() throws Exception {
        when(professorIdentities.professorIdentityFor(PROFESSOR_ID))
                .thenThrow(mock(ProfessorGitNotConfiguredException.class));

        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX).headers(service("MS")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/professor-git-not-configured"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.detail")
                        .value("The professor has no Git account configured for authoring"));
    }

    @Test
    void reportsAUsersOutageAsServiceUnavailableWithoutLeakingTheCause() throws Exception {
        when(professorIdentities.professorIdentityFor(PROFESSOR_ID))
                .thenThrow(mock(ProfessorIdentityUnavailableException.class));

        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX).headers(service("MS")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/identity-unavailable"))
                .andExpect(jsonPath("$.detail").value("The professor identity could not be resolved"))
                .andExpect(jsonPath("$.params.dependency").value("identity"));
    }

    @Test
    void rejectsAPersonEvenWhenItClaimsTheMsRole() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, PROFESSOR_ID);
        headers.add(IdentityHeaders.USER_ROLES, "MS,PROFESSOR");

        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX).headers(headers))
                .andExpect(status().isForbidden());

        verifyNoInteractions(professorIdentities);
    }

    @Test
    void rejectsAnAnonymousCaller() throws Exception {
        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(professorIdentities);
    }

    @Test
    void rejectsAStudentEvenWhenItClaimsTheMsRole() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, PROFESSOR_ID);
        headers.add(IdentityHeaders.USER_ROLES, "MS,STUDENT");

        mockMvc.perform(get(PATH + PROFESSOR_ID + SUFFIX).headers(headers))
                .andExpect(status().isForbidden());

        verifyNoInteractions(professorIdentities);
    }

    @Test
    void rejectsAnInvalidProfessorUuid() throws Exception {
        mockMvc.perform(get(PATH + "not-a-uuid" + SUFFIX).headers(service("MS")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(professorIdentities);
    }

    private static HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "challenges-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES,
                scopes + ",practical-challenge.git-authoring-eligibility.read");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
