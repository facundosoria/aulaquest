package com.utn.socialnotifications.common.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class NotificationsAuthzErrorResponderTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-21T12:00:00Z"), ZoneOffset.UTC);

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void starterNotFoundBodyMatchesTheOrdinaryMissingResourceBody() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/notifications/chat/channels/1");
        request.addHeader(Problems.REQUEST_ID_HEADER, "request-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthzErrorResponder responder = new NotificationsAuthzErrorResponder(CLOCK);
        ProblemDetail starterBody = (ProblemDetail) responder.notFound().getBody();
        GlobalExceptionHandler handler = new GlobalExceptionHandler(CLOCK);
        ProblemDetail ordinaryBody = handler.api(ApiException.resourceNotFound(), request).getBody();
        ProblemDetail exceptionBody = handler.hiddenResource(new ResourceNotFoundException(), request).getBody();

        assertEquals(Problems.toMap(ordinaryBody), Problems.toMap(starterBody));
        assertEquals(Problems.toMap(ordinaryBody), Problems.toMap(exceptionBody));
    }

    @Test
    void deniedInvalidIdentityIsUnauthorized() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/notifications/admin/notification-triggers");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "not-a-uuid");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthzErrorResponder responder = new NotificationsAuthzErrorResponder(CLOCK);

        assertEquals(401, responder.denied().getStatusCode().value());
    }

    @Test
    void deniedValidIdentityIsForbidden() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/notifications/admin/notification-triggers");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "8f9c2a1e-0000-4000-8000-000000000001");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthzErrorResponder responder = new NotificationsAuthzErrorResponder(CLOCK);

        assertEquals(403, responder.denied().getStatusCode().value());
    }

    @Test
    void deniedServiceIdentityIsForbidden() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/notifications/admin/notification-triggers");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "notifications-worker");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuthzErrorResponder responder = new NotificationsAuthzErrorResponder(CLOCK);

        assertEquals(403, responder.denied().getStatusCode().value());
    }
}
