package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Provides daily goal and streak settings per cohort with a resilient cache. */
@Service
public class CourseStreakSettingsProvider {

    /** Default maximum age of a last-known-good snapshot (07-H10). */
    private static final Duration DEFAULT_MAX_AGE = Duration.ofHours(24);

    /** Default pause after a failed refresh, as for the Courses parameters. */
    private static final Duration DEFAULT_FAILURE_BACKOFF = Duration.ofSeconds(30);

    /** Logs Courses outages served from a usable last-known-good snapshot. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseStreakSettingsProvider.class);

    /** Remote settings adapter. */
    private final CourseStreakSettingsClient client;

    /** Refresh interval shared by every cohort entry. */
    private final Duration ttl;

    /** Maximum operational age of a successful snapshot. */
    private final Duration maxAge;

    /** Pause before asking Courses again after a failed refresh. */
    private final Duration failureBackoff;

    /** Time source. */
    private final Clock clock;

    /** Cached settings indexed by course cohort. */
    private final ConcurrentMap<UUID, CachedSettings> cache = new ConcurrentHashMap<>();

    /** Per-cohort locks so one slow cohort does not block the others. */
    private final ConcurrentMap<UUID, Object> cohortLocks = new ConcurrentHashMap<>();

    /**
     * Creates the provider using the configured streak settings cache TTL.
     *
     * @param settingsClient remote settings adapter
     * @param cacheTtl refresh interval
     */
    public CourseStreakSettingsProvider(
            CourseStreakSettingsClient settingsClient,
            @Value("${app.courses.streak-settings-cache-ttl:PT10M}") Duration cacheTtl) {
        this(settingsClient, cacheTtl, Clock.systemUTC());
    }

    CourseStreakSettingsProvider(
            CourseStreakSettingsClient settingsClient,
            Duration cacheTtl,
            Clock configuredClock) {
        this(settingsClient, cacheTtl, configuredClock, DEFAULT_MAX_AGE);
    }

    /** Creates a provider with the default failure pause.
     * @param settingsClient remote settings adapter
     * @param cacheTtl refresh interval
     * @param configuredClock refresh decision clock
     * @param maximumAge maximum age of a successful snapshot
     */
    public CourseStreakSettingsProvider(CourseStreakSettingsClient settingsClient, Duration cacheTtl,
            Clock configuredClock, Duration maximumAge) {
        this(settingsClient, cacheTtl, DEFAULT_FAILURE_BACKOFF, configuredClock, maximumAge);
    }

    /** Creates a provider with a bounded last-known-good lifetime.
     * @param settingsClient remote settings adapter
     * @param cacheTtl refresh interval
     * @param refreshFailureBackoff pause after a failed refresh, capped by the TTL
     * @param configuredClock refresh decision clock
     * @param maximumAge maximum age of a successful snapshot
     */
    @Autowired
    public CourseStreakSettingsProvider(CourseStreakSettingsClient settingsClient,
            @Value("${app.courses.streak-settings-cache-ttl:PT10M}") Duration cacheTtl,
            @Value("${app.courses.streak-settings-refresh-failure-backoff:PT30S}") Duration refreshFailureBackoff,
            Clock configuredClock,
            @Value("${app.courses.streak-settings-max-age:PT24H}") Duration maximumAge) {
        if (refreshFailureBackoff.isNegative()) {
            throw new IllegalArgumentException(
                    "app.courses.streak-settings-refresh-failure-backoff must not be negative, came "
                            + refreshFailureBackoff);
        }
        if (maximumAge.isNegative() || maximumAge.isZero()) {
            throw new IllegalArgumentException("app.courses.streak-settings-max-age must be positive");
        }
        this.maxAge = maximumAge;
        this.client = settingsClient;
        this.ttl = cacheTtl;
        this.failureBackoff = refreshFailureBackoff.compareTo(cacheTtl) < 0 ? refreshFailureBackoff : cacheTtl;
        this.clock = configuredClock;
    }

    /**
     * Returns the settings of one course cohort, refreshing them only when the
     * cached value expired. A Courses outage serves the last known good value,
     * and fails closed when no usable snapshot exists.
     * @param courseCohortId course cohort identifier
     * @param organizationId organization that owns the course cohort
     * @return configured settings
     */
    public StreakSettings settingsFor(UUID courseCohortId, UUID organizationId) {
        CachedSettings current = cache.get(courseCohortId);
        Instant now = clock.instant();
        if (isReusable(current, now)) {
            return current.settings();
        }
        Object lock = cohortLocks.computeIfAbsent(courseCohortId, ignored -> new Object());
        synchronized (lock) {
            current = cache.get(courseCohortId);
            now = clock.instant();
            if (isReusable(current, now)) {
                return current.settings();
            }
            if (current != null && now.isBefore(current.retryAfter())) {
                throw new CourseServiceUnavailableException();
            }
            try {
                StreakSettings refreshed = client.fetch(courseCohortId, organizationId);
                if (refreshed == null) {
                    throw new CourseServiceUnavailableException();
                }
                // retryAfter is only a post-failure cooldown: a success sets none.
                cache.put(courseCohortId, new CachedSettings(refreshed, now.plus(ttl), now, now.plus(maxAge)));
                return refreshed;
            } catch (CourseServiceUnavailableException exception) {
                return fallback(courseCohortId, current, now, exception);
            }
        }
    }

    private boolean isReusable(CachedSettings settings, Instant now) {
        return settings != null && settings.settings() != null && now.isBefore(settings.validUntil())
                && (settings.expiresAt().isAfter(now) || settings.retryAfter().isAfter(now));
    }

    private StreakSettings fallback(
            UUID courseCohortId, CachedSettings current, Instant now, CourseServiceUnavailableException exception) {
        // A short pause: with no usable snapshot every closure of the cohort waits for it.
        Instant retryAfter = now.plus(failureBackoff);
        if (current == null || current.settings() == null || !clock.instant().isBefore(current.validUntil())) {
            cache.put(courseCohortId, new CachedSettings(null, now, retryAfter, now));
            throw exception;
        }
        LOGGER.atWarn()
                .setCause(exception)
                .log("Courses streak settings unavailable for course cohort {}; serving last-known-good settings",
                        courseCohortId);
        cache.put(courseCohortId, new CachedSettings(current.settings(), current.expiresAt(), retryAfter,
                current.validUntil()));
        return current.settings();
    }

    private record CachedSettings(
            StreakSettings settings,
            Instant expiresAt,
            Instant retryAfter,
            Instant validUntil) {
    }
}
