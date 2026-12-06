package ar.edu.utn.frc.tup.p4.composition.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationOutcome;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationReason;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationReport;
import ar.edu.utn.frc.tup.p4.composition.application.UnpublishedCompositionMigrationService;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import java.util.List;

/** The migration is an ADMIN-only operational command, and its answer is snake_case. */
@WebMvcTest(CompositionMigrationController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class CompositionMigrationControllerTest {

    private static final String PATH = "/api/practical-challenge/composition/migration";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UnpublishedCompositionMigrationService service;

    /** Enables the Boot 4 security web slice, including method authorization. */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "20000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    @Test
    void anEmptyBodyOnlyReportsInsteadOfMovingEveryBranch() throws Exception {
        when(service.migrate(any())).thenReturn(new CompositionMigrationReport(true, List.of()));

        mockMvc.perform(post(PATH).headers(user("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dry_run").value(true));

        verify(service).migrate(new ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationCommand(
                true, null));
    }

    @Test
    void anAdminRunsTheMigrationAndReadsTheOutcomesInSnakeCase() throws Exception {
        when(service.migrate(any())).thenReturn(new CompositionMigrationReport(true, List.of(
                new CompositionMigrationOutcome("challenge-1", CompositionMigrationOutcome.Status.WOULD_MIGRATE,
                        CompositionMigrationReason.MIGRATED, null, "b".repeat(40)))));

        String body = mockMvc.perform(post(PATH).headers(user("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dry_run\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dry_run").value(true))
                .andExpect(jsonPath("$.outcomes[0].challenge_id").value("challenge-1"))
                .andExpect(jsonPath("$.outcomes[0].outcome").value("WOULD_MIGRATE"))
                .andExpect(jsonPath("$.outcomes[0].reason").value("MIGRATED"))
                .andExpect(jsonPath("$.outcomes[0].tests_sha").value("b".repeat(40)))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("challengeId", "dryRun", "testsSha");
        verify(service).migrate(new ar.edu.utn.frc.tup.p4.composition.application.CompositionMigrationCommand(
                true, List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "GESTOR", "MS", "ROLE_ADMIN", ""})
    void refusesEveryIdentityWithoutTheExactAdminRole(String role) throws Exception {
        mockMvc.perform(post(PATH).headers(user(role)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dry_run\": true}"))
                .andExpect(status().isForbidden());
        verify(service, never()).migrate(any());
    }

    @Test
    void refusesAnonymousCallers() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{\"dry_run\": true}"))
                .andExpect(status().is4xxClientError());
        verify(service, never()).migrate(any());
    }
}
