package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Short cache of the students of a course (US-9478 / Task-9556), so that
 * {@code /contributors} and the goal notifications do not ask Cursos for
 * every page on each request.
 *
 * <p>Only an available roster is kept, even when it has no students; a
 * failure of Cursos is never kept and reaches the caller as it does without
 * the cache. The time to live is {@code market.course.roster-cache-ttl-seconds};
 * {@code 0} turns the cache off. Expired entries are dropped whenever a roster
 * is stored, so the map does not grow without bound.</p>
 *
 * <p>Nothing is locked while Cursos is called: two requests for the same
 * course that arrive together with nothing stored may both go to Cursos, and
 * the last answer is the one kept.</p>
 */
@Component
public class CohortRosterCache {

    /**
     * Cache settings; read on each call so the time to live is the current
     * one.
     */
    private final CourseClientProperties properties;

    /**
     * Time source, to decide whether an entry has expired.
     */
    private final Clock clock;

    /**
     * Stored rosters by organization and course id: the same course id in two
     * organizations is two courses.
     */
    private final Map<Key, Entry> entries = new ConcurrentHashMap<>();

    /**
     * Builds the cache.
     *
     * @param courseProperties Cursos client settings, with the time to live
     * @param timeSource clock that decides whether an entry has expired
     */
    public CohortRosterCache(CourseClientProperties courseProperties, Clock timeSource) {
        this.properties = courseProperties;
        this.clock = timeSource;
    }

    /**
     * Returns the stored roster of a course while it is fresh; otherwise
     * asks the loader and stores an available answer.
     *
     * @param organizationId organization of the course
     * @param courseId id of the course cohort, not blank
     * @param loader asks Cursos for the roster of the course
     * @return the roster of the course
     */
    public CohortStudentRoster get(UUID organizationId, String courseId,
                                   Function<String, CohortStudentRoster> loader) {
        long ttlSeconds = properties.getRosterCacheTtlSeconds();
        if (ttlSeconds <= 0) {
            return loader.apply(courseId);
        }
        Instant now = clock.instant();
        Key key = new Key(organizationId, courseId);
        Entry stored = entries.get(key);
        if (stored != null && now.isBefore(stored.expiresAt())) {
            return stored.roster();
        }
        CohortStudentRoster roster = loader.apply(courseId);
        if (roster.available()) {
            store(key, roster, ttlSeconds);
        }
        return roster;
    }

    /**
     * Returns how many entries are held, expired ones included until the
     * next store drops them.
     *
     * @return the number of entries
     */
    int size() {
        return entries.size();
    }

    /**
     * Stores a roster and drops every entry that has expired.
     *
     * @param key organization and course of the roster
     * @param roster the available roster to keep
     * @param ttlSeconds seconds the roster is kept
     */
    private void store(Key key, CohortStudentRoster roster, long ttlSeconds) {
        Instant now = clock.instant();
        entries.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        entries.put(key, new Entry(roster, now.plusSeconds(ttlSeconds)));
    }

    /**
     * Course of one organization, the key of a stored roster.
     *
     * @param organizationId organization of the course
     * @param courseId id of the course cohort
     */
    private record Key(UUID organizationId, String courseId) { }

    /**
     * A stored roster with the instant it stops being valid.
     *
     * @param roster the stored roster
     * @param expiresAt first instant at which the roster is no longer valid
     */
    private record Entry(CohortStudentRoster roster, Instant expiresAt) { }
}
