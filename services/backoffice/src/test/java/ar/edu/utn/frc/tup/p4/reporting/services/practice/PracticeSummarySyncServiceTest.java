package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.practice.PracticeSummaryResponse;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeSummarySyncService")
class PracticeSummarySyncServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final Instant NOW = Instant.parse("2026-11-05T12:00:00Z");

    @Mock
    private PracticeSummaryStore store;

    @Mock
    private PracticeSummaryFetcher fetcher;

    private PracticeSummarySyncService service;

    @BeforeEach
    void setUp() {
        service = new PracticeSummarySyncService(store, fetcher, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static CourseOrganization course(String courseId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(courseId);
        course.setOrganizationId(ORGANIZATION);
        return course;
    }

    private static PracticeSummaryResponse.Attempts attempts(int total, int submitted, int late) {
        PracticeSummaryResponse.Attempts attempts = new PracticeSummaryResponse.Attempts();
        attempts.setTotal(total);
        attempts.setSubmitted(submitted);
        attempts.setLate(late);
        return attempts;
    }

    @Test
    @DisplayName("refreshAll - stores the courses that answer, drops the ones without attempts and skips the rest")
    void refreshAll_mixedAnswers_storesDropsAndSkips() {
        // GIVEN
        PracticeSummaryResponse.Attempts counters = attempts(10, 8, 2);
        when(store.coursesToRefresh()).thenReturn(List.of(course("C-1"), course("C-2"), course("C-3")));
        when(fetcher.fetch("C-1", ORGANIZATION)).thenReturn(PracticeSummaryFetch.found(counters));
        when(fetcher.fetch("C-2", ORGANIZATION)).thenReturn(PracticeSummaryFetch.noData());
        when(fetcher.fetch("C-3", ORGANIZATION)).thenReturn(PracticeSummaryFetch.skip());

        // WHEN
        PracticeSummarySyncService.SyncReport report = service.refreshAll();

        // THEN
        assertEquals(new PracticeSummarySyncService.SyncReport(3, 1, 1, 1, false), report);
        verify(store).save("C-1", ORGANIZATION, counters, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        verify(store).remove("C-2");
        verify(store, never()).save(eq("C-3"), any(), any(), any());
    }

    @Test
    @DisplayName("refreshAll - a course that cannot be read keeps its last stored counts")
    void refreshAll_skippedCourse_keepsItsStoredSnapshot() {
        // GIVEN: Practicals answered something it cannot trust (an empty body, a missing counter)
        when(store.coursesToRefresh()).thenReturn(List.of(course("C-1")));
        when(fetcher.fetch("C-1", ORGANIZATION)).thenReturn(PracticeSummaryFetch.skip());

        // WHEN
        PracticeSummarySyncService.SyncReport report = service.refreshAll();

        // THEN: neither replaced nor deleted
        assertEquals(new PracticeSummarySyncService.SyncReport(1, 0, 0, 1, false), report);
        verify(store, never()).remove(any());
        verify(store, never()).save(any(), any(), any(), any());
    }

    @Test
    @DisplayName("refreshAll - a peer that fails every course ends the run at once")
    void refreshAll_peerRejectsTheService_stopsAskingTheNextCourses() {
        // GIVEN
        when(store.coursesToRefresh()).thenReturn(List.of(course("C-1"), course("C-2")));
        when(fetcher.fetch("C-1", ORGANIZATION)).thenReturn(PracticeSummaryFetch.stop());

        // WHEN
        PracticeSummarySyncService.SyncReport report = service.refreshAll();

        // THEN: the second course is never asked and nothing was stored
        assertTrue(report.stopped());
        assertEquals(0, report.stored());
        verify(fetcher, never()).fetch("C-2", ORGANIZATION);
        verify(store, never()).save(any(), any(), any(), any());
    }

    @Test
    @DisplayName("refreshAll - no known course: nothing is asked")
    void refreshAll_noCourses_asksNothing() {
        // GIVEN
        when(store.coursesToRefresh()).thenReturn(List.of());

        // WHEN
        PracticeSummarySyncService.SyncReport report = service.refreshAll();

        // THEN
        assertEquals(new PracticeSummarySyncService.SyncReport(0, 0, 0, 0, false), report);
        assertFalse(report.stopped());
        verify(fetcher, never()).fetch(any(), any());
    }
}
