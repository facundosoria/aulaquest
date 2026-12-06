package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

/**
 * Resolves cohort organization from trusted person headers or stored roots.
 * Service, assessment and background work use local challenges or attempts.
 * An unresolved cohort receives the generic 404 before any call is made.
 */
@Component
public class GatewayCohortOrganizationResolver implements CohortOrganizationResolver {

    /** Gateway principal type for person requests. */
    private static final String USER_PRINCIPAL = "user";

    /** Organization stamped on the local challenges of the cohort. */
    private static final String CHALLENGE_ORGANIZATION_SQL =
            "SELECT DISTINCT organization_id FROM practical_challenges WHERE course_cohort_id = ?";

    /** Organization stamped on the local attempts of the cohort. */
    private static final String ATTEMPT_ORGANIZATION_SQL =
            "SELECT DISTINCT organization_id FROM attempts WHERE course_cohort_id = ?";

    /** Header names configured for the authorization starter. */
    private final AuthzProperties authzProperties;

    /** Local database access. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the resolver.
     * @param authorizationProperties configured authorization header names
     * @param jdbcTemplate local database access
     */
    public GatewayCohortOrganizationResolver(AuthzProperties authorizationProperties, JdbcTemplate jdbcTemplate) {
        this.authzProperties = authorizationProperties;
        this.jdbc = jdbcTemplate;
    }

    /** {@inheritDoc} */
    @Override
    public UUID organizationOf(String courseCohortId) {
        UUID personOrganization = personOrganization();
        if (personOrganization != null) {
            return personOrganization;
        }
        UUID storedOrganization = storedOrganization(courseCohortId);
        if (storedOrganization == null) {
            throw new ResourceNotFoundException();
        }
        return storedOrganization;
    }

    private UUID personOrganization() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return null;
        }
        HttpServletRequest request = servlet.getRequest();
        if (!USER_PRINCIPAL.equals(request.getHeader(authzProperties.getHeaders().getPrincipalType()))) {
            return null;
        }
        UUID organizationId = uuid(request.getHeader(authzProperties.getHeaders().getOrganizationId()));
        if (organizationId == null) {
            throw new ResourceNotFoundException();
        }
        return organizationId;
    }

    private UUID storedOrganization(String courseCohortId) {
        if (courseCohortId == null || courseCohortId.isBlank()) {
            throw new ResourceNotFoundException();
        }
        List<UUID> organizations = jdbc.queryForList(CHALLENGE_ORGANIZATION_SQL, UUID.class, courseCohortId);
        if (organizations.isEmpty()) {
            organizations = jdbc.queryForList(ATTEMPT_ORGANIZATION_SQL, UUID.class, courseCohortId);
        }
        if (organizations.size() != 1 || organizations.get(0) == null) {
            throw new ResourceNotFoundException();
        }
        return organizations.get(0);
    }

    private static UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            return null;
        }
        return UUID.fromString(value);
    }
}
