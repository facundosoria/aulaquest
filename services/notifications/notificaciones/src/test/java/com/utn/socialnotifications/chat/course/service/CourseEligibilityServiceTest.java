package com.utn.socialnotifications.chat.course.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.config.CourseCacheConfig;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caching behaviour of {@link CourseEligibilityService} (HU3/12, T08): the active courses of a user
 * are cached per user and evicted on demand.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/12 / T08 — Cached eligibility")
class CourseEligibilityServiceTest {

    @Autowired
    private CourseEligibilityService eligibility;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private CacheManager cacheManager;

    @Test
    @DisplayName("The active courses of a user are cached")
    void activeCoursesAreCached() {
        UUID userId = UUID.randomUUID();
        UUID courseId = activeCourse();
        enroll(courseId, userId);

        assertThat(eligibility.activeCoursesOf(userId)).containsExactly(courseId);

        Cache cache = cacheManager.getCache(CourseCacheConfig.ACTIVE_COURSES);
        assertThat(cache).isNotNull();
        assertThat(cache.get(userId)).isNotNull();
    }

    @Test
    @DisplayName("A later change is not seen until the cache is evicted")
    void theCacheIsServedUntilEvicted() {
        UUID userId = UUID.randomUUID();
        UUID first = activeCourse();
        enroll(first, userId);
        assertThat(eligibility.activeCoursesOf(userId)).containsExactly(first);

        UUID second = activeCourse();
        enroll(second, userId);
        assertThat(eligibility.activeCoursesOf(userId)).containsExactly(first);

        eligibility.evictAll();
        assertThat(eligibility.activeCoursesOf(userId)).containsExactlyInAnyOrder(first, second);
    }

    @Test
    @DisplayName("Evicting empties the cache")
    void evictingEmptiesTheCache() {
        UUID userId = UUID.randomUUID();
        enroll(activeCourse(), userId);
        eligibility.activeCoursesOf(userId);

        Cache cache = cacheManager.getCache(CourseCacheConfig.ACTIVE_COURSES);
        assertThat(cache).isNotNull();
        assertThat(cache.get(userId)).isNotNull();

        eligibility.evictAll();

        assertThat(cache.get(userId)).isNull();
    }

    private UUID activeCourse() {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        return courseId;
    }

    private void enroll(final UUID courseId, final UUID userId) {
        membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, userId,
                ParticipantRole.STUDENT, Instant.now()));
    }
}
