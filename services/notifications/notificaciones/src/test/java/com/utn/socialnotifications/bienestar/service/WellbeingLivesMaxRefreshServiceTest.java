package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class WellbeingLivesMaxRefreshServiceTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID OTHER_COURSE = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final UUID OTHER_ORGANIZATION = Organizations.ORG_B;
    private static final Instant NOW = Instant.parse("2026-10-27T06:00:00Z");

    private WellbeingLivesLimitService livesLimitService;
    private WellbeingSignalService signalService;
    private WellbeingSignalsRepository signalsRepository;
    private CourseProjectionService courseProjectionService;
    private WellbeingLivesMaxRefreshService service;

    @BeforeEach
    void setUp() {
        livesLimitService = mock(WellbeingLivesLimitService.class);
        signalService = mock(WellbeingSignalService.class);
        signalsRepository = mock(WellbeingSignalsRepository.class);
        courseProjectionService = mock(CourseProjectionService.class);
        service = new WellbeingLivesMaxRefreshService(livesLimitService, signalService,
                signalsRepository, courseProjectionService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void refreshesTheCeilingOfOneCourse() {
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        when(signalService.refreshLivesMaxForCourse(COURSE, 5, NOW)).thenReturn(2);

        assertTrue(service.refreshCourse(COURSE, ORGANIZATION));

        InOrder order = inOrder(livesLimitService);
        order.verify(livesLimitService).invalidate(COURSE, ORGANIZATION);
        order.verify(livesLimitService).maxLives(COURSE, ORGANIZATION);
        verify(signalService).refreshLivesMaxForCourse(COURSE, 5, NOW);
    }

    @Test
    void doesNotTouchSignalsWhenCoursesCannotAnswer() {
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.empty());

        assertFalse(service.refreshCourse(COURSE, ORGANIZATION));

        verifyNoInteractions(signalService);
    }

    @Test
    void refreshesEachCourseOnceInAFullRun() {
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of(COURSE, OTHER_COURSE));
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.of(ORGANIZATION));
        when(courseProjectionService.ownerOf(OTHER_COURSE)).thenReturn(Optional.of(OTHER_ORGANIZATION));
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        when(livesLimitService.maxLives(OTHER_COURSE, OTHER_ORGANIZATION)).thenReturn(Optional.of(3));
        when(signalService.refreshLivesMaxForCourse(COURSE, 5, NOW)).thenReturn(2);
        when(signalService.refreshLivesMaxForCourse(OTHER_COURSE, 3, NOW)).thenReturn(1);

        assertEquals(2, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verify(signalService).refreshLivesMaxForCourse(COURSE, 5, NOW);
        verify(signalService).refreshLivesMaxForCourse(OTHER_COURSE, 3, NOW);
    }

    @Test
    void aFailedCourseDoesNotStopTheFullRun() {
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of(COURSE, OTHER_COURSE));
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.of(ORGANIZATION));
        when(courseProjectionService.ownerOf(OTHER_COURSE)).thenReturn(Optional.of(OTHER_ORGANIZATION));
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.empty());
        when(livesLimitService.maxLives(OTHER_COURSE, OTHER_ORGANIZATION)).thenReturn(Optional.of(3));

        assertEquals(1, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verify(signalService, never()).refreshLivesMaxForCourse(COURSE, 5, NOW);
        verify(signalService).refreshLivesMaxForCourse(OTHER_COURSE, 3, NOW);
    }

    @Test
    void anExceptionInOneCourseDoesNotStopTheFullRun() {
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of(COURSE, OTHER_COURSE));
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.of(ORGANIZATION));
        when(courseProjectionService.ownerOf(OTHER_COURSE)).thenReturn(Optional.of(OTHER_ORGANIZATION));
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        when(livesLimitService.maxLives(OTHER_COURSE, OTHER_ORGANIZATION)).thenReturn(Optional.of(3));
        when(signalService.refreshLivesMaxForCourse(COURSE, 5, NOW))
                .thenThrow(new IllegalStateException("database down"));
        when(signalService.refreshLivesMaxForCourse(OTHER_COURSE, 3, NOW)).thenReturn(1);

        assertEquals(1, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verify(signalService).refreshLivesMaxForCourse(OTHER_COURSE, 3, NOW);
    }

    @Test
    void aCourseWithoutProjectionIsSkipped() {
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of(COURSE));
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.empty());

        assertEquals(0, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verifyNoInteractions(livesLimitService, signalService);
    }

    @Test
    void anEmptyPlatformDoesNothing() {
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of());

        assertEquals(0, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verifyNoInteractions(signalService);
    }

    @Test
    void refreshesMultipleCoursesConcurrently() {
        final List<UUID> courseBatch = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            final UUID id = UUID.randomUUID();
            courseBatch.add(id);
            when(courseProjectionService.ownerOf(id)).thenReturn(Optional.of(ORGANIZATION));
            when(livesLimitService.maxLives(id, ORGANIZATION)).thenReturn(Optional.of(5));
            when(signalService.refreshLivesMaxForCourse(id, 5, NOW)).thenReturn(1);
        }
        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(courseBatch);

        assertEquals(12, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        for (final UUID id : courseBatch) {
            verify(signalService).refreshLivesMaxForCourse(id, 5, NOW);
        }
    }

    @Test
    void httpFailureInOneCourseDoesNotHaltOtherCourses() {
        final UUID failingCourse = UUID.randomUUID();
        final UUID healthyCourse1 = UUID.randomUUID();
        final UUID healthyCourse2 = UUID.randomUUID();

        when(signalsRepository.findDistinctActiveCourseIds())
                .thenReturn(List.of(failingCourse, healthyCourse1, healthyCourse2));

        when(courseProjectionService.ownerOf(failingCourse)).thenReturn(Optional.of(ORGANIZATION));
        when(courseProjectionService.ownerOf(healthyCourse1)).thenReturn(Optional.of(ORGANIZATION));
        when(courseProjectionService.ownerOf(healthyCourse2)).thenReturn(Optional.of(ORGANIZATION));

        when(livesLimitService.maxLives(failingCourse, ORGANIZATION))
                .thenThrow(new RuntimeException("504 Gateway Timeout connecting to Courses microservice"));
        when(livesLimitService.maxLives(healthyCourse1, ORGANIZATION)).thenReturn(Optional.of(5));
        when(livesLimitService.maxLives(healthyCourse2, ORGANIZATION)).thenReturn(Optional.of(5));

        when(signalService.refreshLivesMaxForCourse(healthyCourse1, 5, NOW)).thenReturn(3);
        when(signalService.refreshLivesMaxForCourse(healthyCourse2, 5, NOW)).thenReturn(2);

        assertEquals(2, service.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verify(signalService).refreshLivesMaxForCourse(healthyCourse1, 5, NOW);
        verify(signalService).refreshLivesMaxForCourse(healthyCourse2, 5, NOW);
        verify(signalService, never()).refreshLivesMaxForCourse(failingCourse, 5, NOW);
    }

    @Test
    void supportsCustomExecutorInjection() {
        WellbeingLivesMaxRefreshService customService = new WellbeingLivesMaxRefreshService(
                livesLimitService, signalService, signalsRepository, courseProjectionService,
                Clock.fixed(NOW, ZoneOffset.UTC), Executors.newSingleThreadExecutor());

        when(signalsRepository.findDistinctActiveCourseIds()).thenReturn(List.of(COURSE));
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.of(ORGANIZATION));
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        when(signalService.refreshLivesMaxForCourse(COURSE, 5, NOW)).thenReturn(2);

        assertEquals(1, customService.refreshAll());

        verify(signalsRepository).findDistinctActiveCourseIds();
        verify(signalsRepository, never()).findByActiveTrue();
        verify(signalService).refreshLivesMaxForCourse(COURSE, 5, NOW);
    }
}
