package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Bounded positive-only authorization cache, explicitly selected by read callers. */
public final class ReadCourseAccessClient implements CourseAccessClient {
    /** Maximum number of authorization answers retained by one instance. */
    private static final int MAX_ENTRIES = 4096;
    /** Remote port, also used directly by write callers. */
    private final CourseAccessClient fresh;
    /** Maximum lifetime of a successful answer. */
    private final Duration ttl;
    /** Clock used for expiration decisions. */
    private final Clock clock;
    /** Shared capacity across teaching, cohort and enrollment answers. */
    private final Map<Key, CachedAnswer> cache = new LinkedHashMap<>();

    /** Creates a read-only cache.
     * @param delegate fresh Courses port
     * @param cacheTtl positive answer lifetime; zero disables caching
     * @param configuredClock expiration clock
     */
    public ReadCourseAccessClient(CourseAccessClient delegate, Duration cacheTtl, Clock configuredClock) {
        if (cacheTtl.isNegative()) {
            throw new IllegalArgumentException("app.courses.membership-cache-ttl must not be negative");
        }
        this.fresh = delegate;
        this.ttl = cacheTtl;
        this.clock = configuredClock;
    }

    @Override
    public boolean belongsToProfessor(UUID userId, UUID cohortId, UUID organizationId) {
        return answer(new Key("professor", userId, cohortId, organizationId),
                () -> fresh.belongsToProfessor(userId, cohortId, organizationId), Boolean.TRUE::equals);
    }

    @Override
    public Optional<String> activeTeachingRole(UUID userId, UUID cohortId, UUID organizationId) {
        String role = answer(new Key("teaching", userId, cohortId, organizationId),
                () -> fresh.activeTeachingRole(userId, cohortId, organizationId).orElse(null),
                value -> value != null);
        return Optional.ofNullable(role);
    }

    @Override
    public boolean belongsToOrganization(UUID cohortId, UUID organizationId) {
        return answer(new Key("organization", null, cohortId, organizationId),
                () -> fresh.belongsToOrganization(cohortId, organizationId), Boolean.TRUE::equals);
    }

    @Override
    public boolean belongsToStudent(UUID userId, UUID cohortId, UUID organizationId) {
        return answer(new Key("student", userId, cohortId, organizationId),
                () -> fresh.belongsToStudent(userId, cohortId, organizationId), Boolean.TRUE::equals);
    }

    // Editor and Git checks stay fresh even on this read decorator.
    @Override
    public boolean isEditorOf(UUID userId, UUID cohortId, UUID organizationId) {
        return fresh.isEditorOf(userId, cohortId, organizationId);
    }

    @Override
    public boolean hasGitOrganization(UUID cohortId, UUID organizationId) {
        return fresh.hasGitOrganization(cohortId, organizationId);
    }

    private <T> T answer(Key key, Supplier<T> lookup, Predicate<T> positive) {
        synchronized (cache) {
            CachedAnswer current = cache.get(key);
            if (current != null && clock.instant().isBefore(current.expiresAt())) {
                @SuppressWarnings("unchecked")
                T value = (T) current.value();
                return value;
            }
            cache.remove(key);
        }
        // Do not hold the shared cache lock across a remote call or retain failures.
        T value = lookup.get();
        if (positive.test(value) && !ttl.isZero()) {
            synchronized (cache) {
                if (cache.size() >= MAX_ENTRIES) {
                    cache.remove(cache.keySet().iterator().next());
                }
                cache.put(key, new CachedAnswer(value, clock.instant().plus(ttl)));
            }
        }
        return value;
    }

    /** An operation and its full tenant-scoped authorization identity.
     * @param operation authorization operation
     * @param userId user when applicable
     * @param cohortId cohort identity
     * @param organizationId tenant identity
     */
    private record Key(String operation, UUID userId, UUID cohortId, UUID organizationId) {
    }

    /** A successful answer and its exclusive expiration instant.
     * @param value positive authorization answer
     * @param expiresAt exclusive expiration
     */
    private record CachedAnswer(Object value, Instant expiresAt) {
    }
}
