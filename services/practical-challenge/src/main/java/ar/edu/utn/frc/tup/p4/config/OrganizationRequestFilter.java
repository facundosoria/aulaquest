package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Enforces the trusted organization header on every private tenant endpoint. */
@Component
public final class OrganizationRequestFilter extends OncePerRequestFilter {

    /** Serializer for problem responses produced before MVC. */
    private static final JsonMapper PROBLEM_MAPPER = JsonMapper.builder().build();

    /** Gateway principal type of a validated assessment attempt. */
    private static final String ASSESSMENT_PRINCIPAL = "assessment";

    /** Only one organization_id query value is accepted. */
    private static final int SINGLE_ORGANIZATION_QUERY = 1;

    /** Configured private API prefix. */
    private final String privatePath;

    /** Configured public API prefix. */
    private final String publicPath;

    /**
     * Creates the tenant request guard.
     * @param configuredPrivatePath private tenant API prefix
     * @param configuredPublicPath public API prefix
     */
    public OrganizationRequestFilter(@Value("${app.api.private-path}") String configuredPrivatePath,
            @Value("${app.api.public-path}") String configuredPublicPath) {
        privatePath = normalize(configuredPrivatePath);
        publicPath = normalize(configuredPublicPath);
    }

    /** {@inheritDoc} */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!tenantRoute(path)) {
            chain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            chain.doFilter(request, response);
            return;
        }

        // The gateway does not propagate an organization header for an assessment
        // principal; the attempt id and the session policies carry the tenant instead.
        if (assessmentRoute(request)) {
            chain.doFilter(request, response);
            return;
        }

        UUID headerOrganization = parse(request.getHeader(IdentityHeaders.ORGANIZATION_ID));
        if (headerOrganization == null) {
            write(response, HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, "organization-required",
                    "A trusted organization identity is required for this route.");
            return;
        }

        String[] queryOrganizations = request.getParameterValues("organization_id");
        if (queryOrganizations != null) {
            if (queryOrganizations.length != SINGLE_ORGANIZATION_QUERY) {
                write(response, HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                        "malformed-query-parameter", "organization_id must appear at most once.");
                return;
            }
            UUID queryOrganization = parse(queryOrganizations[0]);
            if (queryOrganization == null) {
                write(response, HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                        "malformed-query-parameter", "organization_id must be a UUID.");
                return;
            }
            if (!headerOrganization.equals(queryOrganization)) {
                write(response, HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, "organization-mismatch",
                        "organization_id does not match the trusted organization identity.");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean assessmentRoute(HttpServletRequest request) {
        String attemptId = request.getHeader(IdentityHeaders.ATTEMPT_ID);
        return ASSESSMENT_PRINCIPAL.equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE))
                && attemptId != null && !attemptId.isBlank()
                && request.getRequestURI().startsWith(privatePath + "/assessment/");
    }

    private boolean tenantRoute(String path) {
        if (!path.startsWith(privatePath + "/") || path.startsWith(publicPath + "/")) {
            return false;
        }
        return !List.of(privatePath + "/whoami", privatePath + "/internal", privatePath + "/jwks-status",
                privatePath + "/git-local/bootstrap/exchange").contains(path)
                && !path.startsWith(privatePath + "/stack-layer-builds/")
                && !path.startsWith("/actuator/") && !path.startsWith("/v3/api-docs")
                && !path.startsWith("/swagger-ui");
    }

    private static UUID parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static void write(HttpServletResponse response, HttpStatus status, PracticalErrorCode code,
            String slug, String detail) throws IOException {
        ErrorApi body = ProblemResponses.body(status, code, slug, status.getReasonPhrase(), detail, Map.of(), List.of());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(PROBLEM_MAPPER.writeValueAsString(body));
    }

    private static String normalize(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
