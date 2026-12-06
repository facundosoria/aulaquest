package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@SpringJUnitWebConfig(classes = {GatewayIdentityFilterTest.WebConfig.class, GatewayIdentityFilterTest.Probe.class,
        SecurityConfig.class, GatewayIdentityFilter.class})
@TestPropertySource(properties = "app.api.public-path=/api/community/public")
class GatewayIdentityFilterTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** Enables MVC and web security for the slice. */
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class WebConfig {
    }

    @Test
    void userRolesBecomeRoleAuthorities() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT,ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("11111111-1111-1111-1111-111111111111:ROLE_ADMIN,ROLE_STUDENT"));
    }

    @Test
    void serviceScopesMapMsToRoleAndKeepScopesBare() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS, x.y"))
                .andExpect(status().isOk())
                .andExpect(content().string("users-service:ROLE_MS,x.y"));
    }

    @Test
    void missingPrincipalTypeOnPrivateRouteIsProblemJson401() throws Exception {
        mvc.perform(get("/api/community/probe"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.valueOf("application/problem+json")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("not-authenticated")));
    }

    @Test
    void publicRouteDoesNotNeedIdentity() throws Exception {
        mvc.perform(get("/api/community/public/probe"))
                .andExpect(status().isOk())
                .andExpect(content().string("anonymous"));
    }

    @Test
    void userWithoutRolesHeaderHasNoAuthorities() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "22222222-2222-2222-2222-222222222222"))
                .andExpect(status().isOk())
                .andExpect(content().string("22222222-2222-2222-2222-222222222222:"));
    }

    @Test
    void missingAuthorityOnPrivateRouteIsProblemJson403() throws Exception {
        mvc.perform(get("/api/community/admin")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "22222222-2222-2222-2222-222222222222")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.valueOf("application/problem+json")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("access-denied")));
    }

    @Test
    void userWithBlankUserIdIsNotAuthenticated() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, " ")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void serviceWithoutServiceIdIsNotAuthenticated() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void problemJsonEscapesTheRequestUri() throws Exception {
        mvc.perform(get("/api/community/probe").with(r -> {
                    r.setRequestURI("/api/community/a\"b");
                    return r;
                }))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/community/a\\\"b")));
    }

    @Test
    void personPrincipalIsAGatewayPrincipalWithIdAndRoles() throws Exception {
        mvc.perform(get("/api/community/principal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT,ADMIN"))
                .andExpect(status().isOk())
                .andExpect(content().string("person:11111111-1111-1111-1111-111111111111:ADMIN,STUDENT"));
    }

    @Test
    void personPrincipalCarriesGatewayOrganization() throws Exception {
        mvc.perform(get("/api/community/organization")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.ORGANIZATION_ID, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"))
                .andExpect(status().isOk())
                .andExpect(content().string("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"));
    }

    @Test
    void servicePrincipalDoesNotAcceptPersonOrganizationHeader() throws Exception {
        mvc.perform(get("/api/community/organization")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .header(IdentityHeaders.ORGANIZATION_ID, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"))
                .andExpect(status().isOk())
                .andExpect(content().string("null"));
    }

    @Test
    void malformedPersonOrganizationIdIsNotAuthenticated() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "11111111-1111-1111-1111-111111111111")
                        .header(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void servicePrincipalIsAGatewayPrincipalWithServiceId() throws Exception {
        mvc.perform(get("/api/community/principal")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,x.y"))
                .andExpect(status().isOk())
                .andExpect(content().string("service:users-service:MS,x.y"));
    }

    @Test
    void userIdThatIsNotAUuidIsNotAuthenticated() throws Exception {
        mvc.perform(get("/api/community/probe")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "42")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isUnauthorized());
    }

    /** Minimal controller echoing the principal and its sorted authorities. */
    @RestController
    static class Probe {

        @GetMapping({"/api/community/probe", "/api/community/public/probe"})
        String probe(final Authentication auth) {
            if (auth == null) {
                return "anonymous";
            }
            return auth.getName() + ":" + auth.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toCollection(TreeSet::new))
                    .stream().collect(Collectors.joining(","));
        }

        @GetMapping("/api/community/principal")
        String principal(@AuthenticationPrincipal final GatewayPrincipal principal) {
            final TreeSet<String> names = new TreeSet<>(principal.isPerson() ? principal.roles() : principal.scopes());
            return (principal.isPerson() ? "person:" + principal.userId() : "service:" + principal.serviceId())
                    + ":" + String.join(",", names);
        }

        @GetMapping("/api/community/organization")
        String organization(@AuthenticationPrincipal final GatewayPrincipal principal) {
            return String.valueOf(principal.organizationId());
        }

        @GetMapping("/api/community/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "admin";
        }
    }
}
