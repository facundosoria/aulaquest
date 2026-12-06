package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.BusinessTimeZone;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Current cohort cutoff of a course (Task #9331): the Cursos
 * {@code end_date} is inclusive, so publications end at 00:00 of the next
 * day in America/Argentina/Buenos_Aires. The instant is returned as a
 * {@link LocalDateTime} in the zone of the application {@link Clock}, the
 * zone every publication timestamp uses. Failures are closed, never
 * unlimited.
 */
@Component
public class CohortCutoffResolver {

    /**
     * Default cache TTL for cohort cutoff resolution (60 seconds).
     */
    private static final long DEFAULT_CACHE_TTL_SECONDS = 60;

    /**
     * Cache TTL for cohort cutoff resolution; zero or negative disables the
     * cache, so every call asks Cursos.
     */
    private final Duration cacheTtl;

    /**
     * Cursos client; the course id of Mercado is the cohort id.
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * Application time source; used for cache expiration and zone conversion.
     */
    private final Clock clock;

    /**
     * In-memory cache for cohort end dates, keyed by caller organization and
     * course ID: Cursos resolves the cohort per organization, so an entry of
     * one organization must never answer another.
     */
    private final Map<String, CachedCutoff> cache = new ConcurrentHashMap<>();

    /**
     * Cached cohort end date entry.
     *
     * @param endDate cohort end date from Cursos
     * @param expiresAt instant when this cache entry expires
     */
    private record CachedCutoff(LocalDate endDate, Instant expiresAt) {
    }

    /**
     * Constructs the resolver.
     *
     * @param client Cursos client
     * @param appClock application clock
     */
    public CohortCutoffResolver(CourseCohortClient client, Clock appClock) {
        this(client, appClock, DEFAULT_CACHE_TTL_SECONDS);
    }

    /**
     * Constructs the resolver with an explicit cache TTL.
     *
     * @param client Cursos client
     * @param appClock application clock
     * @param cacheTtlSeconds seconds a cutoff stays cached; zero or negative
     *        disables the cache
     */
    @Autowired
    public CohortCutoffResolver(CourseCohortClient client, Clock appClock,
            @Value("${market.course.cutoff-cache-ttl-seconds:" + DEFAULT_CACHE_TTL_SECONDS + "}")
            long cacheTtlSeconds) {
        this.courseCohortClient = client;
        this.clock = appClock;
        this.cacheTtl = Duration.ofSeconds(Math.max(0, cacheTtlSeconds));
    }

    /**
     * Resolves the current cutoff of a course from its cohort end date.
     * Uses a short in-memory cache to avoid redundant REST calls to Cursos.
     *
     * @param courseId course id of Mercado (the Cursos cohort id)
     * @return exclusive cutoff in the application clock's zone
     * @throws CourseMarketDisabledException when the cohort is missing or
     *         not active: nothing can be sold
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         when Cursos gave no valid end date
     */
    public LocalDateTime currentCutoff(String courseId) {
        Instant now = clock.instant();
        String key = GatewayCourseCohortClient.callerOrganization().orElse("") + "/" + courseId;
        boolean caching = !cacheTtl.isZero();
        CachedCutoff cached = caching ? cache.get(key) : null;
        LocalDate endDate;
        if (cached != null && now.isBefore(cached.expiresAt())) {
            endDate = cached.endDate();
        } else {
            endDate = courseCohortClient.findCohortEndDate(courseId)
                    .orElseThrow(() -> new CourseMarketDisabledException(courseId));
            if (caching) {
                cache.put(key, new CachedCutoff(endDate, now.plus(cacheTtl)));
            }
        }
        return endDate.plusDays(1).atStartOfDay(BusinessTimeZone.ZONE)
                .withZoneSameInstant(clock.getZone())
                .toLocalDateTime();
    }
}
