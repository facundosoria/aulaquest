package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHealthStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * BDD scenarios of HU10 over the real recorder and report service on H2:
 * freshness is computed at read time, so a stale team becomes fresh again as
 * soon as one of its events is recorded, without any stored flag to clear.
 * Each call commits on its own, as in production, so no ambient test
 * transaction hides a missing flush between the writer and the reader.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Tag("integration")
@Import({IngestionRecorderImpl.class, IngestionCounterInitializer.class, IngestionReportServiceImpl.class, EventCourseResolver.class,
        MappersConfig.class})
@DisplayName("HU10: stale data detection and normalization")
class IngestionFreshnessScenariosTest {

    /** Freshness threshold configured in PAR-23 for these scenarios. */
    private static final int THRESHOLD_MINUTES = 15;

    /** Margin under the minute asked for, so the whole minutes read stay the same. */
    private static final Duration CLOCK_MARGIN = Duration.ofSeconds(30);

    /** Team every scenario reads, unless it lists several teams. */
    private static final String TEAM = "T03";

    /** Topic the team's events are read from. */
    private static final String TOPIC = "challenge.events";

    @MockitoBean
    private GlobalParameterService globalParameterService;

    @Autowired
    private IngestionRecorder recorder;

    @Autowired
    private IngestionStatsQuery statsQuery;

    @Autowired
    private IngestionCounterRepository ingestionCounterRepository;

    @Autowired
    private IngestedEventRepository ingestedEventRepository;

    @BeforeEach
    void setUp() {
        // Platform-only read: a request left bound by an earlier test would carry an organization.
        RequestContextHolder.resetRequestAttributes();
        when(globalParameterService.findByKey(IngestionReportServiceImpl.FRESHNESS_PARAMETER_KEY))
                .thenReturn(ParameterResponseDto.builder()
                        .key(IngestionReportServiceImpl.FRESHNESS_PARAMETER_KEY)
                        .value(THRESHOLD_MINUTES)
                        .build());
    }

    @AfterEach
    void tearDown() {
        // Without the test transaction every row is committed, so clean it explicitly.
        ingestedEventRepository.deleteAll();
        ingestionCounterRepository.deleteAll();
    }

