package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Enforces the Gateway organization header as the only tenant context on HTTP requests. */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public final class OrganizationContextInterceptor implements WebMvcConfigurer, HandlerInterceptor {

    /** Problem writer shared by web and filter error handling. */
    private final ProblemDetailsFactory problems;
    /** Public route prefix configured by the platform. */
    private final String publicPath;
    /** Private route prefix configured by the platform. */
    private final String privatePath;
    /** Direct attempt callback route prefix configured by the platform. */
    private final String attemptsPath;
    /** Matches the exact direct callback route used by the security chain. */
    private final AntPathMatcher paths = new AntPathMatcher();

    /** Creates the organization boundary.
     * @param factory RFC 9457 error writer
     * @param configuredPublicPath public route prefix
     * @param configuredPrivatePath private route prefix
     * @param configuredAttemptsPath direct callback route prefix
     */
    public OrganizationContextInterceptor(
            ProblemDetailsFactory factory,
            @Value("${app.api.public-path}") String configuredPublicPath,
            @Value("${app.api.private-path}") String configuredPrivatePath,
            @Value("${app.api.attempts-path}") String configuredAttemptsPath) {
        problems = factory;
        publicPath = configuredPublicPath;
        privatePath = configuredPrivatePath;
        attemptsPath = configuredAttemptsPath;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String path = pathWithinApplication(request);
        if (!isTenantRoute(path) || isOrganizationlessRoute(request, path)) {
            return true;
        }

        String[] queryValues = request.getParameterValues("organization_id");
        if (queryValues != null && (queryValues.length != 1 || parseOrganization(queryValues[0]) == null)) {
            writeProblem(response, request, HttpStatus.BAD_REQUEST, "invalid-organization-id",
                    "Invalid organization identifier", "The organization_id query parameter must be a UUID.");
            return false;
        }

        UUID headerOrganization = parseOrganization(request.getHeader(IdentityHeaders.ORGANIZATION_ID));
        if (headerOrganization == null) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getDetails() instanceof GatewayPrincipal principal
                    && !principal.servicePrincipal()
                    && !path.startsWith(privatePath + "/admin/")) {
                // A person without organization follows the handler's generic not-found path.
                return true;
            }
            writeProblem(response, request, HttpStatus.FORBIDDEN, "organization-required",
                    "Organization required", "A valid organization context is required for this request.");
            return false;
        }
        if (queryValues != null && !headerOrganization.equals(parseOrganization(queryValues[0]))) {
            writeProblem(response, request, HttpStatus.FORBIDDEN, "organization-mismatch",
                    "Organization mismatch", "The query organization_id does not match the authenticated organization.");
            return false;
        }
        return true;
    }

    private boolean isTenantRoute(String path) {
        return path.equals(privatePath) || path.startsWith(privatePath + "/")
                || path.equals(attemptsPath) || path.startsWith(attemptsPath + "/");
    }

    private boolean isOrganizationlessRoute(HttpServletRequest request, String path) {
        if (path.equals(publicPath) || path.startsWith(publicPath + "/")) {
            return true;
        }
        if (isExact(path, privatePath, "/whoami", "/quien-soy", "/jwks-status", "/internal")) {
            return true;
        }
        // Direct callbacks use HMAC authentication, not Gateway identity or headers.
        if ("POST".equals(request.getMethod()) && paths.match(attemptsPath + "/*/resultado", path)) {
            return true;
        }
        if ("GET".equals(request.getMethod()) && isGlobalCatalogRoute(path)) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            return GatewayPrincipal.service(authentication);
        }
        return false;
    }

    private boolean isGlobalCatalogRoute(String path) {
        String catalogPath = privatePath + "/challenges";
        if (catalogPath.equals(path)) {
            return true;
        }
        if (!path.startsWith(catalogPath + "/")) {
            return false;
        }
        String identifier = path.substring(catalogPath.length() + 1);
        return !identifier.contains("/") && parseOrganization(identifier) != null;
    }

    private static boolean isExact(String path, String prefix, String... suffixes) {
        for (String suffix : suffixes) {
            if ((prefix + suffix).equals(path)) {
                return true;
            }
        }
        return false;
    }

    private static String pathWithinApplication(HttpServletRequest request) {
        String contextPath = request.getContextPath();
        String path = request.getRequestURI();
        return contextPath == null || contextPath.isEmpty() ? path : path.substring(contextPath.length());
    }

    private static UUID parseOrganization(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            UUID organizationId = UUID.fromString(value);
            return organizationId.toString().equals(value) ? organizationId : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private void writeProblem(HttpServletResponse response, HttpServletRequest request, HttpStatus status,
            String type, String title, String detail) throws IOException {
        problems.write(response, request, status, type, title, detail, EngineErrorCode.forStatus(status));
    }
}
