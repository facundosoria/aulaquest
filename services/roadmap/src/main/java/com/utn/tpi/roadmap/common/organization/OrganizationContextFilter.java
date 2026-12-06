package com.utn.tpi.roadmap.common.organization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.RoadmapAuthzErrorResponder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Binds the gateway organization to each tenant request. A person always
 * comes with the header. A service uses the header when present and, until the
 * Gateway stops stripping it for service tokens, the {@code organization_id}
 * query as the fallback; when both come they must match.
 */
public final class OrganizationContextFilter extends OncePerRequestFilter {

    /** Gateway header containing the validated organization. */
    private static final String ORGANIZATION_HEADER = "X-Organization-Id";

    /** Gateway header identifying the caller type. */
    private static final String PRINCIPAL_TYPE_HEADER = "X-Principal-Type";

    /** Query parameter: fallback source for services, compared with the header. */
    private static final String ORGANIZATION_QUERY = "organization_id";

    /** Public API prefix. */
    private static final String PUBLIC_PATH = "/api/roadmap/public/";

    /** Host-standard error responses. */
    private final RoadmapAuthzErrorResponder errors;

    /** JSON writer for the host-standard error body. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the request filter.
     * @param errorResponder error response factory
     * @param mapper JSON mapper
     */
    public OrganizationContextFilter(RoadmapAuthzErrorResponder errorResponder, ObjectMapper mapper) {
        this.errors = errorResponder;
        this.objectMapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith(PUBLIC_PATH) || path.startsWith("/actuator/")
                || path.startsWith("/v3/api-docs/") || path.startsWith("/swagger-ui/")
                || "/swagger-ui.html".equals(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String principalType = request.getHeader(PRINCIPAL_TYPE_HEADER);
        boolean person = "user".equalsIgnoreCase(principalType);
        boolean service = "service".equalsIgnoreCase(principalType);
        if (!person && !service) {
            continueWith(request, response, chain, null);
            return;
        }
        UUID organizationId = parse(request.getHeader(ORGANIZATION_HEADER));
        if (service) {
            organizationId = serviceOrganization(request, response, organizationId);
            if (organizationId == null) {
                return;
            }
        } else if (organizationId == null) {
            write(response, errors.notFound());
            return;
        }
        continueWith(request, response, chain, organizationId);
    }

    /**
     * Resolves the organization of a service: header first, query as fallback.
     * @param request incoming request
     * @param response response that receives the error
     * @param header organization of the header, null when absent or malformed
     * @return the organization, or null after writing the error
     */
    private UUID serviceOrganization(HttpServletRequest request, HttpServletResponse response, UUID header)
            throws IOException {
        if (header != null) {
            return queryMatches(request, response, header) ? header : null;
        }
        String[] values = request.getParameterValues(ORGANIZATION_QUERY);
        if (values == null) {
            write(response, errors.organizationRequired());
            return null;
        }
        UUID query = values.length == 1 ? parse(values[0]) : null;
        if (query == null) {
            write(response, errors.organizationMalformed());
        }
        return query;
    }

    /**
     * Compares the optional query with the header; writes the error on a mismatch.
     * @param request incoming request
     * @param response response that receives the error
     * @param headerOrganization organization of the trusted header
     * @return true when the query is absent or equal to the header organization
     */
    private boolean queryMatches(HttpServletRequest request, HttpServletResponse response, UUID headerOrganization)
            throws IOException {
        String[] values = request.getParameterValues(ORGANIZATION_QUERY);
        if (values == null) {
            return true;
        }
        // Un query repetido es ambiguo: el Gateway lo rechaza con 400 y acá también.
        UUID queryOrganization = values.length == 1 ? parse(values[0]) : null;
        if (queryOrganization == null) {
            write(response, errors.organizationMalformed());
            return false;
        }
        if (!queryOrganization.equals(headerOrganization)) {
            write(response, errors.organizationMismatch());
            return false;
        }
        return true;
    }

    private void write(HttpServletResponse response, ResponseEntity<?> result) throws IOException {
        response.setStatus(result.getStatusCode().value());
        result.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        objectMapper.writeValue(response.getOutputStream(), result.getBody());
    }

    private static void continueWith(HttpServletRequest request, HttpServletResponse response, FilterChain chain,
                                     UUID organizationId) throws IOException, ServletException {
        UUID previous = OrganizationContext.bind(organizationId);
        try {
            chain.doFilter(request, response);
        } finally {
            OrganizationContext.restore(previous);
        }
    }

    private static UUID parse(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
