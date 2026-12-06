package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Whoever reads {@code /actuator/info} without identity (the platform, an operator) sees whether the T02 teacher
 * membership is on (#385). The test resources replace the main properties, so the exposure is declared here.
 */
@Tag("integration")
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
        "management.endpoints.web.exposure.include=health,info,prometheus",
        "reporting.access.t02-membership-enabled=false"
})
@DisplayName("Integration test of the teacher membership signal in /actuator/info")
class TeacherMembershipInfoEndpointTest {

    /** MockMvc behind the real security chain, so the anonymous access is part of the check. */
    private final MockMvc mockMvc;

    /**
     * Builds MockMvc with the security chain applied.
     * @param webApplicationContext the application context under test
     */
    TeacherMembershipInfoEndpointTest(WebApplicationContext webApplicationContext) {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Without identity the info shows the membership off and fail-closed when the flag is off")
    void info_withoutIdentity_showsTheMembershipSignal() throws Exception {
        // GIVEN / WHEN / THEN
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teacher_membership.enabled").value(false))
                .andExpect(jsonPath("$.teacher_membership.source").value("FAIL_CLOSED"));
    }
}
