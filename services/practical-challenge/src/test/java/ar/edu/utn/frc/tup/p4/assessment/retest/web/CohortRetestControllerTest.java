package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.CohortRetestOverviewService;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.CohortRetestRow;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatchPhase;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;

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

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP and gateway identity around the retest overview of a cohort: the wire is snake_case and a cohort the caller
 * cannot reach answers 404.
 */
@WebMvcTest(value = CohortRetestController.class, properties = "app.regrade.enabled=true")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, ChallengeRetestExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfig.class, GatewayIdentityFilter.class})
class CohortRetestControllerTest {

    private static final String URL = "/api/practical-challenge/assessment/cohorts/cohort-1/retest-overview";
    private static final UUID BATCH = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private CohortRetestOverviewService overview;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void theOverviewIsAnsweredWithSnakeCaseNamesWithAndWithoutAnOpenBatch() throws Exception {
        when(overview.overview("cohort-1", "professor-1")).thenReturn(List.of(
                new CohortRetestRow("c1", 2, 4, BATCH, RetestBatchPhase.AWAITING_AI, 3, 10),
                new CohortRetestRow("c2", null, 0, null, null, 0, 0)));

        mvc.perform(get(URL).headers(identity())).andExpect(status().isOk())
                .andExpect(jsonPath("$.challenges[0].challenge_id").value("c1"))
                .andExpect(jsonPath("$.challenges[0].published_revision").value(2))
                .andExpect(jsonPath("$.challenges[0].outdated").value(4))
                .andExpect(jsonPath("$.challenges[0].open_batch_id").value(BATCH.toString()))
                .andExpect(jsonPath("$.challenges[0].open_batch_phase").value("AWAITING_AI"))
                .andExpect(jsonPath("$.challenges[0].done").value(3))
                .andExpect(jsonPath("$.challenges[0].total").value(10))
                .andExpect(jsonPath("$.challenges[1].open_batch_id").value(nullValue()))
                .andExpect(jsonPath("$.challenges[1].open_batch_phase").value(nullValue()))
                .andExpect(jsonPath("$.challenges[1].published_revision").value(nullValue()));
    }

    @Test
    void aCohortTheCallerCannotReachIsA404() throws Exception {
        when(overview.overview("cohort-1", "professor-1")).thenThrow(new ResourceNotFoundException());

        mvc.perform(get(URL).headers(identity())).andExpect(status().isNotFound());
    }

    private static HttpHeaders identity() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
