package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Binds an explicit trusted user identity around test-only direct service calls. */
public final class TestRequestIdentity implements AutoCloseable {

    private final RequestAttributes previous;
    private final ServletRequestAttributes current;

    private TestRequestIdentity(String principalType, String userId, String role, UUID organizationId,
                                boolean inheritable) {
        previous = RequestContextHolder.getRequestAttributes();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        if ("user".equals(principalType)) {
            request.addHeader(IdentityHeaders.USER_ID, platformUserId(userId));
            request.addHeader(IdentityHeaders.USER_ROLES, role);
        }
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, organizationId.toString());
        current = new ServletRequestAttributes(request);
        RequestContextHolder.setRequestAttributes(current, inheritable);
    }

    /**
     * Binds a user identity for direct service calls.
     * @param userId user making the request
     * @param role gateway role used by the test
     * @param organizationId trusted organization from the gateway
     * @return the identity binding to close after the call
     */
    public static TestRequestIdentity user(String userId, String role, UUID organizationId) {
        return new TestRequestIdentity("user", userId, role, organizationId, false);
    }

    /**
     * Binds a user identity that child test threads inherit.
     * @param userId user making the request
     * @param role gateway role used by the test
     * @param organizationId trusted organization from the gateway
     * @return the identity binding to close after the test
     */
    public static TestRequestIdentity inheritableUser(String userId, String role, UUID organizationId) {
        return new TestRequestIdentity("user", userId, role, organizationId, true);
    }

    /**
     * Binds an internal service identity for direct service calls in integration tests.
     * @param organizationId trusted organization represented by the test fixture
     * @return the identity binding to close after the call
     */
    public static TestRequestIdentity service(UUID organizationId) {
        return new TestRequestIdentity("service", null, null, organizationId, false);
    }

    /**
     * Binds an inheritable internal service identity for direct service calls in integration tests.
     * @param organizationId trusted organization represented by the test fixture
     * @return the identity binding to close after the test
     */
    public static TestRequestIdentity inheritableService(UUID organizationId) {
        return new TestRequestIdentity("service", null, null, organizationId, true);
    }

    private static String platformUserId(String userId) {
        try {
            return UUID.fromString(userId).toString();
        } catch (IllegalArgumentException ignored) {
            return UUID.nameUUIDFromBytes(userId.getBytes(StandardCharsets.UTF_8)).toString();
        }
    }

    @Override
    public void close() {
        current.requestCompleted();
        if (previous == null) {
            RequestContextHolder.resetRequestAttributes();
        } else {
            RequestContextHolder.setRequestAttributes(previous);
        }
    }
}
