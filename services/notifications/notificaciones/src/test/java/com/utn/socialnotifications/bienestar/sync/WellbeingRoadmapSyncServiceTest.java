package com.utn.socialnotifications.bienestar.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthClient;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthException;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

class WellbeingRoadmapSyncServiceTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID ORGANIZATION = com.utn.socialnotifications.support.Organizations.ORG_A;
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID ROADMAP = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");
    private static final Instant GENERATED = Instant.parse("2026-10-22T11:59:00Z");

    private RoadmapHealthClient client;
    private WellbeingSignalService signalService;
    private WellbeingRoadmapSyncService service;

    @BeforeEach
    void setUp() {
        client = mock(RoadmapHealthClient.class);
        signalService = mock(WellbeingSignalService.class);
        service = new WellbeingRoadmapSyncService(client, signalService,
                Clock.fixed(NOW, ZoneOffset.UTC), 10);
    }

    @Test
    void storesTheExperienceFromTheSnapshot() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenReturn(snapshot(300L, GENERATED));

        WellbeingRoadmapSyncService.SyncResult result = service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT));

        assertEquals(1, result.synced());
        assertEquals(0, result.failed());
        verify(signalService).recordRankingSignal(STUDENT, COURSE, 300, null, 300, GENERATED);
    }

    @Test
    void aSnapshotWithoutExperienceDoesNotTouchTheRankingSignal() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenReturn(snapshot(null, GENERATED));

        service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT));

        verify(signalService, never()).recordRankingSignal(any(), any(), any(), any(), any(), any());
    }

    @Test
    void usesTheClockWhenTheSnapshotHasNoGenerationMoment() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenReturn(snapshot(10L, null));

        service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT));

        verify(signalService).recordRankingSignal(STUDENT, COURSE, 10, null, 10, NOW);
    }

    @Test
    void clampsExperienceAboveTheStoredRange() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenReturn(snapshot((long) Integer.MAX_VALUE + 1L, GENERATED));

        service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT));

        verify(signalService).recordRankingSignal(STUDENT, COURSE, Integer.MAX_VALUE, null,
                Integer.MAX_VALUE, GENERATED);
    }

    @Test
    void derivesTheCourseMedianAndPercentileFromTheWholeCohort() {
        UUID other = UUID.randomUUID();
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenReturn(snapshot(100L, GENERATED));
        when(client.getHealth(COURSE, ORGANIZATION, other)).thenReturn(snapshot(300L, GENERATED));
        WellbeingRoadmapSyncService twoStudentCohort = new WellbeingRoadmapSyncService(client, signalService,
                Clock.fixed(NOW, ZoneOffset.UTC), 2);

        twoStudentCohort.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT, other));

        verify(signalService).recordRankingSignal(STUDENT, COURSE, 100, 25, 200, GENERATED);
        verify(signalService).recordRankingSignal(other, COURSE, 300, 75, 200, GENERATED);
    }

    @Test
    void skipsAStudentWhoseSnapshotCannotBeRead() {
        UUID other = UUID.randomUUID();
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenThrow(new RoadmapHealthException("timeout"));
        when(client.getHealth(COURSE, ORGANIZATION, other)).thenReturn(snapshot(100L, GENERATED));

        WellbeingRoadmapSyncService.SyncResult result = service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT, other));

        assertEquals(1, result.synced());
        assertEquals(1, result.failed());
        verify(signalService, never()).recordRankingSignal(eq(STUDENT), any(), any(), any(), any(), any());
        verify(signalService).recordRankingSignal(other, COURSE, 100, null, 100, GENERATED);
    }

    @Test
    void aNotFoundOnlySkipsThatStudent() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenThrow(
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "not found", null, null, null));

        WellbeingRoadmapSyncService.SyncResult result = service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT));

        assertEquals(0, result.synced());
        assertEquals(1, result.failed());
    }

    @Test
    void anAuthorizationFailureStopsTheWholeCourse() {
        when(client.getHealth(COURSE, ORGANIZATION, STUDENT)).thenThrow(
                HttpClientErrorException.create(HttpStatus.FORBIDDEN, "forbidden", null, null, null));

        assertThrows(HttpClientErrorException.class,
                () -> service.syncCourse(COURSE, ORGANIZATION, List.of(STUDENT, UUID.randomUUID())));

        verify(signalService, never()).recordRankingSignal(any(), any(), any(), any(), any(), any());
        verify(client).getHealth(COURSE, ORGANIZATION, STUDENT);
    }

    private static RoadmapHealthResponse snapshot(final Long xp, final Instant generated) {
        return new RoadmapHealthResponse(STUDENT, COURSE, ROADMAP,
                new RoadmapHealthResponse.Progress(0, 0, 0.0),
                xp == null ? null : new RoadmapHealthResponse.Xp(xp, 1, 0L, null, null, false),
                null, null, generated);
    }
}
