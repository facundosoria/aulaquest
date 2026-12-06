package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeSnapshotFreshness")
class PracticeSnapshotFreshnessTest {

    private static final Instant NOW = Instant.parse("2026-11-06T12:00:00Z");

    private static final int THRESHOLD_MINUTES = 90;

    private static final int INGESTION_THRESHOLD_MINUTES = 15;

    private static final OffsetDateTime NOW_AT_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

    @Mock
    private PracticeCourseSummaryRepository summaryRepository;

    private PracticeSnapshotFreshness freshness;

    @BeforeEach
    void setUp() {
        freshness = new PracticeSnapshotFreshness(summaryRepository, Clock.fixed(NOW, ZoneOffset.UTC),
                THRESHOLD_MINUTES);
    }

    private static SourceFreshnessDto ingestionSource(String team, FreshnessStatus status, OffsetDateTime lastEvent) {
        return SourceFreshnessDto.builder().sourceTeam(team).status(status).lastEventAt(lastEvent).build();
    }

    private static DataFreshnessDto ingestion(boolean stale, SourceFreshnessDto... sources) {
        return DataFreshnessDto.builder().stale(stale).thresholdMinutes(INGESTION_THRESHOLD_MINUTES)
                .sources(List.of(sources)).build();
    }

    @Test
    @DisplayName("oldestSyncOf - platform view: the oldest refresh of the courses the scope can read")
    void oldestSyncOf_allCourses_isTheOldestRefresh() {
        // GIVEN
        OffsetDateTime oldest = NOW_AT_UTC.minusHours(5);
        when(summaryRepository.findOldestSyncedAt()).thenReturn(Optional.of(oldest));

        // WHEN
        Optional<OffsetDateTime> result = freshness.oldestSyncOf(ReportScope.all());

        // THEN
        assertEquals(Optional.of(oldest), result);
    }

    @Test
    @DisplayName("oldestSyncOf - one course: the refresh of that course, and nothing from the others")
    void oldestSyncOf_oneCourse_isTheRefreshOfThatCourse() {
        // GIVEN
        OffsetDateTime syncedAt = NOW_AT_UTC.minusMinutes(20);
        when(summaryRepository.findById("C-1")).thenReturn(Optional.of(
                new PracticeCourseSummary("C-1", UUID.randomUUID(), 10, 8, 2, syncedAt)));

        // WHEN
        Optional<OffsetDateTime> result = freshness.oldestSyncOf(ReportScope.ofCourse("C-1"));

        // THEN
        assertEquals(Optional.of(syncedAt), result);
    }

    @Test
    @DisplayName("oldestSyncOf - a course without counts has no refresh")
    void oldestSyncOf_courseWithoutCounts_isEmpty() {
        // GIVEN
        when(summaryRepository.findById("C-2")).thenReturn(Optional.empty());

        // WHEN / THEN
        assertTrue(freshness.oldestSyncOf(ReportScope.ofCourse("C-2")).isEmpty());
    }

    @Test
    @DisplayName("oldestSyncOf - joins the transaction of the scope instead of opening one")
    void oldestSyncOf_declaration_requiresTheTransactionOfTheScope() throws NoSuchMethodException {
        // GIVEN / WHEN
        Transactional transactional = PracticeSnapshotFreshness.class
                .getMethod("oldestSyncOf", ReportScope.class).getAnnotation(Transactional.class);

        // THEN
        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }

