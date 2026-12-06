package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.access.T02TeachingMembershipDto;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Teacher membership read from course-service (T02) through the Gateway
 * with GET /course-cohorts/{id}/teaching-memberships/{userId}. It is true only
 * when T02 answers 200 with an active assignment holding a teaching role. T02
 * answers 404 for a missing or inactive cohort and for a user without an
 * assignment, and that is a plain "no". Any other outcome is false too, so the
 * professor gets 403 and never a 500.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "reporting.access.t02-membership-enabled", havingValue = "true")
public class T02TeacherMembershipAdapter implements TeacherMembershipPort {

    /** Teaching assignment of one user in one cohort, relative to the T02 base path. */
    private static final String MEMBERSHIP_PATH = "/course-cohorts/{courseCohortId}/teaching-memberships/{userId}";

    /** Client to T02, injected by its bean name. */
    private final RestClient t02RestClient;

    /** Settings of the T02 client: which cohort roles count as teaching staff. */
    private final T02ClientProperties properties;

    /**
     * Checks teaching membership within the organization that owns the request.
     *
     * @param courseId course identifier
     * @param teacherId professor identifier
     * @param organizationId trusted organization identifier
     * @return true only when T02 confirms the membership within that organization
     */
    @Override
    public boolean isMember(String courseId, String teacherId, String organizationId) {
        return hasMembership(courseId, teacherId, organizationId, this::isTeachingStaff);
    }

    /**
     * Confirms management through the existing T02 staff assignment endpoint.
     *
     * @param courseId course identifier
     * @param userId caller identifier
     * @param organizationId trusted organization identifier
     * @return true only for an active, configured GESTOR assignment
     */
    @Override
    public boolean isManager(String courseId, String userId, String organizationId) {
        return hasMembership(courseId, userId, organizationId,
                membership -> isTeachingStaff(membership) && "GESTOR".equals(membership.getRole()));
    }

    private boolean hasMembership(String courseId, String teacherId, String organizationId,
                                  Predicate<T02TeachingMembershipDto> accepted) {
        if (!isCanonicalUuid(organizationId)) {
            log.warn("Teacher membership denied without calling T02: organization context is missing or invalid");
            return false;
        }
        return isMemberInScope(courseId, teacherId, organizationId, accepted);
    }

    private boolean isMemberInScope(String courseId, String teacherId, String organizationId,
                                    Predicate<T02TeachingMembershipDto> accepted) {
        if (!isCanonicalUuid(courseId) || !isCanonicalUuid(teacherId)) {
            log.warn("Teacher membership denied without calling T02: the course or the teacher is not a UUID");
            return false;
        }
        try {
            T02TeachingMembershipDto membership = t02RestClient.get()
                    .uri(builder -> builder.path(MEMBERSHIP_PATH).queryParam("organization_id", organizationId)
                            .build(courseId, teacherId))
                    .retrieve()
                    .body(T02TeachingMembershipDto.class);
            boolean teaching = accepted.test(membership);
            log.debug("T02 answered the membership of {} in {}: teaching staff = {}", teacherId, courseId, teaching);
            return teaching;
        } catch (HttpClientErrorException rejected) {
            logRejection(rejected, courseId, teacherId);
            return false;
        } catch (RestClientException unavailable) {
            log.warn("T02 is unavailable, failing closed for {} in {}: {}", teacherId, courseId,
                    unavailable.getMessage());
            return false;
        } catch (ServiceTokenException noToken) {
            log.error("No service token for T02, failing closed for {} in {}", teacherId, courseId, noToken);
            return false;
        }
    }

    /**
     * A 404 is the normal "not teaching staff" and stays at info; any other 4xx
     * means a wrong scope, token or path, so it is a warning.
     *
     * @param rejected the 4xx answer of T02
     * @param courseId cohort asked for
     * @param teacherId user asked for
     */
    private void logRejection(HttpClientErrorException rejected, String courseId, String teacherId) {
        int status = rejected.getStatusCode().value();
        if (status == HttpStatus.NOT_FOUND.value()) {
            log.info("T02 answered 404 for the teaching membership of {} in {}", teacherId, courseId);
            return;
        }
        log.warn("T02 rejected the teaching membership check of {} in {} with {}: check the scope {} and the"
                + " base path {} ({})", teacherId, courseId, status, properties.getMembershipScope(),
                properties.getBasePath(), MEMBERSHIP_PATH);
    }

    /**
     * Tells whether T02 reports the user as teaching staff of the cohort.
     *
     * @param membership the answer of T02, null when it came without a body
     * @return true when the assignment is active and holds one of the teacher roles
     */
    private boolean isTeachingStaff(T02TeachingMembershipDto membership) {
        return membership != null
                && Boolean.TRUE.equals(membership.getActive())
                && membership.getRole() != null
                && properties.getTeacherRoles().contains(membership.getRole());
    }

    /**
     * Tells whether the text is a UUID in its canonical form, so nothing else
     * reaches the URL of T02. UUID.fromString alone accepts shortened forms.
     *
     * @param value course or user identifier
     * @return true for the canonical 36 character form, in any letter case
     */
    private static boolean isCanonicalUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException notAUuid) {
            return false;
        }
    }
}
