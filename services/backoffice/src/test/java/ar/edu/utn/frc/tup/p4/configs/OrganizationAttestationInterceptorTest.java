package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationAttestationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

import java.io.IOException;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Covers when the interceptor delegates to the attestation service once the request was authorized. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for OrganizationAttestationInterceptor")
class OrganizationAttestationInterceptorTest {

    @Mock
    private OrganizationAttestationService attestationService;

    @InjectMocks
    private OrganizationAttestationInterceptor interceptor;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static UsernamePasswordAuthenticationToken authenticatedAs(String name) {
        return UsernamePasswordAuthenticationToken.authenticated(name, null,
                AuthorityUtils.createAuthorityList("ROLE_ADMIN"));
    }

    private static MockHttpServletResponse responseWithStatus(int status) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(status);
        return response;
    }

    private static MockHttpServletRequest requestWith(String principalType, String organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, principalType);
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId);
        return request;
    }

    @Test
    @DisplayName("An authenticated person whose request succeeded delegates the raw headers")
    void afterCompletion_authorizedPerson_attests() {
        // GIVEN
        String organizationId = UUID.randomUUID().toString();
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(requestWith("user", organizationId), responseWithStatus(200), new Object(), null);

        // THEN
        verify(attestationService).attest("user", organizationId);
    }

    @Test
    @DisplayName("A 404 still attests: the person was authorized and the missing row is the symptom being fixed")
    void afterCompletion_authorizedPersonNotFound_attests() {
        // GIVEN
        String organizationId = UUID.randomUUID().toString();
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(requestWith("user", organizationId), responseWithStatus(404), new Object(), null);

        // THEN
        verify(attestationService).attest("user", organizationId);
    }

    @Test
    @DisplayName("A request denied with 403 by the authorization rules is not attested")
    void afterCompletion_forbidden_skips() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(403),
                new Object(), null);

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("A request answered with 401 is not attested")
    void afterCompletion_unauthorized_skips() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(401),
                new Object(), null);

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("A request that ended with an unhandled exception is not attested")
    void afterCompletion_unhandledException_skips() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(200),
                new Object(), new IOException("broken pipe"));

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("Without an authentication in the context nothing is attested")
    void afterCompletion_noAuthentication_skips() {
        // GIVEN / WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(200),
                new Object(), null);

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("An anonymous authentication is not attested")
    void afterCompletion_anonymousAuthentication_skips() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(new AnonymousAuthenticationToken("key",
                "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))));

        // WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(200),
                new Object(), null);

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("An authentication that is not marked authenticated is not attested")
    void afterCompletion_unauthenticatedToken_skips() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.unauthenticated("person", null)));

        // WHEN
        interceptor.afterCompletion(requestWith("user", UUID.randomUUID().toString()), responseWithStatus(200),
                new Object(), null);

        // THEN
        verifyNoInteractions(attestationService);
    }

    @Test
    @DisplayName("Missing headers are delegated as null so the service decides to ignore them")
    void afterCompletion_personWithoutHeaders_delegates() {
        // GIVEN
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("person")));

        // WHEN
        interceptor.afterCompletion(new MockHttpServletRequest(), responseWithStatus(200), new Object(), null);

        // THEN
        verify(attestationService).attest(null, null);
    }

    @Test
    @DisplayName("A service principal is delegated with its type and the service decides to ignore it")
    void afterCompletion_servicePrincipal_delegates() {
        // GIVEN
        String organizationId = UUID.randomUUID().toString();
        SecurityContextHolder.setContext(new SecurityContextImpl(authenticatedAs("challenge-service")));

        // WHEN
        interceptor.afterCompletion(requestWith("service", organizationId), responseWithStatus(200), new Object(),
                null);

        // THEN
        verify(attestationService).attest("service", organizationId);
    }
}
