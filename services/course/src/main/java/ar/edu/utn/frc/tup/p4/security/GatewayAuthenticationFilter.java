package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/** Creates the Spring Security identity from headers injected by the API Gateway. */
public class GatewayAuthenticationFilter extends OncePerRequestFilter {

    /** Logger for recording unauthorized or untrusted identity header attempts. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayAuthenticationFilter.class);

    /** Gateway value used for user principals. */
    private static final String USER_TYPE = "user";

    /** Gateway value used for service principals. */
    private static final String SERVICE_TYPE = "service";

    /** Prefix expected by Spring Security role checks. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Role assigned to authenticated microservices. */
    private static final String SERVICE_ROLE = "MS";

    /** Optional shared secret expected on incoming gateway requests. */
    private final String expectedGatewaySecret;

    /** Creates a filter instance without secret validation. */
    public GatewayAuthenticationFilter() {
        this(null);
    }

    /**
     * Creates a filter verifying requests claiming gateway identity.
     *
     * @param gatewaySecret shared secret required from gateway
     */
    public GatewayAuthenticationFilter(String gatewaySecret) {
        this.expectedGatewaySecret = gatewaySecret;
    }

    /** Authenticates identities already validated by the API Gateway. */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        AgentContext.set(request.getHeader(IdentityHeaders.AGENT_CLIENT_ID));
        try {
            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                Authentication authentication = authenticationFrom(request);
                if (authentication != null) {
                    SecurityContext context = SecurityContextHolder.createEmptyContext();
                    context.setAuthentication(authentication);
                    SecurityContextHolder.setContext(context);
                }
            }
            filterChain.doFilter(request, response);
        } finally {
            AgentContext.clear();
        }
    }

    private Authentication authenticationFrom(HttpServletRequest request) {
        String principalType = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);
        if (principalType == null || principalType.isBlank()) {
            return null;
        }
        if (!isGatewaySecretValid(request)) {
            LOGGER.warn("Rejected untrusted identity headers for principal type '{}': invalid or missing gateway secret",
                    principalType);
            return null;
        }
        if (USER_TYPE.equals(principalType)) {
            return createAuthentication(
                    request.getHeader(IdentityHeaders.USER_ID),
                    request.getHeader(IdentityHeaders.USER_ROLES),
                    role -> ROLE_PREFIX + role);
        }
        if (SERVICE_TYPE.equals(principalType)) {
            return createAuthentication(
                    request.getHeader(IdentityHeaders.SERVICE_ID),
                    request.getHeader(IdentityHeaders.SERVICE_SCOPES),
                    scope -> SERVICE_ROLE.equals(scope) ? ROLE_PREFIX + scope : scope);
        }
        return null;
    }

    private boolean isGatewaySecretValid(HttpServletRequest request) {
        if (expectedGatewaySecret == null || expectedGatewaySecret.isBlank()) {
            return true;
        }
        String token = request.getHeader(IdentityHeaders.GATEWAY_TOKEN);
        if (token == null || token.isBlank()) {
            token = request.getHeader(IdentityHeaders.GATEWAY_SECRET);
        }
        // Avoid leaking the number of matching leading characters.
        return token != null && MessageDigest.isEqual(
                expectedGatewaySecret.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    private Authentication createAuthentication(
            String principal,
            String values,
            Function<String, String> authorityMapper) {
        if (principal == null || principal.isBlank()) {
            return null;
        }
        List<GrantedAuthority> authorities = split(values).stream()
                .map(authorityMapper)
                .map(SimpleGrantedAuthority::new)
                .map(GrantedAuthority.class::cast)
                .toList();
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    private List<String> split(String values) {
        if (values == null || values.isBlank()) {
            return List.of();
        }
        return Arrays.stream(values.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .toList();
    }
}
