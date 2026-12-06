package com.utn.socialnotifications.bienestar.sync;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class WellbeingRoadmapSyncJobTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID OTHER_COURSE = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID CLASSMATE = UUID.randomUUID();
    private static final UUID ORGANIZATION = com.utn.socialnotifications.support.Organizations.ORG_A;
    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");

    private WellbeingSignalsRepository signalsRepository;
    private CourseProjectionRepository courseProjections;
    private WellbeingRoadmapSyncService syncService;

    @BeforeEach
    void setUp() {
        signalsRepository = mock(WellbeingSignalsRepository.class);
        courseProjections = mock(CourseProjectionRepository.class);
        syncService = mock(WellbeingRoadmapSyncService.class);
        when(courseProjections.findById(any())).thenAnswer(invocation ->
                Optional.of(new CourseProjection(invocation.getArgument(0), ORGANIZATION, CourseStatus.ACTIVE, NOW)));
    }

    @Test
    void doesNothingWhileDisabled() {
        new WellbeingRoadmapSyncJob(signalsRepository, courseProjections, syncService, false).sync();

        verifyNoInteractions(signalsRepository, syncService);
    }

    @Test
    void syncsEachCourseWithItsActiveStudents() {
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(
                new WellbeingSignals(STUDENT, COURSE, NOW), new WellbeingSignals(CLASSMATE, COURSE, NOW)));
        when(syncService.syncCourse(eq(COURSE), eq(ORGANIZATION), anyCollection()))
                .thenReturn(new WellbeingRoadmapSyncService.SyncResult(2, 0));

        job().sync();

        verify(syncService).syncCourse(COURSE, ORGANIZATION, Set.of(STUDENT, CLASSMATE));
    }

    @Test
    void skipsCoursesThatAreNotRunning() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, com.utn.socialnotifications.support.Organizations.ORG_A, CourseStatus.ARCHIVED, NOW)));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(
                new WellbeingSignals(STUDENT, COURSE, NOW)));

        job().sync();

        verify(syncService, never()).syncCourse(any(), any(), anyCollection());
    }

    @Test
    void skipsCoursesWithoutProjectionBecauseTheirOrganizationIsUnknown() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.empty());
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(
                new WellbeingSignals(STUDENT, COURSE, NOW)));

        job().sync();

        verify(syncService, never()).syncCourse(any(), any(), anyCollection());
    }

    @Test
    void stopsTheRunWhenRoadmapRefusesTheScope() {
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(
                new WellbeingSignals(STUDENT, COURSE, NOW), new WellbeingSignals(CLASSMATE, OTHER_COURSE, NOW)));
        when(syncService.syncCourse(any(), any(), anyCollection())).thenThrow(
                HttpClientErrorException.create(HttpStatus.FORBIDDEN, "forbidden", null, null, null));

        job().sync();

        verify(syncService, times(1)).syncCourse(any(), any(), anyCollection());
    }

    private WellbeingRoadmapSyncJob job() {
        return new WellbeingRoadmapSyncJob(signalsRepository, courseProjections, syncService, true);
    }
}
