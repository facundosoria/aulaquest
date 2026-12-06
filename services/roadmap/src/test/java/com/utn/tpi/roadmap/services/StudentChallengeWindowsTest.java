package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.services.StudentChallengeWindows.ResolvedChallenge;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The effective availability of a challenge is the intersection of three layers:
 * the Courses restriction, the section dates and the node dates.
 */
class StudentChallengeWindowsTest {

    private static final Instant T1 = Instant.parse("2026-03-01T00:00:00Z");

    private static final Instant T2 = Instant.parse("2026-03-10T00:00:00Z");

    private static final Instant T3 = Instant.parse("2026-03-20T00:00:00Z");

    private static final Instant T4 = Instant.parse("2026-03-30T00:00:00Z");

    private static SectionResponse section(Instant from, Instant until) {
        SectionResponse section = mock(SectionResponse.class);
        when(section.availableFrom()).thenReturn(from);
        when(section.availableUntil()).thenReturn(until);
        return section;
    }

    private static NodeRequest node(Instant from, Instant until) {
        NodeRequest node = mock(NodeRequest.class);
        when(node.availableFrom()).thenReturn(from);
        when(node.availableUntil()).thenReturn(until);
        return node;
    }

    @Test
    @DisplayName("without a Courses window the roadmap window is section and node intersected")
    void roadmapOnly() {
        AvailabilityWindow window = StudentChallengeWindows.effectiveWindow(section(T1, T4), node(T2, T3), null);

        assertEquals(new AvailabilityWindow(T2, T3), window);
    }

    @Test
    @DisplayName("the Courses window narrows the roadmap window")
    void coursesNarrows() {
        AvailabilityWindow courses = new AvailabilityWindow(T2, T4);

        AvailabilityWindow window = StudentChallengeWindows.effectiveWindow(section(T1, T3), node(null, null), courses);

        assertEquals(new AvailabilityWindow(T2, T3), window);
    }

    @Test
    @DisplayName("an unbounded Courses window leaves the roadmap window untouched")
    void unboundedCoursesKeepsRoadmap() {
        AvailabilityWindow window = StudentChallengeWindows.effectiveWindow(section(T1, T2), node(null, null),
                new AvailabilityWindow(null, null));

        assertEquals(new AvailabilityWindow(T1, T2), window);
    }

    @Test
    @DisplayName("emptyWindow is true only when both bounds exist and opening is not before closing")
    void emptyWindowDetection() {
        assertTrue(challengeWith(new AvailabilityWindow(T3, T2)).emptyWindow());
        assertTrue(challengeWith(new AvailabilityWindow(T2, T2)).emptyWindow());
        assertFalse(challengeWith(new AvailabilityWindow(T2, T3)).emptyWindow());
        assertFalse(challengeWith(new AvailabilityWindow(null, T2)).emptyWindow());
        assertFalse(challengeWith(new AvailabilityWindow(T2, null)).emptyWindow());
    }

    @Test
    void individualExtensionReplacesLocalDatesButKeepsCoursesLimits() {
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder().availableUntil(T4).build();
        AvailabilityWindow window = StudentChallengeWindows.effectiveWindow(section(T2, T2), node(T3, T3),
                new AvailabilityWindow(T1, T3), exception);
        assertEquals(new AvailabilityWindow(T1, T3), window);
    }

    @Test
    void retryOnlyExceptionKeepsTheOriginalWindow() {
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder().allowedRetries(4).build();
        assertEquals(new AvailabilityWindow(T2, T3), StudentChallengeWindows.effectiveWindow(
                section(T1, T4), node(T2, T3), null, exception));
    }

    @Test
    void individualExtensionWithoutCoursesHasOnlyItsOwnDeadline() {
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder().availableUntil(T4).build();
        assertEquals(new AvailabilityWindow(null, T4), StudentChallengeWindows.effectiveWindow(
                section(T1, T2), node(T2, T3), null, exception));
    }

    private static ResolvedChallenge challengeWith(AvailabilityWindow window) {
        return new ResolvedChallenge(UUID.randomUUID(), mock(SectionResponse.class), mock(NodeResponse.class), window);
    }
}
