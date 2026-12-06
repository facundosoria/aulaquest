package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GatewayAuthenticationFilterTest {

    private final GatewayAuthenticationFilter filter = new GatewayAuthenticationFilter();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesAUserWithGatewayRoles() throws Exception {
        MockHttpServletRequest request = requestWithPrincipal("user");
        request.addHeader("X-User-Id", "2db91e4f-a408-4b4f-85ec-a68804984cad");
        request.addHeader("X-User-Roles", "ADMIN,GESTOR,GESTOR");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("2db91e4f-a408-4b4f-85ec-a68804984cad", authentication.getName());
        assertEquals(Set.of("ROLE_ADMIN", "ROLE_GESTOR"), authorities(authentication));
    }

    @Test
    void authenticatesAServiceWithGatewayScopes() throws Exception {
        MockHttpServletRequest request = requestWithPrincipal("service");
        request.addHeader("X-Service-Id", "reporting-service");
        request.addHeader("X-Service-Scopes", "MS,course.read");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("reporting-service", authentication.getName());
        assertEquals(Set.of("ROLE_MS", "course.read"), authorities(authentication));
    }

    @Test
    void ignoresRequestsWithoutAGatewayIdentity() throws Exception {
        filter.doFilter(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void rejectsIdentityWhenGatewaySecretIsConfiguredAndTokenIsMissing() throws Exception {
        GatewayAuthenticationFilter securedFilter = new GatewayAuthenticationFilter("top-secret-gateway-token");
        MockHttpServletRequest request = requestWithPrincipal("user");
        request.addHeader(IdentityHeaders.USER_ID, "2db91e4f-a408-4b4f-85ec-a68804984cad");
        request.addHeader(IdentityHeaders.USER_ROLES, "ADMIN");

        securedFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void rejectsIdentityWhenGatewaySecretIsConfiguredAndTokenIsInvalid() throws Exception {
        GatewayAuthenticationFilter securedFilter = new GatewayAuthenticationFilter("top-secret-gateway-token");
        MockHttpServletRequest request = requestWithPrincipal("user");
        request.addHeader(IdentityHeaders.USER_ID, "2db91e4f-a408-4b4f-85ec-a68804984cad");
        request.addHeader(IdentityHeaders.USER_ROLES, "ADMIN");
        request.addHeader(IdentityHeaders.GATEWAY_TOKEN, "wrong-token");

        securedFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void authenticatesUserWhenValidGatewayTokenIsProvided() throws Exception {
        GatewayAuthenticationFilter securedFilter = new GatewayAuthenticationFilter("top-secret-gateway-token");
        MockHttpServletRequest request = requestWithPrincipal("user");
        request.addHeader(IdentityHeaders.USER_ID, "2db91e4f-a408-4b4f-85ec-a68804984cad");
        request.addHeader(IdentityHeaders.USER_ROLES, "ADMIN");
        request.addHeader(IdentityHeaders.GATEWAY_TOKEN, "top-secret-gateway-token");

        securedFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("2db91e4f-a408-4b4f-85ec-a68804984cad", authentication.getName());
        assertEquals(Set.of("ROLE_ADMIN"), authorities(authentication));
    }

    @Test
    void authenticatesUserWhenValidGatewaySecretHeaderIsProvided() throws Exception {
        GatewayAuthenticationFilter securedFilter = new GatewayAuthenticationFilter("top-secret-gateway-token");
        MockHttpServletRequest request = requestWithPrincipal("user");
        request.addHeader(IdentityHeaders.USER_ID, "2db91e4f-a408-4b4f-85ec-a68804984cad");
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");
        request.addHeader(IdentityHeaders.GATEWAY_SECRET, "top-secret-gateway-token");

        securedFilter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("2db91e4f-a408-4b4f-85ec-a68804984cad", authentication.getName());
        assertEquals(Set.of("ROLE_STUDENT"), authorities(authentication));
    }

    private MockHttpServletRequest requestWithPrincipal(String principalType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", principalType);
        return request;
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .collect(Collectors.toSet());
    }
}
