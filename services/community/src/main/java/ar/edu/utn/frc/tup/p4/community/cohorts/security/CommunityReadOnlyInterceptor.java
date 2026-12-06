package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Intercepts mutating HTTP requests under {@code /api/community/**} that resolve
 * a {@code cohortId} and rejects them with 409 {@code community-read-only} when
 * the cohort community is in {@code READ_ONLY} status (HU-C1.2-T3).
 */
@Component
public final class CommunityReadOnlyInterceptor implements HandlerInterceptor {

    /** Path variable name for cohort identification. */
    public static final String COHORT_ID_VARIABLE = "cohortId";

    /** Mutating HTTP methods subject to the read-only check. */
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    /** Permission and state service used to verify read-only status. */
    private final CohortPermissionService permissionService;

    /**
     * Constructs the interceptor.
     *
     * @param pPermissionService cohort permission and community status service
     */
    public CommunityReadOnlyInterceptor(final CohortPermissionService pPermissionService) {
        this.permissionService = pPermissionService;
    }

    @Override
    public boolean preHandle(final HttpServletRequest request,
                             final HttpServletResponse response,
                             final Object handler) {
        final String method = request.getMethod();
        if (method == null || !MUTATING_METHODS.contains(method)) {
            return true;
        }

        final UUID cohortId = extractCohortId(request);
        if (cohortId != null) {
            permissionService.checkCommunityNotReadOnly(cohortId);
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private UUID extractCohortId(final HttpServletRequest request) {
        final Object templateVariables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (!(templateVariables instanceof Map<?, ?> variables)) {
            return null;
        }
        final Object rawCohortId = variables.get(COHORT_ID_VARIABLE);
        if (rawCohortId instanceof String cohortStr && !cohortStr.isBlank()) {
            try {
                return UUID.fromString(cohortStr);
            } catch (final IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }
}
