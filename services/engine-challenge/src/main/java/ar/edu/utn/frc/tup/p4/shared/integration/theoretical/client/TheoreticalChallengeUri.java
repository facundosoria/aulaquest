package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import java.util.Arrays;
import java.util.UUID;

/**
 * Builds Tema 04 request URIs with the required organization scope.
 * <p>
 * Calls keep a URI template, not an expanded URI, so the
 * client metrics are tagged by template and never carry ids.
 */
final class TheoreticalChallengeUri {
    /** Query parameter required by the multi-organization service contract. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";

    private TheoreticalChallengeUri() {
    }

    /**
     * Template of a Tema 04 route scoped to one organization.
     *
     * @param path route template, with its own path variables
     * @return the route template with the organization query variable last
     */
    static String template(String path) {
        String separator = path.contains("?") ? "&" : "?";
        return path + separator + ORGANIZATION_PARAMETER + "={organizationId}";
    }

    /**
     * Variables of {@link #template(String)}: path ones, then the organization.
     *
     * @param organizationId organization the call acts for
     * @param pathVariables path variables of the route, in order
     * @return every variable of the scoped template
     */
    static Object[] variables(UUID organizationId, Object... pathVariables) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId is required for Tema 04 calls");
        }
        Object[] variables = Arrays.copyOf(pathVariables, pathVariables.length + 1);
        variables[pathVariables.length] = organizationId;
        return variables;
    }
}
