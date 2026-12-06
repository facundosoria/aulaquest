package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class OrganizationContextInterceptorTest {

    private final HttpServletRequest request = new MockHttpServletRequest();
    private final HttpServletResponse response = new MockHttpServletResponse();
    private final OrganizationContextInterceptor interceptor =
            new OrganizationContextInterceptor(new OrganizationPolicy());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Person requests without organization fail with the generic not-found error")
    void personWithoutOrganizationIsHiddenBeforePermissionAdvice() {
        authenticate(GatewayPrincipal.person(UUID.randomUUID(), Set.of("STUDENT")));

        assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Resource not found");
    }

    @Test
    @DisplayName("Person requests with organization continue to permission advice")
    void personWithOrganizationContinues() throws Exception {
        authenticate(GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID,
                Set.of("STUDENT")));

        interceptor.preHandle(request, response, new Object());
    }

    @Test
    @DisplayName("Service requests do not require a person organization")
    void serviceWithoutOrganizationContinues() throws Exception {
        authenticate(GatewayPrincipal.service("users-service", Set.of("MS")));

        interceptor.preHandle(request, response, new Object());
    }

    private static void authenticate(final GatewayPrincipal principal) {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
