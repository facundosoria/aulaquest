package com.utn.socialnotifications.chat.course.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks the eligibility query against its budget once warmed (HU3/12, T08, CA: successive queries
 * stay under 30 ms).
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/12 / T08 — Eligibility latency budget")
class CourseEligibilityPerformanceTest {

    /** Courses the two users share. */
    private static final int COURSE_COUNT = 10;

    /** Calls discarded first, so the cache and the JIT are warm. */
    private static final int WARM_UP_RUNS = 5;

    /** Measured calls, averaged. */
    private static final int MEASURED_RUNS = 100;

    /** Budget for one cached eligibility check, in milliseconds. */
    private static final long BUDGET_MS = 30L;

    @Autowired
    private CourseProjectionService projectionService;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    /** Course states and memberships seeded for the measurement. */
    private UUID firstUserId;

    /** The other user, sharing every seeded course. */
    private UUID secondUserId;

    @BeforeEach
    void seedSharedActiveCourses() {
        firstUserId = UUID.randomUUID();
        secondUserId = UUID.randomUUID();
        for (int i = 0; i < COURSE_COUNT; i++) {
            final UUID courseId = UUID.randomUUID();
            courseRepository.save(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
            membershipRepository.save(new CourseMembershipProjection(courseId, firstUserId,
                    ParticipantRole.STUDENT, Instant.now()));
            membershipRepository.save(new CourseMembershipProjection(courseId, secondUserId,
                    ParticipantRole.STUDENT, Instant.now()));
        }
        courseRepository.flush();
    }

    @Test
    @DisplayName("A warmed eligibility check stays under 30 ms")
    void warmedEligibilityStaysUnderTheBudget() {
        assertThat(projectionService.commonActiveCourses(firstUserId, secondUserId))
                .hasSize(COURSE_COUNT);
        for (int i = 0; i < WARM_UP_RUNS; i++) {
            projectionService.commonActiveCourses(firstUserId, secondUserId);
        }

        final long start = System.nanoTime();
        for (int i = 0; i < MEASURED_RUNS; i++) {
            projectionService.commonActiveCourses(firstUserId, secondUserId);
        }
        final double averageMillis = (System.nanoTime() - start) / 1_000_000.0 / MEASURED_RUNS;

        assertThat(averageMillis).isLessThan(BUDGET_MS);
    }
}
