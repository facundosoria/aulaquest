package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With {@code app.regrade.enabled=false} the retest routes do not exist: they answer 404 and no use case is
 * reachable.
 */
@WebMvcTest(value = ChallengeRetestController.class, properties = "app.regrade.enabled=false")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, ChallengeRetestExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class})
class ChallengeRetestDisabledTest {

    private static final String BASE = "/api/practical-challenge/assessment/challenges/challenge-1";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private ChallengeRetestService retests;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void theRoutesAnswerNotFoundWhileTheFlagIsOff() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.set(IdentityHeaders.USER_ID, "professor-1");
        headers.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.set(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");

        mvc.perform(get(BASE + "/retest-candidates").headers(headers)).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/retest-batches").headers(headers)).andExpect(status().isNotFound());

        verifyNoInteractions(retests);
    }
}
