package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHealthStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionScope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionFailureRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceDeadLetterCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceEventCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceEventTotals;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IngestionReportServiceImplTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 9, 26, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int THRESHOLD = 15;

    @Mock
    private IngestionCounterRepository ingestionCounterRepository;

    @Mock
    private IngestedEventRepository ingestedEventRepository;

    @Mock
    private GlobalParameterService globalParameterService;

    @Mock
    private IngestionFailureRepository ingestionFailureRepository;

    private IngestionReportServiceImpl service;

    @BeforeEach
    void setUp() {
        RequestContextHolder.resetRequestAttributes();
        service = new IngestionReportServiceImpl(
                ingestionCounterRepository, ingestedEventRepository, ingestionFailureRepository,
                globalParameterService, new ModelMapper(), new EventCourseResolver(new ObjectMapper()));
    }

    @Test
    @DisplayName("An organization with no activity gets every source team with zero events and no last event")
    void findAllSourceStats_organizationWithoutActivity_returnsZeroedTeams() {
        // GIVEN platform counters full of other organizations' activity and nothing for this one
        setOrganizationContext();
        givenPar23(15);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc()).thenReturn(List.of(
                counter("T02", OffsetDateTime.now(ZoneOffset.UTC)), counter("T03", OffsetDateTime.now(ZoneOffset.UTC))));
        when(ingestedEventRepository.summarizeBySourceTeamForOrganization(TestOrganizations.ORGANIZATION_ID))
                .thenReturn(List.of());
        when(ingestedEventRepository.countBySourceTeamReceivedSinceForOrganization(
                eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class))).thenReturn(List.of());
        when(ingestionFailureRepository.countDeadLetteredBySourceTeamForOrganization(
                TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of());

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        assertEquals(List.of("T02", "T03"), stats.stream().map(SourceIngestionStatsDto::getSourceTeam).toList());
        for (SourceIngestionStatsDto team : stats) {
            assertEquals(0L, team.getEventsProcessed());
            assertEquals(0L, team.getDeadLettered());
            assertEquals(0L, team.getDuplicatesDiscarded());
            assertEquals(0L, team.getEventsLastHour());
            assertNull(team.getLastEventAt());
            assertNull(team.getMinutesSinceLastEvent());
        }
    }

    @Test
    @DisplayName("An organization only gets its own counters, never the platform ones")
    void findAllSourceStats_organizationWithActivity_returnsItsOwnNumbers() {
        // GIVEN platform counters of 10 events and organization data of 3 events and 1 dead letter on T03
        setOrganizationContext();
        givenPar23(15);
        OffsetDateTime lastEvent = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(2);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(counter("T02", lastEvent), counter("T03", lastEvent)));
        when(ingestedEventRepository.summarizeBySourceTeamForOrganization(TestOrganizations.ORGANIZATION_ID))
                .thenReturn(List.of(new EventTotals("T03", 3L, lastEvent)));
        when(ingestedEventRepository.countBySourceTeamReceivedSinceForOrganization(
                eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class)))
                .thenReturn(List.of(new EventCount("T03", 2L)));
        when(ingestionFailureRepository.countDeadLetteredBySourceTeamForOrganization(
                TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of(new DeadLetterCount("T03", 1L)));

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        SourceIngestionStatsDto idle = stats.get(0);
        assertEquals(0L, idle.getEventsProcessed());
        assertNull(idle.getLastEventAt());
        SourceIngestionStatsDto active = stats.get(1);
        assertEquals(3L, active.getEventsProcessed());
        assertEquals(1L, active.getDeadLettered());
        assertEquals(0L, active.getDuplicatesDiscarded());
        assertEquals(2L, active.getEventsLastHour());
        assertEquals(lastEvent, active.getLastEventAt());
        assertEquals(new BigDecimal("0.2500"), active.getErrorRatio());
        verify(ingestedEventRepository, never()).countBySourceTeamReceivedSince(any());
    }

    @Test
    @DisplayName("Platform callers still read the platform-wide counters")
    void findAllSourceStats_platformContext_returnsPlatformCounters() {
        // GIVEN no organization in the request
        givenPar23(15);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(counter("T03", OffsetDateTime.now(ZoneOffset.UTC))));
        when(ingestedEventRepository.countBySourceTeamReceivedSince(any())).thenReturn(List.of());

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        assertEquals(10L, stats.get(0).getEventsProcessed());
        assertEquals(2L, stats.get(0).getDuplicatesDiscarded());
        verifyNoInteractions(ingestionFailureRepository);
    }

    @Test
    @DisplayName("The report variant is scoped to the organization too")
    void findStatsForReport_organizationContext_returnsItsOwnNumbers() {
        // GIVEN
        setOrganizationContext();
        givenPar23(15);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(counter("T03", OffsetDateTime.now(ZoneOffset.UTC))));
        when(ingestedEventRepository.summarizeBySourceTeamForOrganization(TestOrganizations.ORGANIZATION_ID))
                .thenReturn(List.of());
        when(ingestedEventRepository.countBySourceTeamReceivedSinceForOrganization(
                eq(TestOrganizations.ORGANIZATION_ID), any(OffsetDateTime.class))).thenReturn(List.of());
        when(ingestionFailureRepository.countDeadLetteredBySourceTeamForOrganization(
                TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of());

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findStatsForReport();

        // THEN
        assertEquals(0L, stats.get(0).getEventsProcessed());
    }

    @Test
    @DisplayName("Organization users only read the events of their organization")
    void findLatestEvents_organizationContext_readsOnlyItsOrganization() {
        // GIVEN
        setOrganizationContext();
        when(ingestedEventRepository.findByOrganizationIdOrderByReceivedAtDescIdDesc(
                TestOrganizations.ORGANIZATION_ID, PageRequest.of(0, 50))).thenReturn(List.of());
        when(ingestedEventRepository.findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(
                TestOrganizations.ORGANIZATION_ID, "T03", PageRequest.of(0, 50))).thenReturn(List.of());

        // WHEN
        service.findLatestEvents(null, 50);
        service.findLatestEvents(" T03 ", 50);

        // THEN
        verify(ingestedEventRepository).findByOrganizationIdOrderByReceivedAtDescIdDesc(
                TestOrganizations.ORGANIZATION_ID, PageRequest.of(0, 50));
        verify(ingestedEventRepository).findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(
                TestOrganizations.ORGANIZATION_ID, "T03", PageRequest.of(0, 50));
        verify(ingestedEventRepository, never()).findAllByOrderByReceivedAtDescIdDesc(any());
        verify(ingestedEventRepository, never()).findBySourceTeamOrderByReceivedAtDescIdDesc(anyString(), any());
    }

    private static void setOrganizationContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static IngestionCounter counter(String team, OffsetDateTime lastEventAt) {
        IngestionCounter counter = IngestionCounter.emptyFor(team);
        counter.setEventsProcessed(10);
        counter.setDuplicatesDiscarded(2);
        counter.setDeadLettered(1);
        counter.setLastEventAt(lastEventAt);
        return counter;
    }

    private static IngestionCounter counter(String team, OffsetDateTime lastEventAt, long processed,
            long duplicates, long deadLettered) {
        IngestionCounter counter = counter(team, lastEventAt);
        counter.setEventsProcessed(processed);
        counter.setDuplicatesDiscarded(duplicates);
        counter.setDeadLettered(deadLettered);
        return counter;
    }

    /** Row of the grouped recent-events query. */
    private record EventCount(String team, long count) implements SourceEventCount {

        @Override
        public String getSourceTeam() {
            return team;
        }

        @Override
        public long getEvents() {
            return count;
        }
    }

    /** Row of the per-organization totals query. */
    private record EventTotals(String team, long count, OffsetDateTime lastReceivedAt)
            implements SourceEventTotals {

        @Override
        public String getSourceTeam() {
            return team;
        }

        @Override
        public long getEvents() {
            return count;
        }

        @Override
        public OffsetDateTime getLastReceivedAt() {
            return lastReceivedAt;
        }
    }

    /** Row of the per-organization dead letter query. */
    private record DeadLetterCount(String team, long count) implements SourceDeadLetterCount {

        @Override
        public String getSourceTeam() {
            return team;
        }

        @Override
        public long getFailures() {
            return count;
        }
    }

    private void givenPar23(Object value) {
        when(globalParameterService.findByKey(IngestionReportServiceImpl.FRESHNESS_PARAMETER_KEY))
                .thenReturn(ParameterResponseDto.builder().key("PAR-23").value(value).version(1).build());
    }

    @Test
    @DisplayName("Boundary: exactly threshold minutes is considered fresh")
    void toStats_exactlyThresholdMinutes_isFresh() {
        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(
                counter("T03", NOW.minusMinutes(15)), THRESHOLD, NOW, 0L);

        // THEN
        assertFalse(stats.isStale());
        assertEquals(15L, stats.getMinutesSinceLastEvent());
        assertEquals(THRESHOLD, stats.getThresholdMinutes());
    }

    @Test
    @DisplayName("Boundary: one minute under threshold is fresh")
    void toStats_oneMinuteUnderThreshold_isFresh() {
        // GIVEN
        IngestionCounter counter = counter("T03", NOW.minusMinutes(14));

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertFalse(stats.isStale());
        assertEquals(14L, stats.getMinutesSinceLastEvent());
        assertEquals(THRESHOLD, stats.getThresholdMinutes());
    }

    @Test
    @DisplayName("Boundary: custom threshold evaluates stale boundary at exact cutoff")
    void toStats_customThreshold_evaluatesAccurately() {
        // GIVEN: Custom threshold of 10 minutes
        int customThreshold = 10;
        IngestionCounter atLimit = counter("T03", NOW.minusMinutes(10));
        IngestionCounter overLimit = counter("T03", NOW.minusMinutes(11));

        // WHEN
        SourceIngestionStatsDto statsAtLimit = IngestionReportServiceImpl.toStats(
                atLimit, customThreshold, NOW, 0L);
        SourceIngestionStatsDto statsOverLimit = IngestionReportServiceImpl.toStats(
                overLimit, customThreshold, NOW, 0L);

        // THEN
        assertFalse(statsAtLimit.isStale());
        assertEquals(10L, statsAtLimit.getMinutesSinceLastEvent());
        assertTrue(statsOverLimit.isStale());
        assertEquals(11L, statsOverLimit.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Boundary: one minute over threshold is considered stale")
    void toStats_oneMinuteOverThreshold_isStale() {
        // GIVEN
        IngestionCounter counter = counter("T03", NOW.minusMinutes(16));

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertTrue(stats.isStale());
        assertEquals(16L, stats.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("A source team that never published is stale without minutes")
    void toStats_neverPublished_isStaleWithoutMinutes() {
        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter("T02", null), THRESHOLD, NOW, 0L);

        // THEN
        assertTrue(stats.isStale());
        assertNull(stats.getMinutesSinceLastEvent());
        assertNull(stats.getLastEventAt());
    }

    @Test
    @DisplayName("Last event in the future counts as zero minutes")
    void toStats_lastEventInTheFuture_countsAsZeroMinutes() {
        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(
                counter("T03", NOW.plusMinutes(2)), THRESHOLD, NOW, 0L);

        // THEN
        assertFalse(stats.isStale());
        assertEquals(0L, stats.getMinutesSinceLastEvent());
    }

    @Test
    @DisplayName("Counters from source team are copied as is to stats")
    void toStats_counters_areCopied() {
        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(
                counter("T03", NOW.minusMinutes(1)), THRESHOLD, NOW, 0L);

        // THEN
        assertEquals("T03", stats.getSourceTeam());
        assertEquals(NOW.minusMinutes(1), stats.getLastEventAt());
        assertEquals(10, stats.getEventsProcessed());
        assertEquals(2, stats.getDuplicatesDiscarded());
        assertEquals(1, stats.getDeadLettered());
    }

    @Test
    @DisplayName("BDD: T03 had 10 events and 2 went to the DLT, so the error ratio is 20%")
    void toStats_tenEventsTwoDeadLettered_errorRatioIsTwentyPercent() {
        // GIVEN: 8 accepted + 2 to the DLT = 10 events
        IngestionCounter counter = counter("T03", NOW.minusMinutes(1), 8, 0, 2);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(new BigDecimal("0.2000"), stats.getErrorRatio());
        assertEquals(IngestionHealthStatus.DEGRADED, stats.getHealthStatus());
    }

    @Test
    @DisplayName("A team without events has an error ratio of zero")
    void errorRatio_noEvents_returnsZero() {
        // WHEN
        BigDecimal ratio = IngestionReportServiceImpl.errorRatio(0, 0);

        // THEN
        assertEquals(new BigDecimal("0.0000"), ratio);
    }

    @Test
    @DisplayName("A team whose only events went to the DLT has an error ratio of one")
    void errorRatio_onlyDeadLettered_returnsOne() {
        // WHEN
        BigDecimal ratio = IngestionReportServiceImpl.errorRatio(0, 3);

        // THEN
        assertEquals(new BigDecimal("1.0000"), ratio);
    }

    @Test
    @DisplayName("The error ratio is rounded half up to 4 decimals")
    void errorRatio_periodicFraction_roundsHalfUpToFourDecimals() {
        // WHEN: 1 / 3 and 2 / 3
        BigDecimal oneThird = IngestionReportServiceImpl.errorRatio(2, 1);
        BigDecimal twoThirds = IngestionReportServiceImpl.errorRatio(1, 2);

        // THEN
        assertEquals(new BigDecimal("0.3333"), oneThird);
        assertEquals(new BigDecimal("0.6667"), twoThirds);
    }

    @Test
    @DisplayName("Duplicates are redeliveries and do not change the error ratio")
    void toStats_duplicatesDiscarded_doNotAffectErrorRatio() {
        // GIVEN: same events, with and without many duplicates
        IngestionCounter withoutDuplicates = counter("T03", NOW.minusMinutes(1), 8, 0, 2);
        IngestionCounter withDuplicates = counter("T03", NOW.minusMinutes(1), 8, 500, 2);

        // WHEN
        SourceIngestionStatsDto clean = IngestionReportServiceImpl.toStats(withoutDuplicates, THRESHOLD, NOW, 0L);
        SourceIngestionStatsDto noisy = IngestionReportServiceImpl.toStats(withDuplicates, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(clean.getErrorRatio(), noisy.getErrorRatio());
        assertEquals(new BigDecimal("0.2000"), noisy.getErrorRatio());
    }

    @Test
    @DisplayName("A fresh team without errors is HEALTHY")
    void toStats_freshWithoutErrors_isHealthy() {
        // GIVEN
        IngestionCounter counter = counter("T03", NOW.minusMinutes(1), 10, 0, 0);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(IngestionHealthStatus.HEALTHY, stats.getHealthStatus());
    }

    @Test
    @DisplayName("BDD: a team without events for more than 15 minutes is STALE")
    void toStats_noEventsForMoreThanThreshold_isStale() {
        // GIVEN
        IngestionCounter counter = counter("T03", NOW.minusMinutes(16), 10, 0, 0);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(IngestionHealthStatus.STALE, stats.getHealthStatus());
    }

    @Test
    @DisplayName("A team that never published is STALE with an error ratio of zero")
    void toStats_neverPublished_isStaleWithZeroRatio() {
        // GIVEN
        IngestionCounter counter = counter("T02", null, 0, 0, 0);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(IngestionHealthStatus.STALE, stats.getHealthStatus());
        assertEquals(new BigDecimal("0.0000"), stats.getErrorRatio());
        assertEquals(0L, stats.getEventsLastHour());
    }

    @Test
    @DisplayName("STALE wins over DEGRADED when a team is old and has many errors")
    void toStats_staleWithHighErrorRatio_isStale() {
        // GIVEN: half of the events to the DLT and 30 minutes without events
        IngestionCounter counter = counter("T03", NOW.minusMinutes(30), 5, 0, 5);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(new BigDecimal("0.5000"), stats.getErrorRatio());
        assertEquals(IngestionHealthStatus.STALE, stats.getHealthStatus());
    }

    @Test
    @DisplayName("Boundary: exactly 5% of errors is still HEALTHY")
    void toStats_exactlyFivePercentErrors_isHealthy() {
        // GIVEN: 1 of 20 events to the DLT
        IngestionCounter counter = counter("T03", NOW.minusMinutes(1), 19, 0, 1);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(new BigDecimal("0.0500"), stats.getErrorRatio());
        assertEquals(IngestionHealthStatus.HEALTHY, stats.getHealthStatus());
    }

    @Test
    @DisplayName("Boundary: just over 5% of errors is DEGRADED")
    void toStats_justOverFivePercentErrors_isDegraded() {
        // GIVEN: 501 of 10000 events to the DLT
        IngestionCounter counter = counter("T03", NOW.minusMinutes(1), 9499, 0, 501);

        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(counter, THRESHOLD, NOW, 0L);

        // THEN
        assertEquals(new BigDecimal("0.0501"), stats.getErrorRatio());
        assertEquals(IngestionHealthStatus.DEGRADED, stats.getHealthStatus());
    }

    @Test
    @DisplayName("The events of the last hour are copied to the stats")
    void toStats_eventsLastHour_areCopied() {
        // WHEN
        SourceIngestionStatsDto stats = IngestionReportServiceImpl.toStats(
                counter("T03", NOW.minusMinutes(1)), THRESHOLD, NOW, 42L);

        // THEN
        assertEquals(42L, stats.getEventsLastHour());
    }

    @Test
    @DisplayName("Events of the last hour come from one grouped query; a team without rows gets zero")
    void findAllSourceStats_recentEventCounts_areAssignedPerTeam() {
        // GIVEN
        givenPar23(15);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(counter("T02", null), counter("T03", null)));
        when(ingestedEventRepository.countBySourceTeamReceivedSince(any(OffsetDateTime.class)))
                .thenReturn(List.of(new EventCount("T03", 7L)));
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        OffsetDateTime after = OffsetDateTime.now(ZoneOffset.UTC);
        ArgumentCaptor<OffsetDateTime> since = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(ingestedEventRepository, times(1)).countBySourceTeamReceivedSince(since.capture());
        assertFalse(since.getValue().isBefore(before.minusHours(1)));
        assertFalse(since.getValue().isAfter(after.minusHours(1)));
        assertEquals(0L, stats.get(0).getEventsLastHour());
        assertEquals(7L, stats.get(1).getEventsLastHour());
    }

    @Test
    @DisplayName("Freshness threshold comes from PAR-23 when configured")
    void findAllSourceStats_par23Configured_usesItsValue() {
        // GIVEN
        givenPar23(30);
        when(ingestionCounterRepository.findAllByOrderBySourceTeamAsc())
                .thenReturn(List.of(counter("T02", null), counter("T03", null)));

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        assertEquals(List.of("T02", "T03"), stats.stream().map(SourceIngestionStatsDto::getSourceTeam).toList());
        assertEquals(30, stats.get(0).getThresholdMinutes());
    }

    @Test
    @DisplayName("Without PAR-23 in registry threshold defaults to 15")
    void freshnessThresholdMinutes_par23Missing_returnsDefault() {
        // GIVEN
        when(globalParameterService.findByKey(anyString())).thenThrow(new ParameterNotFoundException("PAR-23"));

        // WHEN / THEN
        assertEquals(IngestionReportServiceImpl.DEFAULT_THRESHOLD_MINUTES, service.freshnessThresholdMinutes());
    }

    @Test
    @DisplayName("A non-numeric PAR-23 value defaults threshold to 15")
    void freshnessThresholdMinutes_par23NotANumber_returnsDefault() {
        // GIVEN
        givenPar23("quince");

        // WHEN / THEN
        assertEquals(IngestionReportServiceImpl.DEFAULT_THRESHOLD_MINUTES, service.freshnessThresholdMinutes());
    }

    @Test
    @DisplayName("A zero PAR-23 value defaults threshold to 15")
    void freshnessThresholdMinutes_par23Zero_returnsDefault() {
        // GIVEN
        givenPar23(0);

        // WHEN / THEN
        assertEquals(IngestionReportServiceImpl.DEFAULT_THRESHOLD_MINUTES, service.freshnessThresholdMinutes());
    }

    @Test
    @DisplayName("Null or blank source team queries latest events of all teams")
    void findLatestEvents_nullOrBlankSourceTeam_queriesEveryTeam() {
        // GIVEN
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 50))).thenReturn(List.of());

        // WHEN
        List<IngestedEventDto> eventsNull = service.findLatestEvents(null, 50);
        List<IngestedEventDto> eventsBlank = service.findLatestEvents(" ", 50);

        // THEN
        assertTrue(eventsNull.isEmpty());
        assertTrue(eventsBlank.isEmpty());
        verify(ingestedEventRepository, times(2)).findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 50));
        verify(ingestedEventRepository, never()).findBySourceTeamOrderByReceivedAtDescIdDesc(anyString(), any());
    }

    @Test
    @DisplayName("With source team filters by trimmed team name")
    void findLatestEvents_withSourceTeam_filtersByTrimmedTeam() {
        // GIVEN
        when(ingestedEventRepository.findBySourceTeamOrderByReceivedAtDescIdDesc("T03", PageRequest.of(0, 10)))
                .thenReturn(List.of());

        // WHEN
        service.findLatestEvents(" T03 ", 10);

        // THEN
        verify(ingestedEventRepository).findBySourceTeamOrderByReceivedAtDescIdDesc("T03", PageRequest.of(0, 10));
    }

    @Test
    @DisplayName("A page asks the repository for that page of the newest events")
    void findLatestEvents_page_readsThatPage() {
        // GIVEN
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(2, 10))).thenReturn(List.of());
        when(ingestedEventRepository.findBySourceTeamOrderByReceivedAtDescIdDesc("T03", PageRequest.of(1, 25)))
                .thenReturn(List.of());

        // WHEN
        service.findLatestEvents(null, 10, 2);
        service.findLatestEvents("T03", 25, 1);

        // THEN
        verify(ingestedEventRepository).findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(2, 10));
        verify(ingestedEventRepository).findBySourceTeamOrderByReceivedAtDescIdDesc("T03", PageRequest.of(1, 25));
    }

    @Test
    @DisplayName("Without a page the newest events come back, as before the page existed")
    void findLatestEvents_withoutPage_readsTheFirstPage() {
        // GIVEN
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 20))).thenReturn(List.of());

        // WHEN
        service.findLatestEvents(null, 20);

        // THEN
        verify(ingestedEventRepository).findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 20));
    }

    @Test
    @DisplayName("A page outside 0..1000 is rejected without querying repository")
    void findLatestEvents_pageOutOfRange_throwsIllegalArgument() {
        // WHEN / THEN
        final IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> service.findLatestEvents(null, 50, -1));
        assertEquals("Page must be between 0 and " + IngestionReportServiceImpl.MAX_EVENTS_PAGE, ex.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> service.findLatestEvents(null, 50, IngestionReportServiceImpl.MAX_EVENTS_PAGE + 1));
        verifyNoInteractions(ingestedEventRepository);
    }

    @Test
    @DisplayName("The last page that can be asked for is accepted")
    void findLatestEvents_lastPage_isAccepted() {
        // GIVEN
        PageRequest last = PageRequest.of(IngestionReportServiceImpl.MAX_EVENTS_PAGE, 200);
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(last)).thenReturn(List.of());

        // WHEN
        service.findLatestEvents(null, 200, IngestionReportServiceImpl.MAX_EVENTS_PAGE);

        // THEN
        verify(ingestedEventRepository).findAllByOrderByReceivedAtDescIdDesc(last);
    }

    @Test
    @DisplayName("Limit out of 1..200 range is rejected without querying repository")
    void findLatestEvents_limitOutOfRange_throwsIllegalArgument() {
        // WHEN / THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> service.findLatestEvents(null, 0));
        assertEquals("Limit must be between 1 and " + IngestionReportServiceImpl.MAX_EVENTS_LIMIT, ex.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> service.findLatestEvents(null, IngestionReportServiceImpl.MAX_EVENTS_LIMIT + 1));
        verifyNoInteractions(ingestedEventRepository);
    }

    @Test
    @DisplayName("Mapping from ingested event entity to DTO copies every field")
    void findLatestEvents_mapsEveryField() {
        // GIVEN
        IngestedEvent event = new IngestedEvent();
        event.setEventId("evt-1");
        event.setSourceTeam("T03");
        event.setTopic("challenges.events");
        event.setEventType("CHALLENGE_COMPLETED");
        event.setProducer("tema-03-desafios");
        event.setOccurredAt(NOW.minusSeconds(5));
        event.setReceivedAt(NOW);
        event.setPayload("{\"courseId\":\"cur-1\",\"challenge_id\":\"ch-1\"}");
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 50)))
                .thenReturn(List.of(event));

        // WHEN
        IngestedEventDto dto = service.findLatestEvents(null, 50).get(0);

        // THEN
        assertEquals("evt-1", dto.getEventId());
        assertEquals("T03", dto.getSourceTeam());
        assertEquals("challenges.events", dto.getTopic());
        assertEquals("CHALLENGE_COMPLETED", dto.getEventType());
        assertEquals("tema-03-desafios", dto.getProducer());
        assertEquals(NOW.minusSeconds(5), dto.getOccurredAt());
        assertEquals(NOW, dto.getReceivedAt());
        assertEquals("cur-1", dto.getCourseId());
        assertEquals(IngestionScope.COURSE, dto.getScope());
        assertEquals("ch-1", dto.getChallengeId());
    }

    @Test
    @DisplayName("An event without course is listed as a platform event")
    void findLatestEvents_eventWithoutCourse_isListedAsPlatform() {
        // GIVEN
        IngestedEvent noCourse = new IngestedEvent();
        noCourse.setEventId("evt-2");
        noCourse.setPayload("{\"model\":\"gpt\"}");
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 50)))
                .thenReturn(List.of(noCourse));

        // WHEN
        IngestedEventDto dto = service.findLatestEvents(null, 50).get(0);

        // THEN
        assertNull(dto.getCourseId());
        assertEquals(IngestionScope.PLATFORM, dto.getScope());
        assertNull(dto.getChallengeId());
    }

    @Test
    @DisplayName("An event whose payload cannot be read is listed as a platform event, without failing")
    void findLatestEvents_unreadablePayload_isListedAsPlatform() {
        // GIVEN
        IngestedEvent unreadable = new IngestedEvent();
        unreadable.setEventId("evt-3");
        unreadable.setPayload("{not json");
        when(ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 50)))
                .thenReturn(List.of(unreadable));

        // WHEN
        IngestedEventDto dto = service.findLatestEvents(null, 50).get(0);

        // THEN
        assertNull(dto.getCourseId());
        assertEquals(IngestionScope.PLATFORM, dto.getScope());
        assertNull(dto.getChallengeId());
    }
}
