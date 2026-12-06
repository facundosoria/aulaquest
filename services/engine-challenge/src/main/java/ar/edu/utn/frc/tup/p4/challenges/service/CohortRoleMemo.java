package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

/**
 * Remembers the Courses teaching role of one user in one cohort for the length
 * of an HTTP request, so a request that checks the same challenge several times
 * calls Courses once. It is never shared between requests and has no time-to-live.
 */
@Component
@RequestScope
@RequiredArgsConstructor
public class CohortRoleMemo {

    /** Courses lookup that answers on a miss. */
    private final CourseAccessClient courses;
    /** Answers already obtained during this request, keyed by user and cohort. */
    private final Map<Membership, Optional<String>> roles = new HashMap<>();

    /**
     * Returns the active teaching role, asking Courses only on the first call.
     *
     * @param userId user identifier
     * @param courseCohortId course cohort identifier
     * @param organizationId organization the cohort must belong to
     * @return the role of the active assignment, or empty when there is none
     */
    public Optional<String> roleOf(UUID userId, UUID courseCohortId, UUID organizationId) {
        return roles.computeIfAbsent(new Membership(userId, courseCohortId),
                key -> courses.activeTeachingRole(userId, courseCohortId, organizationId));
    }

    /**
     * Key of one memoized answer.
     *
     * @param userId user identifier
     * @param courseCohortId course cohort identifier
     */
    private record Membership(UUID userId, UUID courseCohortId) {
    }
}
