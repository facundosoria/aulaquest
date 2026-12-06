package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseParametersClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Provides global Courses defaults with a last-known-good cache and reads cohort values directly. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseParametersProvider {

    /** Default maximum age of a last-known-good snapshot (07-H10). */
    private static final Duration DEFAULT_MAX_AGE = Duration.ofHours(24);

    /** Logger for global refreshes that open a backoff window. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseParametersProvider.class);

    /** Courses parameter adapter. */
    private final CourseParametersClient client;
    /** Global catalog refresh interval. */
    private final Duration ttl;
    /** Pause after a failed global refresh, never longer than the TTL. */
    private final Duration failureBackoff;
    /** Maximum operational age of a successful snapshot. */
    private final Duration maxAge;
    /** Time source. */
    private final Clock clock;
    /** Last valid global catalog and expiration. */
    private volatile CachedParameters cached;
    /** Earliest instant for the next global refresh after a failure. */
    private volatile Instant nextRetryAt = Instant.EPOCH;

    /**
     * Creates the provider using the configured cache policy.
     *
     * @param parametersClient Courses parameter adapter
     * @param cacheTtl global catalog refresh interval
     * @param refreshFailureBackoff pause after a failed global refresh
     * @param configuredClock time source for refresh decisions
     */
    public CourseParametersProvider(CourseParametersClient parametersClient, Duration cacheTtl,
            Duration refreshFailureBackoff, Clock configuredClock) {
        this(parametersClient, cacheTtl, refreshFailureBackoff, configuredClock, DEFAULT_MAX_AGE);
    }

    /** Creates a provider with a bounded last-known-good lifetime.
     * @param parametersClient Courses parameter adapter
     * @param cacheTtl global catalog refresh interval
     * @param refreshFailureBackoff pause after a failed refresh
     * @param configuredClock refresh decision clock
     * @param maximumAge maximum age of a successful snapshot
     */
    @Autowired
    public CourseParametersProvider(
            CourseParametersClient parametersClient,
            @Value("${app.courses.parameters-cache-ttl:PT10M}") Duration cacheTtl,
            @Value("${app.courses.parameters-refresh-failure-backoff:PT30S}") Duration refreshFailureBackoff,
            Clock configuredClock,
            @Value("${app.courses.parameters-max-age:PT24H}") Duration maximumAge) {
        if (refreshFailureBackoff.isNegative()) {
            throw new IllegalArgumentException(
                    "app.courses.parameters-refresh-failure-backoff must not be negative, came "
                            + refreshFailureBackoff);
        }
        if (maximumAge.isNegative() || maximumAge.isZero()) {
            throw new IllegalArgumentException("app.courses.parameters-max-age must be positive");
        }
        this.maxAge = maximumAge;
        this.client = parametersClient;
        this.ttl = cacheTtl;
        this.failureBackoff = refreshFailureBackoff.compareTo(cacheTtl) < 0
                ? refreshFailureBackoff
                : cacheTtl;
        this.clock = configuredClock;
    }

    /**
     * Returns a fresh global catalog or the last valid one during a temporary outage.
     *
     * @return validated global snapshot
     */
    public CourseParameters current() {
        CachedParameters current = cached;
        Instant now = clock.instant();
        if (servable(current, now)) {
            return current.parameters();
        }
        synchronized (this) {
            current = cached;
            now = clock.instant();
            if (servable(current, now)) {
                return current.parameters();
            }
            if (now.isBefore(nextRetryAt)) {
                throw new CourseServiceUnavailableException();
            }
            try {
                CourseParameters refreshed = client.fetch();
                cached = new CachedParameters(refreshed, now.plus(ttl), now.plus(maxAge));
                nextRetryAt = Instant.EPOCH;
                return refreshed;
            } catch (RuntimeException exception) {
                nextRetryAt = now.plus(failureBackoff);
                LOG.warn("COURSE_PARAMETERS_REFRESH_BACKOFF_OPENED backoff={}", failureBackoff, exception);
                if (current != null && clock.instant().isBefore(current.validUntil())) {
                    return current.parameters();
                }
                throw new CourseServiceUnavailableException(exception);
            }
        }
    }

    /**
     * Reads the effective parameters of one cohort directly from Courses.
     *
     * <p>This operation has no local cache and never falls back to the global catalog.
     *
     * @param courseCohortId cohort identifier
     * @param organizationId organization that owns the cohort
     * @return validated cohort snapshot
     */
    public CourseParameters forCourse(UUID courseCohortId, UUID organizationId) {
        return client.fetchForCourse(courseCohortId, organizationId);
    }

    private boolean servable(CachedParameters current, Instant now) {
        return current != null && now.isBefore(current.validUntil())
                && (current.expiresAt().isAfter(now) || now.isBefore(nextRetryAt));
    }

    /**
     * Cached global catalog and its expiration.
     *
     * @param parameters cached global snapshot
     * @param expiresAt instant when the snapshot should be refreshed
     * @param validUntil hard limit for serving the snapshot
     */
    private record CachedParameters(CourseParameters parameters, Instant expiresAt, Instant validUntil) {
    }
}
