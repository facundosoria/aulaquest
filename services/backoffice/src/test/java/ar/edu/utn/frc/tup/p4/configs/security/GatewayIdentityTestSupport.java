package ar.edu.utn.frc.tup.p4.configs.security;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Builds trusted Gateway identity headers for authorization tests. */
public final class GatewayIdentityTestSupport {

    private static final String PRINCIPAL_TYPE_HEADER = "X-Principal-Type";

    private static final String USER_ID_HEADER = "X-User-Id";

    private static final String USER_ROLES_HEADER = "X-User-Roles";

    private static final String TEST_USER_ID = "839ebd60-e192-525e-bbe0-246d3034e8c2";

    private GatewayIdentityTestSupport() {
    }

    /**
     * Sets the Spring authentication and a matching trusted Gateway request for direct controller calls.
     *
     * @param authorities authorities to assign to the authenticated caller
     */
    public static void authenticateWith(String... authorities) {
        List<GrantedAuthority> grantedAuthorities = Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("test-user", null, grantedAuthorities));

        MockHttpServletRequest request = new MockHttpServletRequest();
        boolean servicePrincipal = Arrays.stream(authorities)
                .anyMatch(authority -> authority.equals("ROLE_MS")
                        || authority.startsWith("SCOPE_")
                        || authority.startsWith("backoffice."));
        request.addHeader(PRINCIPAL_TYPE_HEADER, servicePrincipal ? "service" : "user");
        if (!servicePrincipal) {
            request.addHeader(USER_ID_HEADER, TEST_USER_ID);
        }
        String roles = Arrays.stream(authorities)
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring("ROLE_".length()))
                .collect(Collectors.joining(","));
        request.addHeader(USER_ROLES_HEADER, roles);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /**
     * Clears the thread-bound authentication and request used by a direct controller test.
     */
    public static void clear() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Adds the trusted Gateway identity headers used by an HTTP authorization test.
     *
     * @param request the request to decorate
     * @param roles the roles assigned by the Gateway
     * @return the request with a user identity
     */
    public static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String... roles) {
        return request.header(PRINCIPAL_TYPE_HEADER, "user")
                .header(USER_ID_HEADER, TEST_USER_ID)
                .header(USER_ROLES_HEADER, String.join(",", roles));
    }

    /**
     * Adds a user identity for a single Spring role authority.
     *
     * @param request the request to decorate
     * @param authority the Spring role authority
     * @return the request with a user identity
     */
    public static MockHttpServletRequestBuilder asAuthority(
            MockHttpServletRequestBuilder request,
            String authority) {
        if ("ROLE_MS".equals(authority)) {
            return asService(request, "security-test-service");
        }
        String role = authority.startsWith("ROLE_") ? authority.substring("ROLE_".length()) : authority;
        return asUser(request, role);
    }

    /**
     * Adds a service identity for an HTTP authorization test.
     *
     * @param request the request to decorate
     * @param serviceId the trusted service identifier
     * @param scopes the scopes assigned by the Gateway
     * @return the request with a service identity
     */
    public static MockHttpServletRequestBuilder asService(
            MockHttpServletRequestBuilder request,
            String serviceId,
            String... scopes) {
        return request.header(PRINCIPAL_TYPE_HEADER, "service")
                .header("X-Service-Id", serviceId)
                .header("X-Service-Scopes", Stream.concat(Stream.of("MS"), Arrays.stream(scopes))
                        .collect(Collectors.joining(",")));
    }
}
