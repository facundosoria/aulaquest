package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNameClients;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.names.T02CohortNameDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Names of courses from course-service (T02), one read of the cohort each,
 * with the organization the course is registered under (#254), which the
 * token of each call asserts. A course without one is not asked; a 401, 403
 * or an outage stops the lookup.
 */
@Slf4j
@RequiredArgsConstructor
final class CohortCourseNameLookup {

    /** Client of course-service, its token audience and the token provider. */
    private final ExportNameClients clients;

    /** Path and scope of the read of a cohort. */
    private final ExportNamesProperties properties;

    /** Organization each course was registered under, from the events of Courses. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /**
     * Names of the courses, keyed by their identifier.
     *
     * @param courseIds identifiers; those that are not canonical UUIDs are skipped
     * @return the known names; an unknown or nameless course is absent
     */
    Map<String, String> namesOf(final Collection<String> courseIds) {
        final Set<String> candidates = canonicalCandidates(courseIds);
        final Map<String, String> names = new HashMap<>();
        if (candidates.isEmpty()) {
            return names;
        }
        for (CourseOrganization owner : courseOrganizationRepository.findAllById(candidates)) {
            if (!collectName(names, owner.getCourseId(), owner.getOrganizationId())) {
                break;
            }
        }
        return names;
    }

    /**
     * Names of the courses under an explicit organization without requiring
     * a prior local registration row.
     *
     * @param courseIds identifiers; non-canonical UUIDs are skipped
     * @param organizationId owning organization asserted by the service token
     * @return the known names; an unknown or nameless course is absent
     */
    Map<String, String> namesOf(final Collection<String> courseIds, final UUID organizationId) {
        final Set<String> candidates = canonicalCandidates(courseIds);
        final Map<String, String> names = new HashMap<>();
        if (organizationId == null || candidates.isEmpty()) {
            return names;
        }
        for (String courseId : candidates) {
            if (!collectName(names, courseId, organizationId)) {
                break;
            }
        }
        return names;
    }

    private boolean collectName(final Map<String, String> names, final String courseId,
                                final UUID organizationId) {
        final CohortLookup lookup = lookUp(courseId, organizationId);
        if (lookup.stop()) {
            return false;
        }
        if (lookup.name() != null) {
            names.put(courseId, lookup.name());
        }
        return true;
    }

    private static Set<String> canonicalCandidates(final Collection<String> courseIds) {
        final Set<String> candidates = new LinkedHashSet<>();
        if (courseIds != null) {
            for (String courseId : courseIds) {
                if (CanonicalUuids.isCanonical(courseId)) {
                    candidates.add(courseId);
                }
            }
        }
        return candidates;
    }

    private CohortLookup lookUp(final String courseId, final UUID organizationId) {
        if (organizationId == null) {
            return CohortLookup.NONE;
        }
        final String scope = properties.getCohortScope();
        try {
            final String token = clients.tokens().tokenForOrganization(clients.coursesAudience(), scope,
                    organizationId);
            final T02CohortNameDto cohort = clients.courses().get()
                    .uri(builder -> builder.path(properties.getCohortPath())
                            .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, organizationId)
                            .build(courseId))
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(T02CohortNameDto.class);
            final String name = cohort == null || cohort.getCourseBaseName() == null
                    ? "" : cohort.getCourseBaseName().trim();
            return name.isEmpty() ? CohortLookup.NONE : CohortLookup.found(name);
        } catch (HttpClientErrorException rejected) {
            if (rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                // A rejected token is not reused for the next export of this organization.
                clients.tokens().invalidateForOrganization(clients.coursesAudience(), scope, organizationId);
            }
            log.warn("Courses answered {} to the name of a course (scope {}): its neutral label stays",
                    rejected.getStatusCode().value(), scope);
            // A missing cohort is about that course; a 401 or 403 would repeat for every one.
            return isRejectedService(rejected) ? CohortLookup.STOP : CohortLookup.NONE;
        } catch (RestClientException unavailable) {
            log.warn("Courses is unavailable for the name of a course: neutral labels stay: {}",
                    unavailable.getClass().getSimpleName());
            return CohortLookup.STOP;
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for the name of a course in Courses: neutral labels stay");
            return CohortLookup.STOP;
        }
    }

    private static boolean isRejectedService(final HttpClientErrorException rejected) {
        return rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)
                || rejected.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN);
    }

    /**
     * Outcome of the read of one cohort.
     *
     * @param name the course name, or null when there is none to show
     * @param stop whether the peer would fail every course the same way
     */
    private record CohortLookup(String name, boolean stop) {

        /** No name for this course; the next ones may have one. */
        private static final CohortLookup NONE = new CohortLookup(null, false);

        /** The peer will fail every course the same way: stop asking. */
        private static final CohortLookup STOP = new CohortLookup(null, true);

        /**
         * A course with a name.
         *
         * @param name the course name
         * @return the outcome
         */
        private static CohortLookup found(final String name) {
            return new CohortLookup(name, false);
        }
    }
}
