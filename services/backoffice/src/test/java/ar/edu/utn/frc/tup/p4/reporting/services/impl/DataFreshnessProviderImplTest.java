package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataFreshnessProviderImplTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int THRESHOLD = 15;

    @Mock
    private IngestionStatsQuery ingestionStatsQuery;

    private DataFreshnessProviderImpl provider;

    @BeforeEach
    void setUp() {
        provider = new DataFreshnessProviderImpl(ingestionStatsQuery);
    }

    private static SourceIngestionStatsDto stats(String team, Long minutesAgo, int threshold) {
        return SourceIngestionStatsDto.builder()
                .sourceTeam(team)
                .lastEventAt(minutesAgo == null ? null : NOW.minusMinutes(minutesAgo))
                .minutesSinceLastEvent(minutesAgo)
                .stale(minutesAgo == null || minutesAgo > threshold)
                .thresholdMinutes(threshold)
                .build();
    }

    private void givenStats(SourceIngestionStatsDto... stats) {
        when(ingestionStatsQuery.findStatsForReport()).thenReturn(List.of(stats));
    }

    @Test
    @DisplayName("Every source within PAR-23: the report is fresh and dated by its oldest source")
    void freshnessOf_everySourceFresh_isFreshWithOldestLastEvent() {
        // GIVEN
        givenStats(stats("T02", 4L, THRESHOLD), stats("T03", 10L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "T02"));

        // THEN
        assertFalse(freshness.isStale());
        assertEquals(NOW.minusMinutes(10), freshness.getAsOf());
        assertEquals(THRESHOLD, freshness.getThresholdMinutes());
        assertEquals(List.of(FreshnessStatus.FRESH, FreshnessStatus.FRESH),
                freshness.getSources().stream().map(SourceFreshnessDto::getStatus).toList());
    }

    @Test
    @DisplayName("One stale source makes the whole report stale and is flagged")
    void freshnessOf_oneSourceStale_isStaleAndFlagsIt() {
        // GIVEN
        givenStats(stats("T02", 16L, THRESHOLD), stats("T03", 2L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "T02"));

        // THEN
        assertTrue(freshness.isStale());
        assertEquals(NOW.minusMinutes(16), freshness.getAsOf());
        SourceFreshnessDto t02 = freshness.getSources().get(1);
        assertEquals("T02", t02.getSourceTeam());
        assertEquals(FreshnessStatus.STALE, t02.getStatus());
        assertEquals(16L, t02.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("A source without an ingestion row is NO_EVENTS, the report is stale and does not fail")
    void freshnessOf_sourceWithoutIngestionRow_isNoEventsAndStale() {
        // GIVEN
        givenStats(stats("T03", 3L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "T02"));

        // THEN
        assertTrue(freshness.isStale());
        assertEquals(NOW.minusMinutes(3), freshness.getAsOf());
        SourceFreshnessDto t02 = freshness.getSources().get(1);
        assertEquals(FreshnessStatus.NO_EVENTS, t02.getStatus());
        assertNull(t02.getLastEventAt());
        assertNull(t02.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("A source whose row has no last event is NO_EVENTS too")
    void freshnessOf_rowWithoutLastEvent_isNoEvents() {
        // GIVEN
        givenStats(stats("T02", null, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T02"));

        // THEN
        assertTrue(freshness.isStale());
        assertNull(freshness.getAsOf());
        assertEquals(FreshnessStatus.NO_EVENTS, freshness.getSources().get(0).getStatus());
    }

    @Test
    @DisplayName("Mixed fresh and NO_EVENTS sources mark report STALE but preserve fresh asOf")
    void freshnessOf_mixedFreshAndNoEvents_isStaleAndPreservesFreshAsOf() {
        // GIVEN: T03 has fresh events, while T05 has no events in stats
        givenStats(stats("T03", 5L, THRESHOLD));

        // WHEN: Freshness is queried for both T03 and T05
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "T05"));

        // THEN: Report is STALE because T05 has no events, but asOf is preserved from T03
        assertTrue(freshness.isStale());
        assertEquals(NOW.minusMinutes(5), freshness.getAsOf());
        assertEquals(FreshnessStatus.FRESH, freshness.getSources().get(0).getStatus());
        assertEquals(FreshnessStatus.NO_EVENTS, freshness.getSources().get(1).getStatus());
    }

    @Test
    @DisplayName("All requested sources having NO_EVENTS returns null asOf")
    void freshnessOf_allSourcesNoEvents_returnsNullAsOf() {
        // GIVEN: Stats contains T03, but caller queries unknown teams T10 and T11
        givenStats(stats("T03", 5L, THRESHOLD));

        // WHEN: Freshness is queried for T10 and T11
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T10", "T11"));

        // THEN: Both are NO_EVENTS, report is STALE, asOf is null
        assertTrue(freshness.isStale());
        assertNull(freshness.getAsOf());
        assertEquals(2, freshness.getSources().size());
        assertEquals(FreshnessStatus.NO_EVENTS, freshness.getSources().get(0).getStatus());
        assertEquals(FreshnessStatus.NO_EVENTS, freshness.getSources().get(1).getStatus());
    }

    @Test
    @DisplayName("The threshold comes from the stats, so it always matches their stale flags")
    void freshnessOf_withStats_takesThresholdFromThemWithoutReadingPar23Again() {
        // GIVEN
        givenStats(stats("T03", 20L, 30));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03"));

        // THEN
        assertEquals(30, freshness.getThresholdMinutes());
        assertFalse(freshness.isStale());
        verify(ingestionStatsQuery, never()).freshnessThresholdMinutes();
    }

    @Test
    @DisplayName("Nothing ingested yet: every source is NO_EVENTS and PAR-23 is read directly")
    void freshnessOf_nothingIngested_readsPar23AndListsEverySourceWithoutEvents() {
        // GIVEN
        givenStats();
        when(ingestionStatsQuery.freshnessThresholdMinutes()).thenReturn(20);

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "T02"));

        // THEN
        assertTrue(freshness.isStale());
        assertNull(freshness.getAsOf());
        assertEquals(20, freshness.getThresholdMinutes());
        assertEquals(List.of(FreshnessStatus.NO_EVENTS, FreshnessStatus.NO_EVENTS),
                freshness.getSources().stream().map(SourceFreshnessDto::getStatus).toList());
    }

    @Test
    @DisplayName("Sources the report does not read from are left out")
    void freshnessOf_otherTeamsStale_areIgnored() {
        // GIVEN
        givenStats(stats("T03", 1L, THRESHOLD), stats("T05", 90L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03"));

        // THEN
        assertFalse(freshness.isStale());
        assertEquals(List.of("T03"), freshness.getSources().stream().map(SourceFreshnessDto::getSourceTeam).toList());
    }

    @Test
    @DisplayName("Declared teams are trimmed, deduplicated and kept in order")
    void freshnessOf_teamsWithBlanksAndRepeats_areNormalized() {
        // GIVEN
        givenStats(stats("T02", 1L, THRESHOLD), stats("T03", 1L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(Arrays.asList(" T03 ", "T02", "T03", " ", null));

        // THEN
        assertEquals(List.of("T03", "T02"),
                freshness.getSources().stream().map(SourceFreshnessDto::getSourceTeam).toList());
    }

    @Test
    @DisplayName("A team declared in lower case matches its stats, which are stored in upper case")
    void freshnessOf_lowerCaseTeam_matchesUpperCaseStats() {
        // GIVEN
        givenStats(stats("T03", 2L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("t03"));

        // THEN
        assertFalse(freshness.isStale());
        SourceFreshnessDto t03 = freshness.getSources().get(0);
        assertEquals("T03", t03.getSourceTeam());
        assertEquals(FreshnessStatus.FRESH, t03.getStatus());
    }

    @Test
    @DisplayName("The same team in different cases is listed once")
    void freshnessOf_sameTeamInDifferentCases_isDeduplicated() {
        // GIVEN
        givenStats(stats("T02", 1L, THRESHOLD), stats("T03", 1L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03", "t03", " t02 "));

        // THEN
        assertEquals(List.of("T03", "T02"),
                freshness.getSources().stream().map(SourceFreshnessDto::getSourceTeam).toList());
    }

    @Test
    @DisplayName("Duplicate stats rows for the same team keep the first one")
    void freshnessOf_duplicateStatsRows_keepsTheFirst() {
        // GIVEN: two rows for the same team, the newest one first
        givenStats(stats("T03", 1L, THRESHOLD), stats("T03", 30L, THRESHOLD));

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03"));

        // THEN: the first row wins, so the report stays fresh
        assertFalse(freshness.isStale());
        assertEquals(1, freshness.getSources().size());
        assertEquals(FreshnessStatus.FRESH, freshness.getSources().get(0).getStatus());
    }

    @Test
    @DisplayName("A report that declares no source is a programming error")
    void freshnessOf_noSources_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class, () -> provider.freshnessOf(null));
        assertThrows(IllegalArgumentException.class, () -> provider.freshnessOf(List.of()));
        assertThrows(IllegalArgumentException.class, () -> provider.freshnessOf(List.of("  ")));
        verifyNoInteractions(ingestionStatsQuery);
    }

    @Test
    @DisplayName("A single null team is a programming error too")
    void freshnessOf_onlyNullTeam_throwsIllegalArgument() {
        // GIVEN: a collection whose only element is null
        final List<String> teams = Arrays.asList((String) null);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> provider.freshnessOf(teams));
        verifyNoInteractions(ingestionStatsQuery);
    }

    @Test
    @DisplayName("A row with a last event but no elapsed minutes still reports its status")
    void freshnessOf_rowWithLastEventButNoMinutes_reportsStatus() {
        // GIVEN: the aggregated row has not computed the minutes yet
        final SourceIngestionStatsDto row = SourceIngestionStatsDto.builder()
                .sourceTeam("T03")
                .lastEventAt(NOW.minusMinutes(2))
                .minutesSinceLastEvent(null)
                .stale(false)
                .thresholdMinutes(THRESHOLD)
                .build();
        givenStats(row);

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(List.of("T03"));

        // THEN
        assertFalse(freshness.isStale());
        assertEquals(NOW.minusMinutes(2), freshness.getAsOf());
        SourceFreshnessDto t03 = freshness.getSources().get(0);
        assertEquals(FreshnessStatus.FRESH, t03.getStatus());
        assertNull(t03.getMinutesSinceLastEvent());
    }
}
