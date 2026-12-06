package ar.edu.utn.frc.tup.p4.community.shared.web;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.community.shared.security.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.community.shared.security.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig(classes = {GatewayDiagnosticsSecurityTest.WebConfig.class, SecurityConfig.class,
        GatewayIdentityFilter.class, GatewayDiagnosticsController.class, JwksStatusController.class})
@TestPropertySource(properties = {
        "app.api.public-path=/api/community/public",
        "app.api.private-path=/api/community"})
class GatewayDiagnosticsSecurityTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void whoamiEchoesTheUserAndHidesTheAuthorizationHeader() throws Exception {
        mvc.perform(get("/api/community/whoami")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header("Authorization", "Bearer secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("community-service"))
                .andExpect(jsonPath("$.principal").value("11111111-1111-1111-1111-111111111111"))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_STUDENT"))
                .andExpect(jsonPath("$.receivedHeaders.Authorization").value("[present, not exposed]"));
    }

    @Test
    void swaggerPathsAreAnonymousAndOnlyExistWhenSpringdocIsEnabled() throws Exception {
        // No springdoc in this context, as in prod: past security, the paths are 404, never 401.
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void whoamiWithoutIdentityIs401() throws Exception {
        mvc.perform(get("/api/community/whoami")).andExpect(status().isUnauthorized());
    }

    @Test
    void internalRejectsPeople() throws Exception {
        mvc.perform(get("/api/community/internal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void internalAcceptsServicePrincipals() throws Exception {
        mvc.perform(get("/api/community/internal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value("users-service"))
                .andExpect(jsonPath("$.receivedHeaders.Authorization").doesNotExist());
    }

    @Test
    void jwksStatusRequiresAuthenticationAndReportsTheJob() throws Exception {
        mvc.perform(get("/api/community/jwks-status")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/community/jwks-status")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("never"))
                .andExpect(jsonPath("$.keys").value(0));
    }

    /** Enables MVC and web security, and supplies the job the controller needs. */
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class WebConfig {

        @Bean
        JwksRefreshJob jwksRefreshJob() {
            return new JwksRefreshJob(RestClient.builder(), "http://unused.test/jwks.json");
        }
    }
}
