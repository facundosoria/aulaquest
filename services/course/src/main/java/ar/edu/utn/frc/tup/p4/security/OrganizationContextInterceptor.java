package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** Requires a signed organization context for every authenticated tenant route. */
@Component
public class OrganizationContextInterceptor implements HandlerInterceptor {

    /** Suffix of the organizationless whoami route. */
    private static final String WHOAMI_PATH = "/whoami";

    /** Suffix of the organizationless JWKS status route. */
    private static final String JWKS_STATUS_PATH = "/jwks-status";

    /** Normalized public API prefix. */
    private final String publicPath;

    /** Normalized private API prefix. */
    private final String privatePath;

    /** Creates the route classifier from the configured API prefixes.
     *
     * @param configuredPublicPath public API prefix
     * @param configuredPrivatePath private API prefix
     */
    public OrganizationContextInterceptor(
            @Value("${app.api.public-path}") String configuredPublicPath,
            @Value("${app.api.private-path}") String configuredPrivatePath) {
        publicPath = normalize(configuredPublicPath);
        privatePath = normalize(configuredPrivatePath);
    }

    /** Resolves the organization before any tenant handler can access data. */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!isOrganizationless(request)) {
            OrganizationScope.current();
        }
        return true;
    }

    private boolean isOrganizationless(HttpServletRequest request) {
        String contextPath = request.getContextPath();
        String path = request.getRequestURI().substring(contextPath.length());
        return isAtOrBelow(path, publicPath)
                || (privatePath + WHOAMI_PATH).equals(path)
                || (privatePath + JWKS_STATUS_PATH).equals(path)
                || "/error".equals(path)
                || isAtOrBelow(path, "/actuator")
                || "/swagger-ui.html".equals(path)
                || isAtOrBelow(path, "/swagger-ui")
                || isAtOrBelow(path, "/v3/api-docs");
    }

    private boolean isAtOrBelow(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }

    private String normalize(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String trimmed = path.trim();
        return trimmed.length() > 1 && trimmed.endsWith("/")
                ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
