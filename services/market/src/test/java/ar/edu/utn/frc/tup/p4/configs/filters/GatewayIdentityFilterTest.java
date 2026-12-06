package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for GatewayIdentityFilter.
 */
@ExtendWith(MockitoExtension.class)
class GatewayIdentityFilterTest {

    private GatewayIdentityFilter filter;

    @Mock
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        filter = new GatewayIdentityFilter();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Debe autenticar usuario con tipo 'user' y roles inyectados por API Gateway")
    void shouldAuthenticateUserWhenUserPrincipalType() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "uuid-student-123");
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT,ADMIN");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("uuid-student-123", auth.getPrincipal());
        List<String> authorities = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        assertTrue(authorities.contains("ROLE_STUDENT"));
        assertTrue(authorities.contains("ROLE_ADMIN"));
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("US-5214 T01: ROLE_PROFESSOR no se duplica el prefijo")
    void shouldNotDoublePrefixRoleHeader() throws ServletException, IOException {
        assertEquals(List.of("ROLE_PROFESSOR"), userAuthoritiesFor("ROLE_PROFESSOR"));
    }

    @Test
    @DisplayName("US-5214 T01: los roles desconocidos no se convierten en autoridades")
    void shouldDropUnknownRoles() throws ServletException, IOException {
        assertEquals(List.of("ROLE_STUDENT"), userAuthoritiesFor("NOT_ADMIN, STUDENT"));
    }

    @Test
    @DisplayName("US-5214 T02: un scope de servicio con forma de rol no se convierte en esa autoridad")
    void shouldDropRoleLikeServiceScopes() throws ServletException, IOException {
        assertEquals(List.of("ROLE_MS", "market.catalog.read"),
                serviceAuthoritiesFor("ROLE_ADMIN, ROLE_MS, MS, market.catalog.read"));
    }

    @Test
    @DisplayName("US-5214 T02: un servicio con solo ROLE_ADMIN queda sin autoridades")
    void shouldNotGrantAdminFromServiceScope() throws ServletException, IOException {
        assertEquals(List.of(), serviceAuthoritiesFor("ROLE_ADMIN"));
    }

    @Test
    @DisplayName("US-5214 T05: un usuario con MS o ROLE_MS no recibe ningún rol")
    void shouldNotGrantMsToUser() throws ServletException, IOException {
        assertEquals(List.of(), userAuthoritiesFor("MS"));
        assertEquals(List.of(), userAuthoritiesFor("ROLE_MS"));
    }

    @Test
    @DisplayName("US-5214 T05: MS junto a otro rol de usuario se descarta y el otro rol se conserva")
    void shouldDropMsNextToAnotherUserRole() throws ServletException, IOException {
        assertEquals(List.of("ROLE_STUDENT"), userAuthoritiesFor("STUDENT, MS"));
    }

    @Test
    @DisplayName("US-5214 T05: un servicio con el scope MS sigue siendo MS")
    void shouldKeepMsForService() throws ServletException, IOException {
        assertEquals(List.of("ROLE_MS", "market.catalog.read"), serviceAuthoritiesFor("MS, market.catalog.read"));
    }

    private List<String> serviceAuthoritiesFor(String scopesHeader) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "svc-t02");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, scopesHeader);

        filter.doFilterInternal(request, new MockHttpServletResponse(), filterChain);

        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }

    private List<String> userAuthoritiesFor(String rolesHeader) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "uuid-t01");
        request.addHeader(IdentityHeaders.USER_ROLES, rolesHeader);

        filter.doFilterInternal(request, new MockHttpServletResponse(), filterChain);

        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();
    }

    @Test
    @DisplayName("Debe autenticar servicio con tipo 'service' y scopes inyectados por API Gateway")
    void shouldAuthenticateServiceWhenServicePrincipalType() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "users-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS,users.profile.read");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("users-service", auth.getPrincipal());
        List<String> authorities = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        assertTrue(authorities.contains("ROLE_MS"));
        assertTrue(authorities.contains("users.profile.read"));
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("No debe autenticar cuando no viene X-Principal-Type (anónimo)")
    void shouldNotAuthenticateWhenPrincipalTypeMissing() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("shouldNotFilterAsyncDispatch debe devolver false para re-ejecutar el filtro en el redespacho ASYNC (AD13)")
    void shouldNotFilterAsyncDispatch_shouldReturnFalse() {
        assertFalse(filter.shouldNotFilterAsyncDispatch());
    }
}
