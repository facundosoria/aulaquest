package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.FreshnessStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.SourceFreshnessDto;
import ar.edu.utn.frc.tup.p4.reporting.services.DataFreshnessProvider;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.ReadModelProjector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ReadModelFreshnessProviderImpl")
class ReadModelFreshnessProviderImplTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 10, 4, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int THRESHOLD = 15;
    private static final List<String> TEAMS = List.of("T03", "T02");

    @Mock
    private DataFreshnessProvider dataFreshnessProvider;

    @Mock
    private ReadModelProjector readModelProjector;

    private ReadModelFreshnessProviderImpl provider;

    @BeforeEach
    void setUp() {
        provider = new ReadModelFreshnessProviderImpl(dataFreshnessProvider, readModelProjector);
    }

    private static SourceFreshnessDto source(String team, FreshnessStatus status, Long minutesAgo) {
        return SourceFreshnessDto.builder()
                .sourceTeam(team)
                .status(status)
                .lastEventAt(minutesAgo == null ? null : NOW.minusMinutes(minutesAgo))
                .minutesSinceLastEvent(minutesAgo)
                .build();
    }

    private void givenIngestion(SourceFreshnessDto... sources) {
        when(dataFreshnessProvider.freshnessOf(TEAMS)).thenReturn(DataFreshnessDto.builder()
                .asOf(NOW.minusMinutes(2))
                .stale(false)
                .thresholdMinutes(THRESHOLD)
                .sources(List.of(sources))
                .build());
    }

    private void givenWaiting(String team, long minutesAgo) {
        when(readModelProjector.oldestUnprojectedEvent(team, NOW))
                .thenReturn(Optional.of(NOW.minusMinutes(minutesAgo)));
    }

    private void givenCaughtUp(String team) {
        when(readModelProjector.oldestUnprojectedEvent(team, NOW)).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("Projections caught up: the read model is as fresh as the ingestion")
    void freshnessOf_projectionsCaughtUp_keepsIngestionFreshness() {
        // GIVEN
        SourceFreshnessDto t03 = source("T03", FreshnessStatus.FRESH, 2L);
        SourceFreshnessDto t02 = source("T02", FreshnessStatus.FRESH, 5L);
        givenIngestion(t03, t02);
        givenCaughtUp("T03");
        givenCaughtUp("T02");

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(TEAMS, NOW);

        // THEN
        assertFalse(freshness.isStale());
        assertEquals(NOW.minusMinutes(5), freshness.getAsOf());
        assertSame(t03, freshness.getSources().get(0));
        assertSame(t02, freshness.getSources().get(1));
    }

    @Test
    @DisplayName("A projection behind more than PAR-23 makes the report stale while its source keeps publishing")
    void freshnessOf_projectionBehindThreshold_isStaleAndDatedByTheWaitingEvent() {
        // GIVEN
        givenIngestion(source("T03", FreshnessStatus.FRESH, 1L), source("T02", FreshnessStatus.FRESH, 3L));
        givenWaiting("T03", 20);
        givenCaughtUp("T02");

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(TEAMS, NOW);

        // THEN
        assertTrue(freshness.isStale());
        assertEquals(NOW.minusMinutes(20), freshness.getAsOf());
        SourceFreshnessDto t03 = freshness.getSources().get(0);
        assertEquals(FreshnessStatus.STALE, t03.getStatus());
        assertEquals(NOW.minusMinutes(20), t03.getLastEventAt());
        assertEquals(20L, t03.getMinutesSinceLastEvent());
        assertEquals(FreshnessStatus.FRESH, freshness.getSources().get(1).getStatus());
    }

    @Test
    @DisplayName("A projection behind within PAR-23 keeps the source fresh, dated by what it holds")
    void freshnessOf_projectionBehindWithinThreshold_staysFresh() {
        // GIVEN
        givenIngestion(source("T03", FreshnessStatus.FRESH, 1L), source("T02", FreshnessStatus.FRESH, 3L));
        givenWaiting("T03", 2);
        givenCaughtUp("T02");

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(TEAMS, NOW);

        // THEN
        assertFalse(freshness.isStale());
        SourceFreshnessDto t03 = freshness.getSources().get(0);
        assertEquals(FreshnessStatus.FRESH, t03.getStatus());
        assertEquals(NOW.minusMinutes(2), t03.getLastEventAt());
        assertEquals(2L, t03.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Exactly PAR-23 minutes behind is still fresh, one more is stale")
    void withProjectionLag_atAndPastThreshold_followsTheIngestionBoundary() {
        // GIVEN
        SourceFreshnessDto fresh = source("T03", FreshnessStatus.FRESH, 1L);

        // WHEN
        SourceFreshnessDto atThreshold = ReadModelFreshnessProviderImpl.withProjectionLag(
                fresh, NOW.minusMinutes(THRESHOLD), THRESHOLD, NOW);
        SourceFreshnessDto pastThreshold = ReadModelFreshnessProviderImpl.withProjectionLag(
                fresh, NOW.minusMinutes(THRESHOLD + 1L), THRESHOLD, NOW);

        // THEN
        assertEquals(FreshnessStatus.FRESH, atThreshold.getStatus());
        assertEquals(FreshnessStatus.STALE, pastThreshold.getStatus());
    }

    @Test
    @DisplayName("A source already stale stays stale and keeps its older date")
    void withProjectionLag_sourceAlreadyStale_staysStale() {
        // GIVEN
        SourceFreshnessDto stale = source("T03", FreshnessStatus.STALE, 40L);

        // WHEN
        SourceFreshnessDto result = ReadModelFreshnessProviderImpl.withProjectionLag(
                stale, NOW.minusMinutes(1), THRESHOLD, NOW);

        // THEN
        assertEquals(FreshnessStatus.STALE, result.getStatus());
        assertEquals(NOW.minusMinutes(40), result.getLastEventAt());
        assertEquals(40L, result.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("A source that never published keeps NO_EVENTS")
    void withProjectionLag_sourceWithoutEvents_isLeftAsItIs() {
        // GIVEN
        SourceFreshnessDto noEvents = source("T03", FreshnessStatus.NO_EVENTS, null);

        // WHEN
        SourceFreshnessDto result = ReadModelFreshnessProviderImpl.withProjectionLag(
                noEvents, NOW.minusMinutes(1), THRESHOLD, NOW);

        // THEN
        assertSame(noEvents, result);
    }

    @Test
    @DisplayName("The threshold shown is the one of the ingestion freshness")
    void freshnessOf_projectionBehind_keepsTheIngestionThreshold() {
        // GIVEN
        givenIngestion(source("T03", FreshnessStatus.FRESH, 1L), source("T02", FreshnessStatus.FRESH, 3L));
        givenWaiting("T03", 20);
        givenCaughtUp("T02");

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(TEAMS, NOW);

        // THEN
        assertEquals(THRESHOLD, freshness.getThresholdMinutes());
        assertEquals(2, freshness.getSources().size());
    }

    @Test
    @DisplayName("The public entry point reads the projection at the current instant")
    void freshnessOf_withoutInstant_readsTheProjectionNow() {
        // GIVEN
        when(dataFreshnessProvider.freshnessOf(TEAMS)).thenReturn(DataFreshnessDto.builder()
                .thresholdMinutes(THRESHOLD)
                .sources(List.of(source("T03", FreshnessStatus.FRESH, 1L)))
                .build());
        when(readModelProjector.oldestUnprojectedEvent(any(), any())).thenReturn(Optional.empty());

        // WHEN
        DataFreshnessDto freshness = provider.freshnessOf(TEAMS);

        // THEN
        assertNotNull(freshness);
        verify(readModelProjector).oldestUnprojectedEvent(any(), any());
    }

    @Test
    @DisplayName("No source theme is rejected by the ingestion freshness before the projection is read")
    void freshnessOf_noSourceTeams_throwsWithoutReadingTheProjection() {
        // GIVEN
        List<String> noTeams = List.of();
        when(dataFreshnessProvider.freshnessOf(noTeams)).thenThrow(new IllegalArgumentException("no teams"));

        // WHEN
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> provider.freshnessOf(noTeams, NOW));

        // THEN
        assertEquals("no teams", error.getMessage());
        verifyNoInteractions(readModelProjector);
    }

    @Test
    @DisplayName("Without the T02 roster the read model is dated by T03 alone, so the report is not stale for T02")
    void freshness_rosterOff_readsOnlyTheSourcesThatFeedTheReadModel() {
        // GIVEN
        List<String> readModelSources = List.of("T03");
        when(readModelProjector.sourceTeams()).thenReturn(readModelSources);
        when(dataFreshnessProvider.freshnessOf(readModelSources)).thenReturn(DataFreshnessDto.builder()
                .thresholdMinutes(THRESHOLD)
                .sources(List.of(source("T03", FreshnessStatus.FRESH, 1L)))
                .build());
        when(readModelProjector.oldestUnprojectedEvent(any(), any())).thenReturn(Optional.empty());

        // WHEN
        DataFreshnessDto freshness = provider.freshness();

        // THEN
        assertFalse(freshness.isStale());
        assertEquals(List.of("T03"),
                freshness.getSources().stream().map(SourceFreshnessDto::getSourceTeam).toList());
        verify(dataFreshnessProvider).freshnessOf(readModelSources);
    }
}