    @Test
    @DisplayName("freshnessOf - a recent refresh is fresh, even if no event of T05 ever arrived")
    void freshnessOf_recentRefreshWithoutEvents_isFresh() {
        // GIVEN: the Kafka ingestion of T05 is off, but the refresh ran 10 minutes ago
        OffsetDateTime syncedAt = NOW_AT_UTC.minusMinutes(10);

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(null, syncedAt);

        // THEN
        assertFalse(result.isStale());
        assertEquals(syncedAt, result.getAsOf());
        assertEquals(THRESHOLD_MINUTES, result.getThresholdMinutes());
        assertEquals(1, result.getSources().size());
        SourceFreshnessDto source = result.getSources().get(0);
        assertEquals("T05", source.getSourceTeam());
        assertEquals(FreshnessStatus.FRESH, source.getStatus());
        assertEquals(syncedAt, source.getLastEventAt());
        assertEquals(10L, source.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("freshnessOf - an old refresh is stale, however recent the events of T05 are")
    void freshnessOf_refreshFailingForDays_isStaleAndDatedByTheRefresh() {
        // GIVEN: the events of T05 keep arriving, but the last refresh was 3 days ago
        OffsetDateTime syncedAt = NOW_AT_UTC.minusDays(3);

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(null, syncedAt);

        // THEN: as_of is the refresh, never the last event
        assertTrue(result.isStale());
        assertEquals(syncedAt, result.getAsOf());
        SourceFreshnessDto source = result.getSources().get(0);
        assertEquals(FreshnessStatus.STALE, source.getStatus());
        assertEquals(3L * 24 * 60, source.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("freshnessOf - a refresh right on the threshold is still fresh")
    void freshnessOf_refreshOnTheThreshold_isFresh() {
        // GIVEN / WHEN
        DataFreshnessDto result = freshness.freshnessOf(null, NOW_AT_UTC.minusMinutes(THRESHOLD_MINUTES));

        // THEN
        assertFalse(result.isStale());
        assertEquals(FreshnessStatus.FRESH, result.getSources().get(0).getStatus());
    }

    @Test
    @DisplayName("freshnessOf - no course was ever refreshed: stale, with no instant")
    void freshnessOf_neverRefreshed_isStaleWithoutAnInstant() {
        // GIVEN / WHEN
        DataFreshnessDto result = freshness.freshnessOf(null, null);

        // THEN
        assertTrue(result.isStale());
        assertNull(result.getAsOf());
        SourceFreshnessDto source = result.getSources().get(0);
        assertEquals(FreshnessStatus.NO_EVENTS, source.getStatus());
        assertNull(source.getLastEventAt());
        assertNull(source.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("freshnessOf - mixed report: both sources, the oldest instant, and the ingestion threshold")
    void freshnessOf_mixedReport_keepsBothSourcesAndTheOldestInstant() {
        // GIVEN: events of T03 from 2 minutes ago, counts refreshed 40 minutes ago
        OffsetDateTime lastEvent = NOW_AT_UTC.minusMinutes(2);
        OffsetDateTime syncedAt = NOW_AT_UTC.minusMinutes(40);
        DataFreshnessDto others = ingestion(false, ingestionSource("T03", FreshnessStatus.FRESH, lastEvent));

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(others, syncedAt);

        // THEN
        assertFalse(result.isStale());
        assertEquals(syncedAt, result.getAsOf());
        assertEquals(INGESTION_THRESHOLD_MINUTES, result.getThresholdMinutes());
        assertEquals(List.of("T03", "T05"), result.getSources().stream().map(SourceFreshnessDto::getSourceTeam)
                .toList());
    }

    @Test
    @DisplayName("freshnessOf - mixed report: a stale refresh makes the whole report stale")
    void freshnessOf_mixedReportWithStaleRefresh_isStale() {
        // GIVEN: the events are fresh, the counts are 2 days old
        DataFreshnessDto others = ingestion(false,
                ingestionSource("T03", FreshnessStatus.FRESH, NOW_AT_UTC.minusMinutes(1)));

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(others, NOW_AT_UTC.minusDays(2));

        // THEN
        assertTrue(result.isStale());
        assertEquals(NOW_AT_UTC.minusDays(2), result.getAsOf());
    }

    @Test
    @DisplayName("freshnessOf - mixed report: a stale source of the events keeps it stale with a fresh refresh")
    void freshnessOf_mixedReportWithStaleEvents_isStale() {
        // GIVEN
        OffsetDateTime staleEvent = NOW_AT_UTC.minusHours(2);
        DataFreshnessDto others = ingestion(true, ingestionSource("T03", FreshnessStatus.STALE, staleEvent));

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(others, NOW_AT_UTC.minusMinutes(5));

        // THEN
        assertTrue(result.isStale());
        assertEquals(staleEvent, result.getAsOf());
        assertEquals(2, result.getSources().size());
    }

    @Test
    @DisplayName("freshnessOf - events freshness without sources does not break the join")
    void freshnessOf_othersWithoutSources_onlyHasTheSnapshotSource() {
        // GIVEN
        DataFreshnessDto others = DataFreshnessDto.builder().thresholdMinutes(INGESTION_THRESHOLD_MINUTES).build();

        // WHEN
        DataFreshnessDto result = freshness.freshnessOf(others, NOW_AT_UTC.minusMinutes(1));

        // THEN
        assertEquals(1, result.getSources().size());
        verifyNoInteractions(summaryRepository);
    }
}
