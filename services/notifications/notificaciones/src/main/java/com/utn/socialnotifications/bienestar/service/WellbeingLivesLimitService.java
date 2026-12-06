package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.port.LivesLimitPort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Caches the effective lives ceiling of each course.
 *
 * <p>The source is Courses, which resolves the cohort override or the global Backoffice default.
 * There is no local fallback: when the source cannot answer, the maximum is unknown and the caller
 * keeps the previously stored value until a later refresh.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingLivesLimitService {

    /** Parameter key of the lives ceiling. */
    public static final String PARAM_MAX_LIVES = "PAR-12";

    /** Delay before retrying a course whose ceiling could not be read. */
    private static final Duration FAILURE_BACKOFF = Duration.ofSeconds(30);

    /** Effective ceilings by organization and course. */
    private final Map<CourseKey, CachedMax> cache = new ConcurrentHashMap<>();

    /** Moment before which a failed course is not retried. */
    private final Map<CourseKey, Instant> retryAfter = new ConcurrentHashMap<>();

    /** Courses reader. */
    private final LivesLimitPort livesLimitPort;

    /** How long a successful answer is reused. */
    private final Duration cacheTtl;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param port Courses parameter reader.
     * @param ttl how long a successful answer is reused; zero disables the cache.
     * @param serviceClock clock.
     */
    @Autowired
    public WellbeingLivesLimitService(
            final LivesLimitPort port,
            @Value("${app.bienestar.lives.course-parameters.cache-ttl:PT60S}") final Duration ttl,
            final Clock serviceClock) {
        this.livesLimitPort = Objects.requireNonNull(port, "port must not be null");
        this.cacheTtl = Objects.requireNonNull(ttl, "cacheTtl must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Returns the effective maximum lives of one course.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course.
     * @return maximum lives, or empty when Courses cannot answer.
     */
    public Optional<Integer> maxLives(final UUID courseId, final UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final CourseKey key = new CourseKey(organizationId, courseId);
        final Instant now = clock.instant();
        final CachedMax cached = cache.get(key);
        if (cached != null && cached.isFreshAt(now)) {
            return Optional.of(cached.maxLives());
        }
        final Instant retryAt = retryAfter.get(key);
        if (isCacheEnabled() && retryAt != null && now.isBefore(retryAt)) {
            return Optional.empty();
        }
        final Optional<Integer> fetched = livesLimitPort.maxLives(courseId, organizationId);
        if (fetched.isPresent()) {
            if (isCacheEnabled()) {
                cache.put(key, new CachedMax(fetched.get(), now.plus(cacheTtl)));
                retryAfter.remove(key);
            }
        } else {
            cache.remove(key);
            if (isCacheEnabled()) {
                retryAfter.put(key, now.plus(FAILURE_BACKOFF));
            }
        }
        return fetched;
    }

    /**
     * Drops the cached maximum of one course.
     *
     * @param courseId course cohort identifier.
     * @param organizationId organization that owns the course.
     */
    public void invalidate(final UUID courseId, final UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final CourseKey key = new CourseKey(organizationId, courseId);
        cache.remove(key);
        retryAfter.remove(key);
    }

    /**
     * Drops every cached maximum of one organization, whose PAR-12 override changed. The ceilings of
     * the other organizations are untouched.
     *
     * @param organizationId organization whose ceilings are stale.
     */
    public void invalidateOrganization(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        cache.keySet().removeIf(key -> key.organizationId().equals(organizationId));
        retryAfter.keySet().removeIf(key -> key.organizationId().equals(organizationId));
    }

    /**
     * Drops every cached maximum, for a change of the platform default that every organization
     * without an override reads.
     */
    public void invalidateAll() {
        cache.clear();
        retryAfter.clear();
    }

    private boolean isCacheEnabled() {
        return !cacheTtl.isZero() && !cacheTtl.isNegative();
    }

    /**
     * Identity of one ceiling: an organization and a course.
     *
     * @param organizationId organization that owns the course.
     * @param courseId course cohort identifier.
     */
    private record CourseKey(UUID organizationId, UUID courseId) {
    }

    /**
     * Cached maximum and its expiry.
     *
     * @param maxLives maximum lives.
     * @param expiresAt moment after which the value is stale.
     */
    private record CachedMax(Integer maxLives, Instant expiresAt) {

        boolean isFreshAt(final Instant now) {
            return now.isBefore(expiresAt);
        }
    }
}
