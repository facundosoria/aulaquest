package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceExceptionHandler;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With {@code app.regrade.enabled=false} the teacher re-correction routes do not exist: they answer 404
 * and no use case is reachable.
 */
@WebMvcTest(value = AttemptRegradeController.class, properties = "app.regrade.enabled=false")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, EvidenceExceptionHandler.class, AttemptRegradeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class AttemptRegradeDisabledTest {

    private static final String PATH = "/api/practical-challenge/assessment/attempts/attempt-1/regrades";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private AttemptRegradeService regrades;
    @MockitoBean
    private AttemptJpaRepository attempts;
    @MockitoBean
    private TeachingMembershipPort memberships;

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

        mvc.perform(get(PATH).headers(headers)).andExpect(status().isNotFound());
    }
}
