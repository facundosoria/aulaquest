package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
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
import ar.edu.utn.frc.tup.p4.reporting.services.IngestedEventQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionStatsQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Read side of the ingestion monitor (S7, HU08/HU10): per-team counters with
 * their freshness, and the latest accepted events.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestionReportServiceImpl implements IngestionStatsQuery, IngestedEventQuery {

    /** Global parameter holding the freshness threshold in minutes. */
    static final String FRESHNESS_PARAMETER_KEY = "PAR-23";

    /** Threshold used while PAR-23 is not configured or holds an invalid value. */
    static final int DEFAULT_THRESHOLD_MINUTES = 15;

    /** Upper bound of the latest-events page. */
    static final int MAX_EVENTS_LIMIT = 200;

    /** Last page of the events that can be asked for: it bounds the offset. */
    static final int MAX_EVENTS_PAGE = 1_000;

    /** Error ratio above which a fresh team is DEGRADED: 5% to the DLT. */
    static final BigDecimal DEGRADED_ERROR_RATIO = new BigDecimal("0.05");

    /** Decimals of the error ratio. */
    static final int ERROR_RATIO_SCALE = 4;

    /** Window of the recent-events count. */
    static final Duration RECENT_EVENTS_WINDOW = Duration.ofHours(1);

    /** Per-team running totals. */
    private final IngestionCounterRepository ingestionCounterRepository;

    /** Append-only store of the accepted events. */
    private final IngestedEventRepository ingestedEventRepository;

    /** Failures of each organization, source of its dead letter count. */
    private final IngestionFailureRepository ingestionFailureRepository;

    /** Source of PAR-23. */
    private final GlobalParameterService globalParameterService;

    /** Entity to DTO mapping. */
    private final ModelMapper modelMapper;

    /** Course and challenge of each event; no course means a platform event. */
    private final EventCourseResolver eventCourseResolver;

    // Deliberately not @Transactional: a missing PAR-23 makes findByKey throw
    // inside its own transaction, which marks any enclosing one rollback-only;
    // the fallback to 15 would then end in UnexpectedRollbackException (500).
    // ingestion_counter has no organization, so its totals are platform-wide.
    // An organization caller never reads them: its numbers are rebuilt from the
    // events and failures that carry its organization_id. The source teams listed
    // still come from the counters, so an organization with no activity sees
    // every source with zero events instead of an empty screen.
    /**
     * Counters and freshness of every source team, sorted by team. An
     * organization caller only gets the numbers of its own organization; the
     * platform gets the platform-wide counters.
     *
     * @return one entry per source team, empty when none was recorded
     */
    @Override
    public List<SourceIngestionStatsDto> findAllSourceStats() {
        return sourceStats();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<SourceIngestionStatsDto> findStatsForReport() {
        return sourceStats();
    }

    private List<SourceIngestionStatsDto> sourceStats() {
        int thresholdMinutes = freshnessThresholdMinutes();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime since = now.minus(RECENT_EVENTS_WINDOW);
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        return organizationId
                .map(orgId -> organizationStats(orgId, thresholdMinutes, now, since))
                .orElseGet(() -> platformStats(thresholdMinutes, now, since));
    }

    private List<SourceIngestionStatsDto> platformStats(int thresholdMinutes, OffsetDateTime now,
            OffsetDateTime since) {
        Map<String, Long> eventsLastHour = ingestedEventRepository.countBySourceTeamReceivedSince(since).stream()
                .collect(Collectors.toMap(SourceEventCount::getSourceTeam, SourceEventCount::getEvents));
        return ingestionCounterRepository.findAllByOrderBySourceTeamAsc().stream()
                .map(counter -> toStats(counter, thresholdMinutes, now,
                        eventsLastHour.getOrDefault(counter.getSourceTeam(), 0L)))
                .toList();
    }

    // Duplicates are only counted platform-wide (no organization is recorded
    // when a redelivery is discarded), so an organization reports none.
    private List<SourceIngestionStatsDto> organizationStats(UUID organizationId, int thresholdMinutes,
            OffsetDateTime now, OffsetDateTime since) {
        Map<String, SourceEventTotals> totals = ingestedEventRepository
                .summarizeBySourceTeamForOrganization(organizationId).stream()
                .collect(Collectors.toMap(SourceEventTotals::getSourceTeam, Function.identity()));
        Map<String, Long> eventsLastHour = ingestedEventRepository
                .countBySourceTeamReceivedSinceForOrganization(organizationId, since).stream()
                .collect(Collectors.toMap(SourceEventCount::getSourceTeam, SourceEventCount::getEvents));
        Map<String, Long> deadLettered = ingestionFailureRepository
                .countDeadLetteredBySourceTeamForOrganization(organizationId).stream()
                .collect(Collectors.toMap(SourceDeadLetterCount::getSourceTeam, SourceDeadLetterCount::getFailures));
        return ingestionCounterRepository.findAllByOrderBySourceTeamAsc().stream()
                .map(platform -> toStats(
                        organizationCounter(platform.getSourceTeam(), totals.get(platform.getSourceTeam()),
                                deadLettered.getOrDefault(platform.getSourceTeam(), 0L)),
                        thresholdMinutes, now, eventsLastHour.getOrDefault(platform.getSourceTeam(), 0L)))
                .toList();
    }

    private static IngestionCounter organizationCounter(String sourceTeam, SourceEventTotals totals,
            long deadLettered) {
        IngestionCounter counter = IngestionCounter.emptyFor(sourceTeam);
        counter.setDeadLettered(deadLettered);
        if (totals != null) {
            counter.setEventsProcessed(totals.getEvents());
            counter.setLastEventAt(totals.getLastReceivedAt());
        }
        return counter;
    }

    /**
     * Latest accepted events, newest first. An organization caller only sees
     * the events of its organization; the platform sees every event.
     *
     * @param sourceTeam team to filter by; null or blank returns every team
     * @param limit maximum number of events, between 1 and 200
     * @return the events, empty when none matches
     */
    @Override
    @Transactional(readOnly = true)
    public List<IngestedEventDto> findLatestEvents(String sourceTeam, int limit) {
        return findLatestEvents(sourceTeam, limit, 0);
    }

    /**
     * One page of the latest accepted events, newest first.
     * @param sourceTeam team to filter by; null or blank returns every team
     * @param limit events per page, between 1 and 200
     * @param pageNumber zero-based page, between 0 and 1000
     * @return the events of that page, empty when it is past the last one
     */
    @Override
    @Transactional(readOnly = true)
    public List<IngestedEventDto> findLatestEvents(String sourceTeam, int limit, int pageNumber) {
        if (limit < 1 || limit > MAX_EVENTS_LIMIT) {
            throw new IllegalArgumentException("Limit must be between 1 and " + MAX_EVENTS_LIMIT);
        }
        if (pageNumber < 0 || pageNumber > MAX_EVENTS_PAGE) {
            throw new IllegalArgumentException("Page must be between 0 and " + MAX_EVENTS_PAGE);
        }
        PageRequest page = PageRequest.of(pageNumber, limit);
        String team = sourceTeam == null || sourceTeam.isBlank() ? null : sourceTeam.trim();
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        List<IngestedEvent> events = organizationId
                .map(orgId -> organizationEvents(orgId, team, page))
                .orElseGet(() -> platformEvents(team, page));
        return events.stream()
                .map(this::toDto)
                .toList();
    }

    private List<IngestedEvent> organizationEvents(UUID organizationId, String team, PageRequest page) {
        return team == null
                ? ingestedEventRepository.findByOrganizationIdOrderByReceivedAtDescIdDesc(organizationId, page)
                : ingestedEventRepository.findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(
                        organizationId, team, page);
    }

    private List<IngestedEvent> platformEvents(String team, PageRequest page) {
        return team == null
                ? ingestedEventRepository.findAllByOrderByReceivedAtDescIdDesc(page)
                : ingestedEventRepository.findBySourceTeamOrderByReceivedAtDescIdDesc(team, page);
    }

    /**
     * Maps an event and tells if it is of a course or the platform (S3-19).
     *
     * @param event accepted event
     * @return the event without its payload, with its course, scope and challenge
     */
    private IngestedEventDto toDto(IngestedEvent event) {
        IngestedEventDto dto = modelMapper.map(event, IngestedEventDto.class);
        String courseId = eventCourseResolver.courseIdOf(event.getPayload());
        dto.setCourseId(courseId);
        dto.setScope(courseId == null ? IngestionScope.PLATFORM : IngestionScope.COURSE);
        dto.setChallengeId(eventCourseResolver.challengeIdOf(event.getPayload()));
        return dto;
    }

    /**
     * Freshness threshold from PAR-23, or 15 when missing or not a positive number.
     *
     * @return the threshold in minutes
     */
    @Override
    public int freshnessThresholdMinutes() {
        ParameterResponseDto parameter;
        try {
            parameter = globalParameterService.findByKey(FRESHNESS_PARAMETER_KEY);
        } catch (ParameterNotFoundException e) {
            return DEFAULT_THRESHOLD_MINUTES;
        }
        if (parameter.getValue() instanceof Number minutes && minutes.intValue() > 0) {
            return minutes.intValue();
        }
        log.warn("{} holds an invalid freshness threshold '{}', using {} minutes",
                FRESHNESS_PARAMETER_KEY, parameter.getValue(), DEFAULT_THRESHOLD_MINUTES);
        return DEFAULT_THRESHOLD_MINUTES;
    }

    // A team is fresh while the whole minutes since its last event do not
    // exceed the threshold: with 15, 15 minutes is still fresh and 16 is stale.
    // A team that never published is stale, there is no fresh data from it.
    /**
     * Builds the stats of one team at a given instant.
     * @param counter the team's running totals
     * @param thresholdMinutes freshness threshold in minutes
     * @param now instant the report is computed at
     * @param eventsLastHour events of the team accepted in the hour before now
     * @return the team's stats
     */
    static SourceIngestionStatsDto toStats(IngestionCounter counter, int thresholdMinutes, OffsetDateTime now,
            long eventsLastHour) {
        OffsetDateTime lastEventAt = counter.getLastEventAt();
        Long minutesSinceLastEvent = lastEventAt == null
                ? null
                : Math.max(0L, Duration.between(lastEventAt, now).toMinutes());
        boolean stale = minutesSinceLastEvent == null || minutesSinceLastEvent > thresholdMinutes;
        BigDecimal errorRatio = errorRatio(counter.getEventsProcessed(), counter.getDeadLettered());
        return SourceIngestionStatsDto.builder()
                .sourceTeam(counter.getSourceTeam())
                .lastEventAt(lastEventAt)
                .eventsProcessed(counter.getEventsProcessed())
                .duplicatesDiscarded(counter.getDuplicatesDiscarded())
                .deadLettered(counter.getDeadLettered())
                .stale(stale)
                .minutesSinceLastEvent(minutesSinceLastEvent)
                .thresholdMinutes(thresholdMinutes)
                .eventsLastHour(eventsLastHour)
                .errorRatio(errorRatio)
                .healthStatus(healthStatus(stale, errorRatio))
                .build();
    }

    // Duplicates are redeliveries of events already counted, so they are
    // neither successes nor errors. The ratio is cumulative, like the counters.
    /**
     * Share of the team's events that went to the DLT, rounded half up to 4 decimals.
     *
     * @param eventsProcessed events accepted for the first time
     * @param deadLettered events forwarded to the Dead Letter Topic
     * @return a ratio between 0 and 1, zero when the team has no events
     */
    static BigDecimal errorRatio(long eventsProcessed, long deadLettered) {
        long total = eventsProcessed + deadLettered;
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(ERROR_RATIO_SCALE);
        }
        return BigDecimal.valueOf(deadLettered)
                .divide(BigDecimal.valueOf(total), ERROR_RATIO_SCALE, RoundingMode.HALF_UP);
    }

    // The rounded ratio is compared, so the light always agrees with the
    // number the front shows: 0.0500 is HEALTHY and 0.0501 is DEGRADED.
    /**
     * Health light of a team: STALE wins, then DEGRADED above 5% of errors.
     *
     * @param stale whether the team is past the freshness threshold
     * @param errorRatio the team's rounded error ratio
     * @return the light to show
     */
    static IngestionHealthStatus healthStatus(boolean stale, BigDecimal errorRatio) {
        if (stale) {
            return IngestionHealthStatus.STALE;
        }
        if (errorRatio.compareTo(DEGRADED_ERROR_RATIO) > 0) {
            return IngestionHealthStatus.DEGRADED;
        }
        return IngestionHealthStatus.HEALTHY;
    }
}
