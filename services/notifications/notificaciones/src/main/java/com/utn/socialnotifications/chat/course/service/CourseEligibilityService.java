package com.utn.socialnotifications.chat.course.service;

import com.utn.socialnotifications.chat.course.config.CourseCacheConfig;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Cached query of the courses a user is active in (HU3/12, T08).
 *
 * <p>This lives in its own bean, apart from {@code CourseProjectionService}, on purpose: Spring's
 * cache interceptor only applies across bean boundaries, so a {@code commonActiveCourses} that
 * called a cached method of the same class would silently bypass the cache. Every direct-chat
 * eligibility check goes through here and stays under the 30 ms budget.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseEligibilityService {

    /** Memberships and roles. */
    private final CourseMembershipProjectionRepository membershipRepository;

    /** Course states. */
    private final CourseProjectionRepository courseRepository;

    /**
     * Creates the service.
     *
     * @param memberships membership projection repository.
     * @param courses course projection repository.
     */
    public CourseEligibilityService(final CourseMembershipProjectionRepository memberships,
                                    final CourseProjectionRepository courses) {
        this.membershipRepository = memberships;
        this.courseRepository = courses;
    }

    /**
     * Lists the courses a user is active in, that is, with an active membership and a course in
     * {@code ACTIVE}.
     *
     * @param userId user identifier.
     * @return course identifiers, cached per user.
     */
    @Cacheable(cacheNames = CourseCacheConfig.ACTIVE_COURSES, key = "#userId")
    public List<UUID> activeCoursesOf(final UUID userId) {
        final List<UUID> memberships = membershipRepository.findByUserIdAndActiveTrue(userId)
                .stream()
                .map(CourseMembershipProjection::getCourseId)
                .distinct()
                .toList();
        final List<UUID> active = new ArrayList<>();
        if (memberships.isEmpty()) {
            return active;
        }
        for (final CourseProjection course : courseRepository.findAllById(memberships)) {
            if (course.getStatus().isActive()) {
                active.add(course.getCourseId());
            }
        }
        return active;
    }

    /**
     * Empties the cache. Called whenever the projection changes, so the next eligibility check
     * recomputes from the database (HU3/12, T08, business rules BR-01 and BR-02).
     */
    @CacheEvict(cacheNames = CourseCacheConfig.ACTIVE_COURSES, allEntries = true)
    public void evictAll() {
        // The cache interceptor does the work; the method body is intentionally empty.
    }
}
