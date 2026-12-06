package ar.edu.utn.frc.tup.p4.platform.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests for Gateway identity authority mapping. */
class GatewayIdentityFilterTest {

    private final GatewayIdentityFilter filter = new GatewayIdentityFilter();

    @Test
    void shouldMapOnlyServiceMarkerAsRole() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "courses-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS,courses.assignment.read");
        AtomicReference<Authentication> authentication = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> authentication.set(
                        SecurityContextHolder.getContext().getAuthentication()));

        assertEquals(List.of("ROLE_MS", "courses.assignment.read"),
                authentication.get().getAuthorities().stream()
                        .map(Object::toString)
                        .toList());
    }

    @Test
    void shouldMapUserRolesWithRolePrefix() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT,ADMIN");
        AtomicReference<Authentication> authentication = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> authentication.set(
                        SecurityContextHolder.getContext().getAuthentication()));

        assertEquals(List.of("ROLE_STUDENT", "ROLE_ADMIN"),
                authentication.get().getAuthorities().stream()
                        .map(Object::toString)
                        .toList());
    }

    @Test
    void shouldRejectNonCanonicalUuidAcceptedByUuidParser() throws Exception {
        MockHttpServletRequest request = userRequest("1-1-1-1-1", "STUDENT");
        AtomicReference<Authentication> authentication = captureAuthentication(request);

        assertNull(authentication.get());
    }

    @Test
    void shouldRejectDuplicateOrWhitespacePaddedAuthorities() throws Exception {
        AtomicReference<Authentication> duplicate = captureAuthentication(
                userRequest(UUID.randomUUID().toString(), "STUDENT,STUDENT"));
        AtomicReference<Authentication> padded = captureAuthentication(
                userRequest(UUID.randomUUID().toString(), "STUDENT, ADMIN"));

        assertNull(duplicate.get());
        assertNull(padded.get());
    }

    @Test
    void shouldKeepTheOrganizationOfAUser() throws Exception {
        MockHttpServletRequest request = userRequest(UUID.randomUUID().toString(), "STUDENT");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);

        Authentication authentication = captureAuthentication(request).get();

        assertEquals(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION), authentication.getDetails());
    }

    @Test
    void shouldLeaveTheOrganizationEmptyWhenTheGatewaySentNone() throws Exception {
        Authentication authentication = captureAuthentication(
                userRequest(UUID.randomUUID().toString(), "STUDENT")).get();

        assertEquals(GatewayPrincipal.user(null), authentication.getDetails());
    }

    @Test
    void shouldRejectAMalformedOrganization() throws Exception {
        MockHttpServletRequest request = userRequest(UUID.randomUUID().toString(), "STUDENT");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, "tup");

        assertNull(captureAuthentication(request).get());
    }

    @Test
    void shouldPreserveTheOrganizationOfAService() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "course-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);

        assertEquals(GatewayPrincipal.service(TestOrganizations.TEST_ORGANIZATION),
                captureAuthentication(request).get().getDetails());
    }

    @Test
    void shouldClearPreexistingAndRequestAuthenticationEvenWhenChainFails() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        "stale", null, List.of()));
        MockHttpServletRequest request = userRequest(UUID.randomUUID().toString(), "STUDENT");

        assertThrows(IllegalStateException.class, () -> filter.doFilter(
                request, new MockHttpServletResponse(), (ignoredRequest, ignoredResponse) -> {
                    assertEquals(request.getHeader(IdentityHeaders.USER_ID),
                            SecurityContextHolder.getContext().getAuthentication().getPrincipal());
                    throw new IllegalStateException("downstream failure");
                }));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    private MockHttpServletRequest userRequest(String userId, String roles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, userId);
        request.addHeader(IdentityHeaders.USER_ROLES, roles);
        return request;
    }

    private AtomicReference<Authentication> captureAuthentication(MockHttpServletRequest request) throws Exception {
        AtomicReference<Authentication> authentication = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> authentication.set(
                        SecurityContextHolder.getContext().getAuthentication()));
        return authentication;
    }
}