    private void givenLastEventMinutesAgo(String sourceTeam, long minutesAgo) {
        IngestionCounter counter = IngestionCounter.emptyFor(sourceTeam);
        counter.setEventsProcessed(1);
        // Half a minute of margin: a rounding of the stored time or a small clock
        // adjustment during a long run must not read one whole minute short.
        counter.setLastEventAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(minutesAgo)
                .minus(CLOCK_MARGIN));
        ingestionCounterRepository.saveAndFlush(counter);
    }

    private static EventEnvelope<JsonNode> envelope(UUID eventId) {
        return new EventEnvelope<>(eventId, "CHALLENGE_COMPLETED", 1, Instant.now(),
                "tema-03-challenges", TestOrganizations.ORGANIZATION_ID, null);
    }

    private SourceIngestionStatsDto statsOf(String sourceTeam) {
        return statsQuery.findAllSourceStats().stream()
                .filter(stats -> sourceTeam.equals(stats.getSourceTeam()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("Scenario 1: 16 minutes without data marks the team as stale")
    void findAllSourceStats_sixteenMinutesWithoutData_marksTeamStale() {
        // GIVEN
        givenLastEventMinutesAgo(TEAM, THRESHOLD_MINUTES + 1L);

        // WHEN
        SourceIngestionStatsDto stats = statsOf(TEAM);

        // THEN
        assertTrue(stats.isStale());
        assertEquals(16L, stats.getMinutesSinceLastEvent());
        assertEquals(THRESHOLD_MINUTES, stats.getThresholdMinutes());
    }

    @Test
    @DisplayName("Scenario 1b: exactly 15 minutes since the last event keeps the team fresh")
    void findAllSourceStats_exactlyAtThreshold_reportsTeamFresh() {
        // GIVEN
        givenLastEventMinutesAgo(TEAM, THRESHOLD_MINUTES);

        // WHEN
        SourceIngestionStatsDto stats = statsOf(TEAM);

        // THEN
        assertFalse(stats.isStale());
        assertEquals(15L, stats.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Scenario 2: with every team up to date no team is reported stale")
    void findAllSourceStats_everyTeamUpToDate_reportsNoStaleTeam() {
        // GIVEN
        givenLastEventMinutesAgo("T02", 1);
        givenLastEventMinutesAgo("T03", 10);
        givenLastEventMinutesAgo("T05", 14);

        // WHEN
        List<SourceIngestionStatsDto> stats = statsQuery.findAllSourceStats();

        // THEN
        assertEquals(List.of("T02", "T03", "T05"),
                stats.stream().map(SourceIngestionStatsDto::getSourceTeam).toList());
        assertTrue(stats.stream().noneMatch(SourceIngestionStatsDto::isStale));
    }

    @Test
    @DisplayName("Scenario 3: an event from a stale team clears the stale mark on the next read")
    void record_eventArrivesForStaleTeam_clearsStaleOnNextRead() {
        // GIVEN
        givenLastEventMinutesAgo(TEAM, 40);
        assertTrue(statsOf(TEAM).isStale());
        UUID eventId = UUID.randomUUID();

        // WHEN
        recorder.record(TEAM, TOPIC, envelope(eventId), IngestionOutcome.PROCESSED);

        // THEN
        SourceIngestionStatsDto stats = statsOf(TEAM);
        assertFalse(stats.isStale());
        assertEquals(0L, stats.getMinutesSinceLastEvent());
        assertEquals(2L, stats.getEventsProcessed());
        List<IngestedEvent> storedEvents = ingestedEventRepository.findAll();
        assertEquals(1, storedEvents.size());
        assertEquals(eventId.toString(), storedEvents.get(0).getEventId());
        assertEquals(TEAM, storedEvents.get(0).getSourceTeam());
    }

    @Test
    @DisplayName("Scenario 3b: the first event of a team that never published makes it fresh")
    void record_firstEventOfNewTeam_turnsNeverPublishedTeamFresh() {
        // GIVEN
        ingestionCounterRepository.saveAndFlush(IngestionCounter.emptyFor(TEAM));
        SourceIngestionStatsDto before = statsOf(TEAM);
        assertTrue(before.isStale());
        assertNull(before.getMinutesSinceLastEvent());

        // WHEN
        recorder.record(TEAM, TOPIC, envelope(UUID.randomUUID()), IngestionOutcome.PROCESSED);

        // THEN
        SourceIngestionStatsDto after = statsOf(TEAM);
        assertFalse(after.isStale());
        assertEquals(0L, after.getMinutesSinceLastEvent());
        assertEquals(1L, after.getEventsProcessed());
    }

    @Test
    @DisplayName("Scenario 3c: a duplicate is not fresh data and keeps the last event time")
    void record_duplicateForStaleTeam_keepsTeamStaleAndCountsIt() {
        // GIVEN
        givenLastEventMinutesAgo(TEAM, 40);

        // WHEN
        recorder.record(TEAM, TOPIC, envelope(UUID.randomUUID()), IngestionOutcome.DUPLICATE);

        // THEN
        SourceIngestionStatsDto stats = statsOf(TEAM);
        assertTrue(stats.isStale());
        assertEquals(40L, stats.getMinutesSinceLastEvent());
        assertEquals(1L, stats.getEventsProcessed());
        assertEquals(1L, stats.getDuplicatesDiscarded());
        assertEquals(0L, stats.getDeadLettered());
        assertEquals(0L, ingestedEventRepository.count());
    }

    @Test
    @DisplayName("Scenario 3d: a dead-lettered event is not fresh data and keeps the last event time")
    void record_deadLetteredForStaleTeam_keepsTeamStaleAndCountsIt() {
        // GIVEN
        givenLastEventMinutesAgo(TEAM, 40);

        // WHEN
        recorder.record(TEAM, TOPIC, null, IngestionOutcome.DEAD_LETTERED);

        // THEN
        SourceIngestionStatsDto stats = statsOf(TEAM);
        assertTrue(stats.isStale());
        assertEquals(40L, stats.getMinutesSinceLastEvent());
        assertEquals(1L, stats.getEventsProcessed());
        assertEquals(0L, stats.getDuplicatesDiscarded());
        assertEquals(1L, stats.getDeadLettered());
        assertEquals(0L, ingestedEventRepository.count());
    }

    @Test
    @DisplayName("Scenario 4: dynamic PAR-23 adjustment recalculates stale threshold immediately")
    void findAllSourceStats_dynamicPar23Adjustment_recalculatesStaleStatusImmediately() {
        // GIVEN: Team has an event recorded 12 minutes ago, initially fresh with PAR-23 at 15 minutes
        givenLastEventMinutesAgo(TEAM, 12L);
        SourceIngestionStatsDto initialStats = statsOf(TEAM);
        assertFalse(initialStats.isStale());
        assertEquals(12L, initialStats.getMinutesSinceLastEvent());
        assertEquals(15, initialStats.getThresholdMinutes());

        // Dynamic adjustment: PAR-23 is lowered from 15 to 10 minutes
        when(globalParameterService.findByKey(IngestionReportServiceImpl.FRESHNESS_PARAMETER_KEY))
                .thenReturn(ParameterResponseDto.builder()
                        .key(IngestionReportServiceImpl.FRESHNESS_PARAMETER_KEY)
                        .value(10)
                        .build());

        // WHEN: Stats are re-queried without modifying stored events
        SourceIngestionStatsDto updatedStats = statsOf(TEAM);

        // THEN: 12 minutes is now > 10 minutes, so the team is immediately marked stale
        assertTrue(updatedStats.isStale());
        assertEquals(12L, updatedStats.getMinutesSinceLastEvent());
        assertEquals(10, updatedStats.getThresholdMinutes());
    }

    @Test
    @DisplayName("Scenario 5: T03 had 10 events and 2 went to the DLT, so the ratio is 20% and the light DEGRADED")
    void record_tenEventsTwoDeadLettered_reportsTwentyPercentAndDegraded() {
        // GIVEN: 8 accepted events, 1 duplicate and 2 to the DLT
        for (int i = 0; i < 8; i++) {
            recorder.record(TEAM, TOPIC, envelope(UUID.randomUUID()), IngestionOutcome.PROCESSED);
        }
        recorder.record(TEAM, TOPIC, envelope(UUID.randomUUID()), IngestionOutcome.DUPLICATE);
        recorder.record(TEAM, TOPIC, null, IngestionOutcome.DEAD_LETTERED);
        recorder.record(TEAM, TOPIC, null, IngestionOutcome.DEAD_LETTERED);

        // WHEN
        SourceIngestionStatsDto stats = statsOf(TEAM);

        // THEN
        assertEquals(8L, stats.getEventsLastHour());
        assertEquals(new BigDecimal("0.2000"), stats.getErrorRatio());
        assertEquals(IngestionHealthStatus.DEGRADED, stats.getHealthStatus());
    }
}
