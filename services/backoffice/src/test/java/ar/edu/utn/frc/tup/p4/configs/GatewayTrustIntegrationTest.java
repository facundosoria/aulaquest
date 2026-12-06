package ar.edu.utn.frc.tup.p4.configs;

import testsupport.SecuredTestController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests of the Gateway origin verification (US-03 T5, follow-up
 * to the PR #14 review): with {@code app.security.gateway.shared-secret}
 * configured, valid {@code X-User-Roles} headers must not be enough on
 * their own — the shared secret header has to match too, or the identity
 * is discarded regardless of how well-formed the rest of the headers are.
 */
@Tag("integration")
@SpringBootTest
@Import(SecuredTestController.class)
@TestPropertySource(properties = {
        "app.security.gateway.header-name=X-Gateway-Auth",
        "app.security.gateway.shared-secret=integration-test-secret",
        // Gateway v3 prefixes: the shared test properties do not define them.
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public",
})
class GatewayTrustIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    @DisplayName("Even a well-formed ADMIN identity is discarded without the shared secret header")
    void adminOnly_validRoleButNoSecretHeader_returns401() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A well-formed ADMIN identity is discarded when the shared secret doesn't match")
    void adminOnly_validRoleWithWrongSecret_returns401() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Gateway-Auth", "not-the-secret")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("An ADMIN identity is accepted once the shared secret header matches")
    void adminOnly_validRoleWithCorrectSecret_returns200() throws Exception {
        mockMvc.perform(get(SecuredTestController.ADMIN_ONLY_PATH)
                        .header("X-Gateway-Auth", "integration-test-secret")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", "c0c5941e-b886-5f54-944d-cad965f6909f")
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("The public endpoint stays reachable even with origin verification enabled")
    void ping_withSecretConfiguredButNoHeaders_returns200() throws Exception {
        mockMvc.perform(get("/ping")).andExpect(status().isOk());
    }
}
