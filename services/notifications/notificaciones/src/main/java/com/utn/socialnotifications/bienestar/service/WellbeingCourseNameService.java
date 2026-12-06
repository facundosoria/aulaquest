package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.port.CourseNamePort;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Resolves and caches the visible course name used by the wellbeing messages.
 *
 * <p>The name is decoration: when Courses cannot answer, the caller's fallback is used and the
 * message is still delivered.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCourseNameService {

    /** Name used when neither Courses nor the caller provides one. */
    public static final String FALLBACK = "tu curso";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingCourseNameService.class);

    /** How long a resolved name stays cached. */
    private static final Duration CACHE_TTL = Duration.ofHours(1);

    /** Course name source. */
    private final CourseNamePort courseName;

    /** Clock. */
    private final Clock clock;

    /** Cached names by course. */
    private final ConcurrentMap<UUID, CachedName> cache = new ConcurrentHashMap<>();

    /**
     * Creates the service.
     *
     * @param namePort course name source.
     * @param serviceClock clock.
     */
    public WellbeingCourseNameService(final CourseNamePort namePort, final Clock serviceClock) {
        this.courseName = Objects.requireNonNull(namePort, "namePort must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
    }

    /**
     * Returns the visible name of one course.
     *
     * @param courseId course identifier.
     * @param organizationId organization that owns the course, or null when the course is not projected yet.
     * @param fallback name used when Courses cannot answer.
     * @return visible name, or the fallback.
     */
    public String nameFor(final UUID courseId, final UUID organizationId, final String fallback) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        final Instant now = clock.instant();
        final CachedName cached = cache.get(courseId);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.name();
        }
        if (organizationId == null) {
            return fallback == null || fallback.isBlank() ? FALLBACK : fallback;
        }
        try {
            final Optional<String> resolved = courseName.courseName(courseId, organizationId);
            if (resolved.isPresent()) {
                cache.put(courseId, new CachedName(resolved.get(), now.plus(CACHE_TTL)));
                return resolved.get();
            }
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Course name of {} is unavailable: {}", courseId, unavailable.getMessage());
        }
        return fallback == null || fallback.isBlank() ? FALLBACK : fallback;
    }

    /**
     * Cached name with its expiration.
     *
     * @param name visible name.
     * @param expiresAt expiration moment.
     */
    private record CachedName(String name, Instant expiresAt) {
    }
}
