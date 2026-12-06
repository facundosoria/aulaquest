package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Unit tests for the distinct person permission and M2M scope on parameter reads. */
class ParameterReadAuthorizationTest {

    private PermissionEvaluator permissionEvaluator;

    private ParameterReadAuthorization authorization;

    @BeforeEach
    void setUp() {
        permissionEvaluator = mock(PermissionEvaluator.class);
        authorization = new ParameterReadAuthorization(permissionEvaluator, new AuthzProperties());
    }

    @AfterEach
    void clearRequestContext() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("An M2M caller needs both the service role and parameter read scope")
    void allowed_serviceWithRoleAndScope_returnsTrue() {
        // GIVEN
        setRequestPrincipal("service");
        authenticate("ROLE_MS", "backoffice.parameters.read");

        // WHEN
        boolean allowed = authorization.allowed();

        // THEN
        assertTrue(allowed);
        verifyNoInteractions(permissionEvaluator);
    }

    @Test
    @DisplayName("A parameter scope without the M2M service role is denied")
    void allowed_serviceScopeWithoutRole_returnsFalse() {
        // GIVEN
        setRequestPrincipal("service");
        authenticate("backoffice.parameters.read");

        // WHEN
        boolean allowed = authorization.allowed();

        // THEN
        assertFalse(allowed);
        verifyNoInteractions(permissionEvaluator);
    }

    @Test
    @DisplayName("A person is checked with the singular parameter read permission")
    void allowed_person_checksPersonPermission() {
        // GIVEN
        MockHttpServletRequest request = setRequestPrincipal("user");
        request.addHeader("X-User-Id", "8f414672-8df6-4a51-a2d9-c0582ad033a1");
        request.addHeader("X-Organization-Id", "11111111-1111-4111-8111-111111111111");
        request.addHeader("X-User-Roles", "ADMIN");
        authenticate("ROLE_ADMIN");
        doNothing().when(permissionEvaluator).require(any(), eq(BackofficePermissions.PARAMETERS_READ), any(String[].class));

        // WHEN
        boolean allowed = authorization.allowed();

        // THEN
        assertTrue(allowed);
        verify(permissionEvaluator).require(any(), eq("backoffice.parameter.read"), any(String[].class));
    }

    private MockHttpServletRequest setRequestPrincipal(String type) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, type);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    private void authenticate(String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        "test-principal", null,
                        List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList()));
    }
}
