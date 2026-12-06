package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verifies the one-use exchange exception does not open other private routes. */
@WebMvcTest(controllers = TeacherGitSecurityBoundaryTest.ExchangeProbe.class,
        properties = "app.api.private-path=/private-test")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class,
        TeacherGitSecurityBoundaryTest.ExchangeProbe.class})
class TeacherGitSecurityBoundaryTest {

    private static final String EXCHANGE = "/private-test/git-local/bootstrap/exchange";

    @Autowired
    private MockMvc mvc;

    @TestConfiguration
    @EnableWebSecurity
    static class SecuritySlice {
    }

    @RestController
    static class ExchangeProbe {
        @PostMapping("${app.api.private-path}/git-local/bootstrap/exchange")
        void exchange() {
            // The real controller validates the bootstrap; this probe isolates chain routing.
        }
    }

    @Test
    void desktopExchangeCanReachTheBootstrapVerifierWithoutGatewayUserIdentity() throws Exception {
        mvc.perform(post(EXCHANGE)).andExpect(status().isOk());
    }

    @Test
    void exceptionIsLimitedToTheExactMethodAndConfiguredPath() throws Exception {
        mvc.perform(get(EXCHANGE)).andExpect(status().isUnauthorized());
        mvc.perform(post(EXCHANGE + "/extra")).andExpect(status().isUnauthorized());
        mvc.perform(post("/private-test/challenges/challenge/git-local/authorizations"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/practical-challenge/git-local/bootstrap/exchange"))
                .andExpect(status().isUnauthorized());
    }
}
