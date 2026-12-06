package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** Resolves historic audit names through existing best-effort adapters. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CourseAuditNameResolver {

    /** Organization-scoped batched person lookup. */
    private final AuditActorNameLookup actorNameLookup;

    /** Course lookup with the existing feature flag and HTTP timeouts. */
    private final ExportNameResolver exportNameResolver;

    /** Captures names independently; lookup failures never escape.
     * @param organizationId directory tenant
     * @param courseId course to label, possibly null
     * @param actorId event author, possibly blank
     * @param professorId professor, possibly blank
     * @return snapshot with null for every unavailable name */
    public CourseAuditNames resolve(UUID organizationId, UUID courseId, String actorId, String professorId) {
        Map<String, String> people = personNames(organizationId, actorId, professorId);
        return CourseAuditNames.builder()
                .courseName(courseName(organizationId, courseId))
                .actorName(knownName(people, actorId))
                .professorName(knownName(people, professorId))
                .build();
    }

    /** Looks up distinct people once without retries or logging PII.
     * @param organizationId directory tenant
     * @param actorId event author
     * @param professorId professor
     * @return available directory names, or an empty map on failure */
    private Map<String, String> personNames(UUID organizationId, String actorId, String professorId) {
        List<String> ids = Stream.of(actorId, professorId).filter(StringUtils::hasText).distinct().toList();
        if (organizationId == null || ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, String> names = actorNameLookup.namesOf(ids, organizationId);
            return names == null ? Map.of() : names;
        } catch (Exception exception) {
            // Only the type: a client message may carry the names it failed to read.
            String cause = exception.getClass().getSimpleName();
            log.debug("Audit person names unavailable for organization {}: {}", organizationId, cause);
            return Map.of();
        }
    }

    /**
     * Resolves the course under its event organization without directory leakage.
     * @param organizationId owning organization
     * @param courseId course to label
     * @return nonblank name without NUL characters, or null when unavailable
     */
    private String courseName(UUID organizationId, UUID courseId) {
        if (organizationId == null || courseId == null) {
            return null;
        }
        try {
            Optional<String> resolved = exportNameResolver.courseName(courseId.toString(), organizationId);
            if (resolved == null) {
                return null;
            }
            return resolved.map(CourseAuditNameResolver::stripNul)
                    .filter(StringUtils::hasText)
                    .orElse(null);
        } catch (Exception exception) {
            String cause = exception.getClass().getSimpleName();
            log.debug("Audit course name unavailable for organization {}: {}", organizationId, cause);
            return null;
        }
    }

    /**
     * Reads an available person label without querying absent identifiers.
     * @param names resolved directory labels
     * @param personId requested person
     * @return nonblank name without NUL characters, or null when unavailable
     */
    private String knownName(Map<String, String> names, String personId) {
        if (!StringUtils.hasText(personId)) {
            return null;
        }
        String sanitized = stripNul(names.get(personId));
        return StringUtils.hasText(sanitized) ? sanitized : null;
    }

    /**
     * Strips PostgreSQL-rejected NUL characters from external display names.
     * @param value external display name, possibly null
     * @return value without NUL characters, or null
     */
    private static String stripNul(String value) {
        return value == null ? null : value.replace("\u0000", "");
    }
}
