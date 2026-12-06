package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties.Scopes;
import org.springframework.http.HttpRequest;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.function.Function;

/**
 * Picks the service token scope of each call to llm-service (T07) by its route
 * group, as agreed in C1 on 2026-10-06: institutional calibration, model
 * assignments and rubric templates have their own scope; every other admin
 * and course route (credentials, models, adapters, calibrations) uses the
 * golden-set one. It never returns a blank scope.
 */
public final class T07ScopeResolver implements Function<HttpRequest, String> {

    /** Institutional calibration routes, relative to the base path. */
    static final String INSTITUTIONAL_CALIBRATION_PREFIX = "/admin/institutional-calibration";

    /** Model assignment routes, relative to the base path. */
    static final String MODEL_ASSIGNMENT_PREFIX = "/model-assignments";

    /** Institutional rubric template routes, relative to the base path. */
    static final String RUBRIC_TEMPLATE_PREFIX = "/admin/rubric-templates";

    /** Golden-set scope used when the configured one is blank. */
    static final String DEFAULT_GOLDEN_SET_SCOPE = "llm.golden-set.manage";

    /** llm-service base path behind the Gateway, without trailing slashes. */
    private final String basePath;

    /** Scope of each route group. */
    private final Scopes scopes;

    /**
     * Creates the resolver for the configured base path and scopes.
     *
     * @param configuredBasePath llm-service base path, e.g. /api/llm
     * @param groupScopes scope of each route group; the defaults when null
     */
    public T07ScopeResolver(String configuredBasePath, Scopes groupScopes) {
        this.basePath = configuredBasePath == null ? "" : configuredBasePath.replaceAll("/+$", "");
        this.scopes = groupScopes == null ? new Scopes() : groupScopes;
    }

    /**
     * Returns the scope the request needs.
     *
     * @param request the outbound request to T07
     * @return the scope of its route group, the golden-set one for an unknown
     *         route or a group whose scope is blank; never blank
     */
    @Override
    public String apply(HttpRequest request) {
        URI uri = request == null ? null : request.getURI();
        String path = relativePath(uri == null ? null : uri.getRawPath());
        if (isUnder(path, INSTITUTIONAL_CALIBRATION_PREFIX)) {
            return orGoldenSet(scopes.getInstitutionalCalibration());
        }
        if (isUnder(path, MODEL_ASSIGNMENT_PREFIX)) {
            return orGoldenSet(scopes.getModelAssignment());
        }
        if (isUnder(path, RUBRIC_TEMPLATE_PREFIX)) {
            return orGoldenSet(scopes.getRubricTemplate());
        }
        return orGoldenSet(scopes.getGoldenSet());
    }

    /**
     * Keeps a configured scope, or falls back to the golden-set one.
     *
     * @param scope the scope configured for the route group
     * @return the scope when it has text; otherwise the golden-set scope, or
     *         its default when that one is blank too
     */
    private String orGoldenSet(String scope) {
        if (StringUtils.hasText(scope)) {
            return scope;
        }
        return StringUtils.hasText(scopes.getGoldenSet()) ? scopes.getGoldenSet() : DEFAULT_GOLDEN_SET_SCOPE;
    }

    /**
     * Removes the base path, so routes compare the same with or without it.
     *
     * @param rawPath path of the request URI
     * @return the path relative to the base path; empty when null
     */
    private String relativePath(String rawPath) {
        if (rawPath == null) {
            return "";
        }
        if (!basePath.isEmpty() && isUnder(rawPath, basePath)) {
            return rawPath.substring(basePath.length());
        }
        return rawPath;
    }

    /**
     * Tells whether a path is the prefix itself or one of its sub-routes.
     *
     * @param path the path to check
     * @param prefix the route group prefix
     * @return true when the path belongs to the group
     */
    private static boolean isUnder(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }
}
