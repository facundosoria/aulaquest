package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.ErrorTypes;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;

class OrganizationContextInterceptorTest {

    private static final UUID ORG_A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID ORG_B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");

    private final OrganizationContextInterceptor interceptor = new OrganizationContextInterceptor();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private HandlerMethod handler;

    @BeforeEach
    void setUp() throws NoSuchMethodException {
        handler = new HandlerMethod(this, OrganizationContextInterceptorTest.class.getDeclaredMethod("setUp"));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aQueryDifferentFromTheHeaderIsAMismatch() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/chat/blocks", ORG_A);
        request.setParameter("organization_id", ORG_B.toString());

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals(ErrorTypes.ORGANIZATION_MISMATCH, exception.getType());
    }

    @Test
    void aQueryEqualToTheHeaderPasses() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/api/notifications/internal/ia/course-projection", ORG_A);
        request.setParameter("organization_id", ORG_A.toString());

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)));
    }

    @Test
    void anAbsentQueryPasses() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/chat/blocks", ORG_A);

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)));
    }

    @Test
    void aMalformedQueryIsABadRequest() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/chat/blocks", ORG_A);
        request.setParameter("organization_id", "not-a-uuid");

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    void aBlankQueryIsABadRequest() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/chat/blocks", ORG_A);
        request.setParameter("organization_id", " ");

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    void aServiceWithoutTheHeaderOnATenantRouteIsRefused() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/api/notifications/internal/ia/course-projection", null);

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals(ErrorTypes.ORGANIZATION_REQUIRED, exception.getType());
    }

    @Test
    void aServiceQueryCannotReplaceTheMissingHeader() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/api/notifications/internal/ia/course-projection", null);
        request.setParameter("organization_id", ORG_A.toString());

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(ErrorTypes.ORGANIZATION_REQUIRED, exception.getType());
    }

    @Test
    void orglessServiceRoutesDoNotNeedTheHeader() {
        authenticateAs("service");
        for (final String path : List.of("/api/notifications/internal/render",
                "/api/notifications/mailing/bounces", "/api/notifications/notifications/mailing/logs/" + ORG_A)) {
            final MockHttpServletRequest request = request(path, null);
            assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)), path);
        }
    }

    @Test
    void publicRoutesDoNotAcquireOrganizationFromAHeaderOrQuery() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/api/notifications/public/preferences", null);
        request.setParameter("organization_id", "not-a-uuid");

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)));
    }

    @Test
    void platformOperationsDoNotRequireAnOrganizationHeader() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/api/notifications/admin/retention/status", null);

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)));
    }

    @Test
    void platformQueryCanOnlyAssertTheHeaderOrganization() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/admin/dlt/events", ORG_A);
        request.setParameter("organization_id", ORG_B.toString());

        final ApiException exception = assertThrows(ApiException.class,
                () -> interceptor.preHandle(request, response, handler));

        assertEquals(ErrorTypes.ORGANIZATION_MISMATCH, exception.getType());
    }

    @Test
    void aPersonWithoutTheHeaderIsLeftToTheHandler() {
        authenticateAs("user");
        final MockHttpServletRequest request = request("/api/notifications/chat/blocks", null);

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, handler)));
    }

    @Test
    void nonHandlerRequestsAreNotChecked() {
        authenticateAs("service");
        final MockHttpServletRequest request = request("/actuator/health", null);

        assertTrue(assertDoesNotThrow(() -> interceptor.preHandle(request, response, new Object())));
    }

    private static MockHttpServletRequest request(final String path, final UUID organization) {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        if (organization != null) {
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, organization.toString());
        }
        return request;
    }

    private static void authenticateAs(final String type) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new GatewayPrincipal(type, "subject"), null, List.of()));
    }
}
