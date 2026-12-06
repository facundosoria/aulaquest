package com.utn.tpi.roadmap.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pruebas de las identidades que propaga el Gateway. */
class GatewayHeadersFilterTest {

    /** Filtro bajo prueba. */
    private final GatewayHeadersFilter filter = new GatewayHeadersFilter();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void acceptsUserWithRoles() throws Exception {
        UUID userId = UUID.randomUUID();
        MockHttpServletRequest request = request("user");
        request.addHeader("X-User-Id", userId.toString());
        request.addHeader("X-User-Roles", "ADMIN, ESTUDIANTE");

        Authentication authentication = authenticate(request);

        assertEquals(userId, authentication.getPrincipal());
        assertTrue(authentication.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
        assertTrue(authentication.getAuthorities().stream().anyMatch(a -> "ROLE_ESTUDIANTE".equals(a.getAuthority())));
    }

    @Test
    void acceptsServiceIdentityFromGatewayHeaders() throws Exception {
        MockHttpServletRequest request = request("service");
        request.addHeader("X-Service-Id", "challenge-service");
        request.addHeader("X-Service-Scopes", "scope supplied by gateway");

        Authentication authentication = authenticate(request);

        ServiceIdentity principal = assertInstanceOf(ServiceIdentity.class, authentication.getPrincipal());
        assertEquals("challenge-service", principal.serviceId());
        assertEquals("scope supplied by gateway", principal.scopes());
        assertTrue(authentication.getAuthorities().isEmpty());
    }

    @Test
    void rejectsObsoleteDelegatedUserHeader() throws Exception {
        MockHttpServletRequest request = request("service");
        request.addHeader("X-Service-Id", "challenge-service");
        request.addHeader("X-Service-Scopes", "scope supplied by gateway");
        request.addHeader("X-Delegated-User", UUID.randomUUID().toString());

        assertNull(authenticate(request));
    }

    @Test
    void rejectsUnknownTypeAndMissingIdentifiers() throws Exception {
        MockHttpServletRequest unknown = request("other");
        unknown.addHeader("X-User-Id", UUID.randomUUID().toString());
        assertNull(authenticate(unknown));

        MockHttpServletRequest user = request("user");
        user.addHeader("X-User-Roles", "ADMIN");
        assertNull(authenticate(user));

        MockHttpServletRequest service = request("service");
        service.addHeader("X-Service-Scopes", "some-scope");
        assertNull(authenticate(service));
    }

    @Test
    void rejectsMalformedRolesAndBlankScopes() throws Exception {
        MockHttpServletRequest user = request("user");
        user.addHeader("X-User-Id", UUID.randomUUID().toString());
        user.addHeader("X-User-Roles", "ADMIN,,ESTUDIANTE");
        assertNull(authenticate(user));

        MockHttpServletRequest service = request("service");
        service.addHeader("X-Service-Id", "challenge-service");
        service.addHeader("X-Service-Scopes", "   ");
        assertNull(authenticate(service));
    }

    @Test
    void rejectsMixedUserAndServiceHeaders() throws Exception {
        MockHttpServletRequest user = request("user");
        user.addHeader("X-User-Id", UUID.randomUUID().toString());
        user.addHeader("X-Service-Id", "challenge-service");
        assertNull(authenticate(user));

        MockHttpServletRequest service = request("service");
        service.addHeader("X-Service-Id", "challenge-service");
        service.addHeader("X-Service-Scopes", "some-scope");
        service.addHeader("X-User-Roles", "ADMIN");
        assertNull(authenticate(service));
    }

    private static MockHttpServletRequest request(String type) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/roadmap/courses/1");
        request.addHeader("X-Principal-Type", type);
        return request;
    }

    private Authentication authenticate(MockHttpServletRequest request) throws Exception {
        SecurityContextHolder.clearContext();
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
