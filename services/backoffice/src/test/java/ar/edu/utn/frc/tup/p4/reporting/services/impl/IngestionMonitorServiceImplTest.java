package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionListenerProbe;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionListenerProbe.ListenerState;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSource;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSourceCatalog;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionConnectionState;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionDisabledReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPageDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPeriodQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionSourceOverviewDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionSourceStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.mappers.IngestionMonitorMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionFailureRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceDeadLetterCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceEventTotals;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceEventTypeCount;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SourceFailureCount;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import static org.mockito.Mockito.mock;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
class IngestionMonitorServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

    @Mock
    private IngestionSourceCatalog catalog;

    @Mock
    private IngestionListenerProbe listenerProbe;

    @Mock
    private IngestionCounterRepository ingestionCounterRepository;

    @Mock
    private IngestedEventRepository ingestedEventRepository;

    @Mock
    private IngestionFailureRepository ingestionFailureRepository;

    @Mock
    private IngestionMonitorMapper mapper;

    private IngestionMonitorServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new IngestionMonitorServiceImpl(catalog, listenerProbe, ingestionCounterRepository,
                ingestedEventRepository, ingestionFailureRepository, mapper, Clock.fixed(NOW, ZoneId.of("UTC")));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static SourceEventTypeCount typeCount(String team, String type, long events) {
        return new SourceEventTypeCount() {
            @Override
            public String getSourceTeam() {
                return team;
            }

            @Override
            public String getEventType() {
                return type;
            }

            @Override
            public long getEvents() {
                return events;
            }
        };
    }

    private static SourceFailureCount failureCount(String team, IngestionFailureStatus status, long failures,
            OffsetDateTime last) {
        return new SourceFailureCount() {
            @Override
            public String getSourceTeam() {
                return team;
            }

            @Override
            public IngestionFailureStatus getStatus() {
                return status;
            }

            @Override
            public long getFailures() {
                return failures;
            }

            @Override
            public OffsetDateTime getLastFailedAt() {
                return last;
            }
        };
    }

    private static SourceEventTotals eventTotals(String team, long events, OffsetDateTime last) {
        return new SourceEventTotals() {
            @Override
            public String getSourceTeam() {
                return team;
            }

            @Override
            public long getEvents() {
                return events;
            }

            @Override
            public OffsetDateTime getLastReceivedAt() {
                return last;
            }
        };
    }

    private static SourceDeadLetterCount deadLetterCount(String team, long failures) {
        return new SourceDeadLetterCount() {
            @Override
            public String getSourceTeam() {
                return team;
            }

            @Override
            public long getFailures() {
                return failures;
            }
        };
    }

    private static IngestionCounter counter(String team, long processed, long duplicates, long deadLettered,
            OffsetDateTime lastEventAt) {
        IngestionCounter counter = IngestionCounter.emptyFor(team);
        counter.setEventsProcessed(processed);
        counter.setDuplicatesDiscarded(duplicates);
        counter.setDeadLettered(deadLettered);
        counter.setLastEventAt(lastEventAt);
        return counter;
    }

    // ---------------------------------------------------------------- status

    @Test
    @DisplayName("A disabled source is DISABLED whatever else is true")
    void status_disabled_winsOverEverything() {
        // WHEN / THEN
        assertEquals(IngestionSourceStatus.DISABLED,
                IngestionMonitorServiceImpl.status(false, IngestionConnectionState.CONNECTED, 5, 10));
    }

    @Test
    @DisplayName("An enabled source whose listener holds no partition is DISCONNECTED, even with events")
    void status_enabledWithoutPartitions_isDisconnected() {
        // WHEN / THEN
        assertEquals(IngestionSourceStatus.DISCONNECTED,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.NO_PARTITIONS, 0, 10));
        assertEquals(IngestionSourceStatus.DISCONNECTED,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.STOPPED, 0, 0));
        assertEquals(IngestionSourceStatus.DISCONNECTED,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.NO_LISTENER, 0, 0));
    }

    @Test
    @DisplayName("A connected source with open failures is FAILING even if other events got through")
    void status_openFailures_isFailing() {
        // WHEN / THEN
        assertEquals(IngestionSourceStatus.FAILING,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.CONNECTED, 1, 100));
    }

    @Test
    @DisplayName("A connected source without open failures is ACTIVE with events and IDLE without them")
    void status_connectedWithoutFailures_isActiveOrIdle() {
        // WHEN / THEN
        assertEquals(IngestionSourceStatus.ACTIVE,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.CONNECTED, 0, 1));
        assertEquals(IngestionSourceStatus.IDLE,
                IngestionMonitorServiceImpl.status(true, IngestionConnectionState.CONNECTED, 0, 0));
    }

    // ------------------------------------------------------------ error rate

    @Test
    @DisplayName("Without records in the period the error rate is null, not zero")
    void errorRate_noRecords_isNull() {
        // WHEN / THEN
        assertNull(IngestionMonitorServiceImpl.errorRate(0, 0));
    }

    @Test
    @DisplayName("The error rate is failures over processed plus failures, half up to 4 decimals")
    void errorRate_withRecords_isRoundedRatio() {
        // WHEN / THEN
        assertEquals(new BigDecimal("0.0706"), IngestionMonitorServiceImpl.errorRate(816, 62));
        assertEquals(new BigDecimal("0.0000"), IngestionMonitorServiceImpl.errorRate(10, 0));
        assertEquals(new BigDecimal("1.0000"), IngestionMonitorServiceImpl.errorRate(0, 3));
    }

    // ---------------------------------------------------------------- period

    @Test
    @DisplayName("Without from and to the period is the last 24 hours, in UTC")
    void resolvePeriod_omitted_isLast24Hours() {
        // WHEN
        IngestionMonitorServiceImpl.Period period = IngestionMonitorServiceImpl.resolvePeriod(null, null, NOW_UTC);

        // THEN
        assertEquals(NOW_UTC.minusHours(24), period.from());
        assertEquals(NOW_UTC, period.to());
    }

    @Test
    @DisplayName("A period given in another offset is normalized to UTC")
    void resolvePeriod_otherOffset_isNormalizedToUtc() {
        // GIVEN
        OffsetDateTime to = OffsetDateTime.parse("2026-10-28T09:00:00-03:00");

        // WHEN
        IngestionMonitorServiceImpl.Period period = IngestionMonitorServiceImpl.resolvePeriod(null, to, NOW_UTC);

        // THEN
        assertEquals(ZoneOffset.UTC, period.to().getOffset());
        assertEquals(NOW_UTC, period.to());
    }

    @Test
    @DisplayName("A period whose from is not before its to is a 400")
    void resolvePeriod_reversed_isBadRequest() {
        // WHEN
        BackofficeException error = assertThrows(BackofficeException.class,
                () -> IngestionMonitorServiceImpl.resolvePeriod(NOW_UTC, NOW_UTC, NOW_UTC));

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals(BackofficeErrorCode.VALIDATION_INVALID_VALUE, error.getCode());
    }

    @Test
    @DisplayName("31 days is the longest period; one second more is a 400")
    void resolvePeriod_longerThan31Days_isBadRequest() {
        // GIVEN
        OffsetDateTime from = NOW_UTC.minusDays(31);

        // WHEN / THEN
        assertEquals(from, IngestionMonitorServiceImpl.resolvePeriod(from, NOW_UTC, NOW_UTC).from());
        BackofficeException error = assertThrows(BackofficeException.class,
                () -> IngestionMonitorServiceImpl.resolvePeriod(from.minusSeconds(1), NOW_UTC, NOW_UTC));
        assertEquals(BackofficeErrorCode.VALIDATION_OUT_OF_RANGE, error.getCode());
    }

    @Test
    @DisplayName("The whole history starts at the epoch and ignores from and the 31-day limit")
    void wholeHistory_startsAtTheEpochWithoutLimit() {
        // WHEN: far longer than the 31 days a period may span
        IngestionMonitorServiceImpl.Period period = IngestionMonitorServiceImpl.wholeHistory(null, NOW_UTC);

        // THEN
        assertEquals(IngestionMonitorServiceImpl.ALL_HISTORY_START, period.from());
        assertEquals(NOW_UTC, period.to());
    }

    // -------------------------------------------------------------- overview

    @Test
    @DisplayName("The overview lists every catalog source and the summary is the sum of the sources")
    void overview_sumsSourcesOfThePeriod() {
        // GIVEN
        OffsetDateTime lastT03 = NOW_UTC.minusMinutes(3);
        when(catalog.sources()).thenReturn(List.of(
                new IngestionSource("T02", "courses.events", "courses-lifecycle-consumer", null),
                new IngestionSource("T03", "challenges.events", "challenges-results-consumer", null),
                new IngestionSource("T07", "llm.events", "llm-events-consumer", IngestionDisabledReason.FLAG_OFF)));
        when(listenerProbe.stateOf("courses.events")).thenReturn(new ListenerState(IngestionConnectionState.CONNECTED, 3));
        when(listenerProbe.stateOf("challenges.events"))
                .thenReturn(new ListenerState(IngestionConnectionState.CONNECTED, 3));
        when(listenerProbe.stateOf("llm.events")).thenReturn(new ListenerState(IngestionConnectionState.NO_LISTENER, 0));
        when(ingestionCounterRepository.findAll()).thenReturn(List.of(
                counter("T02", 40, 1, 0, NOW_UTC.minusHours(3)),
                counter("T03", 816, 17, 62, lastT03)));
        when(ingestedEventRepository.countBySourceTeamAndEventType(NOW_UTC.minusHours(24), NOW_UTC))
                .thenReturn(List.of(typeCount("T03", "CHALLENGE_ABORTED", 5),
                        typeCount("T03", "CHALLENGE_COMPLETED", 90)));
        when(ingestionFailureRepository.countBySourceTeamAndStatus(NOW_UTC.minusHours(24), NOW_UTC))
                .thenReturn(List.of(failureCount("T03", IngestionFailureStatus.FAILED, 4, NOW_UTC.minusHours(1)),
                        failureCount("T03", IngestionFailureStatus.RECOVERED, 1, NOW_UTC.minusHours(5))));
        when(ingestionFailureRepository.countDeadLetteredBySourceTeam())
                .thenReturn(List.of(deadLetterCount("T03", 5)));

        // WHEN
        IngestionOverviewDto overview = service.overview(new IngestionPeriodQueryDto());

        // THEN
        assertEquals(NOW_UTC.minusHours(24), overview.getFrom());
        assertEquals(NOW_UTC, overview.getTo());
        assertEquals(NOW_UTC, overview.getGeneratedAt());
        assertEquals(3, overview.getSourcesTotal());
        assertEquals(1, overview.getSourcesIdle());
        assertEquals(1, overview.getSourcesFailing());
        assertEquals(1, overview.getSourcesDisabled());
        assertEquals(0, overview.getSourcesActive());
        assertEquals(95, overview.getEventsProcessed());
        assertEquals(5, overview.getFailures());
        assertEquals(4, overview.getOpenFailures());
        assertEquals(1, overview.getRecoveredFailures());
        assertEquals(new BigDecimal("0.0500"), overview.getErrorRate());
        assertEquals(lastT03, overview.getLastProcessedAt());

        IngestionSourceOverviewDto t03 = overview.getSources().get(1);
        assertEquals(IngestionSourceStatus.FAILING, t03.getStatus());
        assertEquals(95, t03.getEventsProcessed());
        assertEquals("CHALLENGE_COMPLETED", t03.getEventTypes().get(0).getEventType());
        assertEquals(NOW_UTC.minusHours(1), t03.getLastFailureAt());
        assertEquals(816, t03.getTotalProcessed());
        assertEquals(17, t03.getTotalDuplicates());
        assertEquals(62, t03.getTotalDeadLettered());
        assertEquals(57, t03.getDeadLetteredWithoutDetail());
        assertEquals(3, t03.getAssignedPartitions());
    }

    @Test
    @DisplayName("A source that never published is listed with zeros and no last event, not left out")
    void overview_sourceWithoutCounter_isListedWithZeros() {
        // GIVEN
        when(catalog.sources()).thenReturn(List.of(
                new IngestionSource("T10", "roadmap.events", "roadmap-events-consumer", null)));
        when(listenerProbe.stateOf("roadmap.events"))
                .thenReturn(new ListenerState(IngestionConnectionState.NO_PARTITIONS, 0));
        when(ingestionCounterRepository.findAll()).thenReturn(List.of());
        when(ingestedEventRepository.countBySourceTeamAndEventType(any(), any())).thenReturn(List.of());
        when(ingestionFailureRepository.countBySourceTeamAndStatus(any(), any())).thenReturn(List.of());
        when(ingestionFailureRepository.countDeadLetteredBySourceTeam()).thenReturn(List.of());

        // WHEN
        IngestionOverviewDto overview = service.overview(new IngestionPeriodQueryDto());

        // THEN
        IngestionSourceOverviewDto t10 = overview.getSources().get(0);
        assertEquals(IngestionSourceStatus.DISCONNECTED, t10.getStatus());
        assertEquals(IngestionConnectionState.NO_PARTITIONS, t10.getConnection());
        assertNull(t10.getLastEventAt());
        assertNull(t10.getLastFailureAt());
        assertEquals(0, t10.getTotalProcessed());
        assertEquals(List.of(), t10.getEventTypes());
        assertNull(overview.getErrorRate());
        assertNull(overview.getLastProcessedAt());
    }

    @Test
    @DisplayName("An organization account gets the counts of its own organization, never the platform counters")
    void overview_organizationAccount_isBuiltFromItsOwnRows() {
        // GIVEN: T03 has 5 + 90 events of the organization in the period, 4 open and 1 recovered failures
        OffsetDateTime lastT03 = NOW_UTC.minusMinutes(7);
        UUID organizationId = TestOrganizations.ORGANIZATION_ID;
        actAsOrganization(organizationId);
        when(catalog.sources()).thenReturn(List.of(
                new IngestionSource("T02", "courses.events", "courses-lifecycle-consumer", null),
                new IngestionSource("T03", "challenges.events", "challenges-results-consumer", null)));
        when(listenerProbe.stateOf("courses.events")).thenReturn(new ListenerState(IngestionConnectionState.CONNECTED, 3));
        when(listenerProbe.stateOf("challenges.events"))
                .thenReturn(new ListenerState(IngestionConnectionState.CONNECTED, 3));
        when(ingestedEventRepository.summarizeBySourceTeamForOrganization(organizationId))
                .thenReturn(List.of(eventTotals("T03", 300, lastT03)));
        when(ingestedEventRepository.countBySourceTeamAndEventTypeForOrganization(
                NOW_UTC.minusHours(24), NOW_UTC, organizationId))
                .thenReturn(List.of(typeCount("T03", "CHALLENGE_ABORTED", 5),
                        typeCount("T03", "CHALLENGE_COMPLETED", 90)));
        when(ingestionFailureRepository.countBySourceTeamAndStatusForOrganization(
                NOW_UTC.minusHours(24), NOW_UTC, organizationId))
                .thenReturn(List.of(failureCount("T03", IngestionFailureStatus.FAILED, 4, NOW_UTC.minusHours(1)),
                        failureCount("T03", IngestionFailureStatus.RECOVERED, 1, NOW_UTC.minusHours(5))));
        when(ingestionFailureRepository.countDeadLetteredBySourceTeamForOrganization(organizationId))
                .thenReturn(List.of(deadLetterCount("T03", 2)));

        // WHEN
        IngestionOverviewDto overview = service.overview(new IngestionPeriodQueryDto());

        // THEN: the platform counters and the platform queries are never read
        verifyNoInteractions(ingestionCounterRepository);
        verify(ingestedEventRepository, never()).countBySourceTeamAndEventType(any(), any());
        verify(ingestionFailureRepository, never()).countBySourceTeamAndStatus(any(), any());
        verify(ingestionFailureRepository, never()).countDeadLetteredBySourceTeam();
        assertEquals(2, overview.getSourcesTotal());
        assertEquals(95, overview.getEventsProcessed());
        assertEquals(5, overview.getFailures());
        assertEquals(4, overview.getOpenFailures());
        assertEquals(lastT03, overview.getLastProcessedAt());

        IngestionSourceOverviewDto t03 = overview.getSources().get(1);
        assertEquals(IngestionSourceStatus.FAILING, t03.getStatus());
        assertEquals(300, t03.getTotalProcessed());
        assertEquals(0, t03.getTotalDuplicates());
        assertEquals(2, t03.getTotalDeadLettered());
        assertEquals(0, t03.getDeadLetteredWithoutDetail());
        assertEquals(lastT03, t03.getLastEventAt());
    }

    @Test
    @DisplayName("An organization without activity sees every source with zeros and no last event")
    void overview_organizationWithoutActivity_listsEverySourceWithZeros() {
        // GIVEN
        UUID organizationId = TestOrganizations.OTHER_ORGANIZATION_ID;
        actAsOrganization(organizationId);
        when(catalog.sources()).thenReturn(List.of(
                new IngestionSource("T02", "courses.events", "courses-lifecycle-consumer", null)));
        when(listenerProbe.stateOf("courses.events")).thenReturn(new ListenerState(IngestionConnectionState.CONNECTED, 3));
        when(ingestedEventRepository.summarizeBySourceTeamForOrganization(organizationId)).thenReturn(List.of());
        when(ingestedEventRepository.countBySourceTeamAndEventTypeForOrganization(any(), any(), any()))
                .thenReturn(List.of());
        when(ingestionFailureRepository.countBySourceTeamAndStatusForOrganization(any(), any(), any()))
                .thenReturn(List.of());
        when(ingestionFailureRepository.countDeadLetteredBySourceTeamForOrganization(organizationId))
                .thenReturn(List.of());

        // WHEN
        IngestionOverviewDto overview = service.overview(new IngestionPeriodQueryDto());

        // THEN
        IngestionSourceOverviewDto t02 = overview.getSources().get(0);
        assertEquals(IngestionSourceStatus.IDLE, t02.getStatus());
        assertEquals(0, t02.getTotalProcessed());
        assertEquals(0, t02.getTotalDeadLettered());
        assertNull(t02.getLastEventAt());
        assertNull(overview.getErrorRate());
        assertNull(overview.getLastProcessedAt());
    }

    // -------------------------------------------------------------- failures

    @Test
    @DisplayName("Failures are read newest first with the requested page and mapped to DTOs")
    @SuppressWarnings("unchecked")
    void failures_pageNewestFirst() {
        // GIVEN
        IngestionFailure failure = new IngestionFailure();
        IngestionFailureDto dto = IngestionFailureDto.builder().sourceTeam("T03").build();
        when(ingestionFailureRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(failure), PageRequest.of(2, 5), 11));
        when(mapper.toFailureDto(failure)).thenReturn(dto);
        IngestionFailureQueryDto query = IngestionFailureQueryDto.builder()
                .sourceTeam("T03").status(IngestionFailureStatus.FAILED).q("abc").page(2).size(5).build();

        // WHEN
        IngestionPageDto<IngestionFailureDto> page = service.failures(query);

        // THEN
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(ingestionFailureRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(2, pageable.getValue().getPageNumber());
        assertEquals(5, pageable.getValue().getPageSize());
        assertEquals(Sort.Direction.DESC, pageable.getValue().getSort().getOrderFor("failedAt").getDirection());
        assertSame(dto, page.getContent().get(0));
        assertEquals(11, page.getTotalElements());
        assertEquals(3, page.getTotalPages());
    }

    @Test
    @DisplayName("A reversed period of the failures is rejected before reading")
    void failures_reversedPeriod_isBadRequest() {
        // GIVEN
        IngestionFailureQueryDto query = IngestionFailureQueryDto.builder()
                .from(NOW_UTC).to(NOW_UTC.minusHours(1)).build();

        // WHEN / THEN
        assertThrows(BackofficeException.class, () -> service.failures(query));
    }

    @Test
    @DisplayName("failures specification applies all filters when provided")
    @SuppressWarnings("unchecked")
    void failures_specificationBuildsPredicatesForAllFilters() {
        // GIVEN
        actAsOrganization(TestOrganizations.ORGANIZATION_ID);
        IngestionFailureQueryDto query = IngestionFailureQueryDto.builder()
                .sourceTeam("T03")
                .status(IngestionFailureStatus.FAILED)
                .stage(ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage.PAYLOAD)
                .eventType("USER_CREATED")
                .q("test%_\\val")
                .searchSourceTeams(List.of("T03", "T04"))
                .searchEventTypes(List.of("USER_CREATED"))
                .searchReasons(List.of(ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason.INVALID_PAYLOAD))
                .build();

        when(ingestionFailureRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // WHEN
        service.failures(query);

        // THEN
        ArgumentCaptor<Specification<IngestionFailure>> captor = ArgumentCaptor.forClass(Specification.class);
        verify(ingestionFailureRepository).findAll(captor.capture(), any(Pageable.class));
        Specification<IngestionFailure> spec = captor.getValue();

        Root<IngestionFailure> rootMock = mock(Root.class, org.mockito.Mockito.withSettings().lenient());
        CriteriaQuery<?> queryMock = mock(CriteriaQuery.class, org.mockito.Mockito.withSettings().lenient());
        CriteriaBuilder cbMock = mock(CriteriaBuilder.class, org.mockito.Mockito.withSettings().lenient());
        Path pathMock = mock(Path.class, org.mockito.Mockito.withSettings().lenient());
        Predicate predMock = mock(Predicate.class, org.mockito.Mockito.withSettings().lenient());

        org.mockito.Mockito.doReturn(pathMock).when(rootMock).get(any(String.class));
        org.mockito.Mockito.doReturn(pathMock).when(rootMock).get(any(jakarta.persistence.metamodel.SingularAttribute.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).equal(any(), any());
        org.mockito.Mockito.doReturn(predMock).when(cbMock).greaterThanOrEqualTo(any(), any(OffsetDateTime.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).lessThan(any(), any(OffsetDateTime.class));
        org.mockito.Mockito.doReturn(pathMock).when(cbMock).lower(any());
        org.mockito.Mockito.doReturn(predMock).when(cbMock).like(any(), any(String.class), any(Character.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).or(any(Predicate[].class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).and(any(Predicate[].class));

        Predicate result = spec.toPredicate(rootMock, queryMock, cbMock);
        assertEquals(predMock, result);

        // Verify specific criteria builder invocations
        verify(cbMock).equal(pathMock, TestOrganizations.ORGANIZATION_ID);
        verify(cbMock).greaterThanOrEqualTo(eq(pathMock), any(OffsetDateTime.class));
        verify(cbMock).lessThan(eq(pathMock), any(OffsetDateTime.class));
        verify(cbMock).equal(pathMock, "T03");
        verify(cbMock).equal(pathMock, IngestionFailureStatus.FAILED);
        verify(cbMock).equal(pathMock, ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage.PAYLOAD);
        verify(cbMock).equal(pathMock, "USER_CREATED");
        verify(cbMock).like(pathMock, "%test\\%\\_\\\\val%", '\\');
        verify(pathMock).in(query.getSearchSourceTeams());
        verify(pathMock).in(query.getSearchEventTypes());
        verify(pathMock).in(query.getSearchReasons());
    }

    // --------------------------------------------------------------- history

    @Test
    @DisplayName("The history follows the requested order and falls back to the default page size")
    @SuppressWarnings("unchecked")
    void history_ascendingOrder_isPassedToTheRepository() {
        // GIVEN
        when(ingestedEventRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        IngestionHistoryQueryDto query = IngestionHistoryQueryDto.builder()
                .sort("eventType")
                .order(Sort.Direction.ASC).size(null).page(null).build();

        // WHEN
        IngestionPageDto<IngestedEventDto> page = service.history(query);

        // THEN
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(ingestedEventRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(IngestionHistoryQueryDto.DEFAULT_SIZE, pageable.getValue().getPageSize());
        assertEquals(Sort.Direction.ASC, pageable.getValue().getSort().getOrderFor("eventType").getDirection());
        assertEquals(Sort.Direction.DESC, pageable.getValue().getSort().getOrderFor("receivedAt").getDirection());
        assertEquals(List.of(), page.getContent());
    }

    @Test
    @DisplayName("The history with default column sort orders by instant and id")
    @SuppressWarnings("unchecked")
    void history_defaultInstantSort_ordersByInstantAndId() {
        // GIVEN
        when(ingestedEventRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        IngestionHistoryQueryDto query = IngestionHistoryQueryDto.builder()
                .sort("receivedAt")
                .order(Sort.Direction.ASC).size(null).page(null).build();

        // WHEN
        service.history(query);

        // THEN
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(ingestedEventRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(Sort.Direction.ASC, pageable.getValue().getSort().getOrderFor("receivedAt").getDirection());
        assertEquals(Sort.Direction.ASC, pageable.getValue().getSort().getOrderFor("id").getDirection());
    }

    @Test
    @DisplayName("history specification applies all filters when provided")
    @SuppressWarnings("unchecked")
    void history_specificationBuildsPredicatesForAllFilters() {
        // GIVEN
        actAsOrganization(TestOrganizations.ORGANIZATION_ID);
        IngestionHistoryQueryDto query = IngestionHistoryQueryDto.builder()
                .sourceTeam("T03")
                .eventType("CHALLENGE_SOLVED")
                .q("test%_\\val")
                .searchSourceTeams(List.of("T03", "T04"))
                .searchEventTypes(List.of("CHALLENGE_SOLVED"))
                .build();

        when(ingestedEventRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        // WHEN
        service.history(query);

        // THEN
        ArgumentCaptor<Specification<IngestedEvent>> captor = ArgumentCaptor.forClass(Specification.class);
        verify(ingestedEventRepository).findAll(captor.capture(), any(Pageable.class));
        Specification<IngestedEvent> spec = captor.getValue();

        Root<IngestedEvent> rootMock = mock(Root.class, org.mockito.Mockito.withSettings().lenient());
        CriteriaQuery<?> queryMock = mock(CriteriaQuery.class, org.mockito.Mockito.withSettings().lenient());
        CriteriaBuilder cbMock = mock(CriteriaBuilder.class, org.mockito.Mockito.withSettings().lenient());
        Path pathMock = mock(Path.class, org.mockito.Mockito.withSettings().lenient());
        Predicate predMock = mock(Predicate.class, org.mockito.Mockito.withSettings().lenient());

        org.mockito.Mockito.doReturn(pathMock).when(rootMock).get(any(String.class));
        org.mockito.Mockito.doReturn(pathMock).when(rootMock).get(any(jakarta.persistence.metamodel.SingularAttribute.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).equal(any(), any());
        org.mockito.Mockito.doReturn(predMock).when(cbMock).greaterThanOrEqualTo(any(), any(OffsetDateTime.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).lessThan(any(), any(OffsetDateTime.class));
        org.mockito.Mockito.doReturn(pathMock).when(cbMock).lower(any());
        org.mockito.Mockito.doReturn(predMock).when(cbMock).like(any(), any(String.class), any(Character.class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).or(any(Predicate[].class));
        org.mockito.Mockito.doReturn(predMock).when(cbMock).and(any(Predicate[].class));

        Predicate result = spec.toPredicate(rootMock, queryMock, cbMock);
        assertEquals(predMock, result);

        // Verify specific criteria builder invocations
        verify(cbMock).equal(pathMock, TestOrganizations.ORGANIZATION_ID);
        verify(cbMock).greaterThanOrEqualTo(eq(pathMock), any(OffsetDateTime.class));
        verify(cbMock).lessThan(eq(pathMock), any(OffsetDateTime.class));
        verify(cbMock).equal(pathMock, "T03");
        verify(cbMock).equal(pathMock, "CHALLENGE_SOLVED");
        verify(cbMock).like(pathMock, "%test\\%\\_\\\\val%", '\\');
        verify(pathMock).in(query.getSearchSourceTeams());
        verify(pathMock).in(query.getSearchEventTypes());
    }

    // ----------------------------------------------------------------- event

    @Test
    @DisplayName("The detail of an event carries the failures of the same eventId and team")
    void event_existing_returnsEventAndItsFailures() {
        // GIVEN
        UUID id = UUID.randomUUID();
        IngestedEvent event = new IngestedEvent();
        event.setSourceTeam("T03");
        event.setEventId("evt-1");
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        IngestionFailure failure = new IngestionFailure();
        IngestedEventDto eventDto = IngestedEventDto.builder().eventId("evt-1").build();
        IngestionFailureDto failureDto = IngestionFailureDto.builder().eventId("evt-1").build();
        when(ingestedEventRepository.findById(id)).thenReturn(Optional.of(event));
        when(ingestionFailureRepository.findPlatformTrace("T03", "evt-1", TestOrganizations.ORGANIZATION_ID))
                .thenReturn(List.of(failure));
        when(mapper.toEventDto(event)).thenReturn(eventDto);
        when(mapper.toFailureDto(failure)).thenReturn(failureDto);

        // WHEN
        IngestedEventDetailDto detail = service.event(id);

        // THEN
        assertSame(eventDto, detail.getEvent());
        assertEquals(List.of(failureDto), detail.getFailures());
    }

    @Test
    @DisplayName("An unknown event id is a 404")
    void event_unknown_isNotFound() {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(ingestedEventRepository.findById(id)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertThrows(ResourceNotFoundException.class, () -> service.event(id));
    }

    @Test
    @DisplayName("An organization account reads the event of its organization with the trace of that organization only")
    void event_organizationAccount_readsWithinItsOrganization() {
        // GIVEN
        UUID id = UUID.randomUUID();
        IngestedEvent event = new IngestedEvent();
        event.setSourceTeam("T03");
        event.setEventId("evt-1");
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(ingestedEventRepository.findByIdAndOrganizationId(id, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.of(event));
        when(ingestionFailureRepository.findBySourceTeamAndEventIdAndOrganizationIdOrderByFailedAtDesc("T03", "evt-1",
                TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of());
        actAsOrganization(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        service.event(id);

        // THEN
        verify(ingestedEventRepository, never()).findById(any());
        verify(ingestionFailureRepository, never()).findPlatformTrace(any(), any(), any());
    }

    @Test
    @DisplayName("An event of another organization is a 404 for an organization account")
    void event_ofAnotherOrganization_isNotFound() {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(ingestedEventRepository.findByIdAndOrganizationId(id, TestOrganizations.OTHER_ORGANIZATION_ID))
                .thenReturn(Optional.empty());
        actAsOrganization(TestOrganizations.OTHER_ORGANIZATION_ID);

        // WHEN / THEN
        assertThrows(ResourceNotFoundException.class, () -> service.event(id));
        verifyNoInteractions(ingestionFailureRepository);
    }

    private static void actAsOrganization(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
