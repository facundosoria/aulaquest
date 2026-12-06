package com.utn.socialnotifications.support;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Installs gateway identity headers while a test calls request-aware services directly. */
public final class RequestIdentityScope {

    private static final UUID ORGANIZATION_ID = UUID.fromString("0a000000-0000-4000-8000-00000000000a");

    private RequestIdentityScope() {
    }

    /**
     * Keeps the organization header in the current request context until {@link #clear()} is called,
     * for tests that call organization-aware services directly and run no request of their own.
     */
    public static void install() {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** Drops the request context that {@link #install()} left behind. */
    public static void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Runs an operation with a person identity in the current request context. */
    public static <T> T withPerson(final UUID userId, final String roles, final Supplier<T> operation) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, userId.toString());
        request.addHeader(IdentityHeaders.USER_ROLES, roles);
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        final ServletRequestAttributes attributes = new ServletRequestAttributes(request);
        final RequestAttributes previous = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.setRequestAttributes(attributes);
        try {
            return operation.get();
        } finally {
            attributes.requestCompleted();
            if (previous == null) {
                RequestContextHolder.resetRequestAttributes();
            } else {
                RequestContextHolder.setRequestAttributes(previous);
            }
        }
    }
}
