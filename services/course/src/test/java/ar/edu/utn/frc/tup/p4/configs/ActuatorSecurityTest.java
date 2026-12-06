package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Only the probes and the metrics scrape are open on Actuator. The test exposes env and
 * beans on purpose: even when configuration exposes them, nobody can read them, not even
 * an ADMIN coming through the gateway.
 */
@SpringBootTest(properties = "management.endpoints.web.exposure.include=health,info,prometheus,env,beans")
class ActuatorSecurityTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void theProbesAndTheScrapeAnswerWithoutIdentity() throws Exception {
        for (String path : new String[] {"/actuator/health", "/actuator/health/liveness",
                "/actuator/info", "/actuator/prometheus"}) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

    @Test
    void anyOtherEndpointIsDeniedEvenToAnAdmin() throws Exception {
        for (String path : new String[] {"/actuator", "/actuator/env", "/actuator/beans"}) {
            mvc.perform(get(path)).andExpect(status().isForbidden());
            mvc.perform(get(path)
                            .header("X-Principal-Type", "user")
                            .header("X-User-Id", "00000000-0000-4000-8000-0000000000ad")
                            .header("X-User-Roles", "ADMIN"))
                    .andExpect(status().isForbidden());
        }
    }
}
