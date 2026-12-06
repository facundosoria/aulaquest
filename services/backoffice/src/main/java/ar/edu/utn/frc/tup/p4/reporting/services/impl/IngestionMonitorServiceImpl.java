package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionListenerProbe;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSource;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSourceCatalog;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.EventTypeCountDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionConnectionState;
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
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionMonitorQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Every count of a period comes from the rows of that period (ingested_event
// by received_at, ingestion_failure by failed_at); the running totals of
// ingestion_counter are only shown as totals, never mixed into a period figure.
// The overview, the failures, the history and the event detail are scoped to the
// organization of an organization account (X-Organization-Id), like
// /health/freshness; without one they are platform-wide. A failure without
// organization is only listed to the platform.
/**
 * Read side of the ingestion monitor over an explicit period (V155): the state
 * of every source the catalog knows, the failures and the history.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class IngestionMonitorServiceImpl implements IngestionMonitorQuery {

    /** Period used when the request names none. */
    static final Duration DEFAULT_PERIOD = Duration.ofHours(24);

    /** Longest period accepted: the counts scan the rows of the period. */
    static final Duration MAX_PERIOD = Duration.ofDays(31);

    /** Start of the whole history (all=true). */
    static final OffsetDateTime ALL_HISTORY_START = OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    /** Decimals of the error rate. */
    static final int ERROR_RATE_SCALE = 4;

    /** Attribute of the team in both lists. */
    private static final String SOURCE_TEAM = "sourceTeam";

    /** Attribute of the event type in both lists. */
    private static final String EVENT_TYPE = "eventType";

    /** Known sources and the flag of each one. */
    private final IngestionSourceCatalog catalog;

    /** State of the listener of each topic in this instance. */
    private final IngestionListenerProbe listenerProbe;

    /** Running totals per team. */
    private final IngestionCounterRepository ingestionCounterRepository;

    /** Accepted events. */
    private final IngestedEventRepository ingestedEventRepository;

    /** Failed records. */
    private final IngestionFailureRepository ingestionFailureRepository;

    /** Row to DTO mapping. */
    private final IngestionMonitorMapper mapper;

    /** Source of the current instant. */
    private final Clock clock;

    /**
     * Summary and per-source state over a period.
     *
     * @param query period; the last 24 hours when omitted
     * @return the overview, with every known source even when disabled
     */
    @Override
    @Transactional(readOnly = true)
    public IngestionOverviewDto overview(IngestionPeriodQueryDto query) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        Period period = periodOf(query.getFrom(), query.getTo(), query.isAll(), now);
        return OrganizationContext.currentOrganizationId()
                .map(organizationId -> organizationOverview(organizationId, period, now))
                .orElseGet(() -> platformOverview(period, now));
    }

    private IngestionOverviewDto platformOverview(Period period, OffsetDateTime now) {
        Map<String, IngestionCounter> counters = ingestionCounterRepository.findAll().stream()
                .collect(Collectors.toMap(IngestionCounter::getSourceTeam, Function.identity()));
        Map<String, List<SourceEventTypeCount>> typeCounts = ingestedEventRepository
                .countBySourceTeamAndEventType(period.from(), period.to()).stream()
                .collect(Collectors.groupingBy(SourceEventTypeCount::getSourceTeam));
        Map<String, List<SourceFailureCount>> failureCounts = ingestionFailureRepository
                .countBySourceTeamAndStatus(period.from(), period.to()).stream()
                .collect(Collectors.groupingBy(SourceFailureCount::getSourceTeam));
        Map<String, Long> detailedDeadLetters = ingestionFailureRepository.countDeadLetteredBySourceTeam().stream()
                .collect(Collectors.toMap(SourceDeadLetterCount::getSourceTeam, SourceDeadLetterCount::getFailures));

        List<IngestionSourceOverviewDto> sources = catalog.sources().stream()
                .map(source -> sourceOverview(source, counters.get(source.sourceTeam()),
                        typeCounts.getOrDefault(source.sourceTeam(), List.of()),
                        failureCounts.getOrDefault(source.sourceTeam(), List.of()),
                        detailedDeadLetters.getOrDefault(source.sourceTeam(), 0L)))
                .toList();
        return summarize(sources, period, now);
    }

    // ingestion_counter has no organization, so an organization account never
    // reads it: its totals are rebuilt from the events and failures that carry
    // its organization_id. Every source of the catalog is still listed. The
    // duplicates are only counted platform-wide (a discarded redelivery records
    // no organization), so an organization reports none.
    private IngestionOverviewDto organizationOverview(UUID organizationId, Period period, OffsetDateTime now) {
        Map<String, SourceEventTotals> totals = ingestedEventRepository
                .summarizeBySourceTeamForOrganization(organizationId).stream()
                .collect(Collectors.toMap(SourceEventTotals::getSourceTeam, Function.identity()));
        Map<String, List<SourceEventTypeCount>> typeCounts = ingestedEventRepository
                .countBySourceTeamAndEventTypeForOrganization(period.from(), period.to(), organizationId).stream()
                .collect(Collectors.groupingBy(SourceEventTypeCount::getSourceTeam));
        Map<String, List<SourceFailureCount>> failureCounts = ingestionFailureRepository
                .countBySourceTeamAndStatusForOrganization(period.from(), period.to(), organizationId).stream()
                .collect(Collectors.groupingBy(SourceFailureCount::getSourceTeam));
        Map<String, Long> deadLettered = ingestionFailureRepository
                .countDeadLetteredBySourceTeamForOrganization(organizationId).stream()
                .collect(Collectors.toMap(SourceDeadLetterCount::getSourceTeam, SourceDeadLetterCount::getFailures));

        List<IngestionSourceOverviewDto> sources = catalog.sources().stream()
                .map(source -> sourceOverview(source,
                        organizationCounter(source.sourceTeam(), totals.get(source.sourceTeam()),
                                deadLettered.getOrDefault(source.sourceTeam(), 0L)),
                        typeCounts.getOrDefault(source.sourceTeam(), List.of()),
                        failureCounts.getOrDefault(source.sourceTeam(), List.of()),
                        deadLettered.getOrDefault(source.sourceTeam(), 0L)))
                .toList();
        return summarize(sources, period, now);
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
     * Failures of a period, newest first.
     *
     * @param query filters, period and page
     * @return the page of failures
     */
    @Override
    @Transactional(readOnly = true)
    public IngestionPageDto<IngestionFailureDto> failures(IngestionFailureQueryDto query) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        Period period = periodOf(query.getFrom(), query.getTo(), query.isAll(), now);
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        Specification<IngestionFailure> spec = (root, criteria, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            organizationId.ifPresent(orgId -> predicates.add(builder.equal(root.get("organizationId"), orgId)));
            predicates.add(builder.greaterThanOrEqualTo(root.<OffsetDateTime>get("failedAt"), period.from()));
            predicates.add(builder.lessThan(root.<OffsetDateTime>get("failedAt"), period.to()));
            if (hasText(query.getSourceTeam())) {
                predicates.add(builder.equal(root.get(SOURCE_TEAM), query.getSourceTeam().trim()));
            }
            if (query.getStatus() != null) {
                predicates.add(builder.equal(root.get("status"), query.getStatus()));
            }
            if (query.getStage() != null) {
                predicates.add(builder.equal(root.get("stage"), query.getStage()));
            }
            if (hasText(query.getEventType())) {
                predicates.add(builder.equal(root.get(EVENT_TYPE), query.getEventType().trim()));
            }
            if (hasText(query.getQ())) {
                List<Predicate> matches = new ArrayList<>();
                matches.add(builder.like(builder.lower(root.<String>get(EVENT_TYPE)), likePattern(query.getQ()),
                        '\\'));
                addIn(matches, root.get(SOURCE_TEAM), query.getSearchSourceTeams());
                addIn(matches, root.get(EVENT_TYPE), query.getSearchEventTypes());
                addIn(matches, root.get("reasonCode"), query.getSearchReasons());
                predicates.add(builder.or(matches.toArray(new Predicate[0])));
            }
            return builder.and(predicates.toArray(new Predicate[0]));
        };
        Sort sort = sortOf(query.getSort(), query.getOrder(), "failedAt");
        Page<IngestionFailure> page = ingestionFailureRepository.findAll(spec,
                PageRequest.of(pageOf(query.getPage()), sizeOf(query.getSize(), IngestionFailureQueryDto.DEFAULT_SIZE),
                        sort));
        return IngestionPageDto.of(page, mapper::toFailureDto);
    }

    /**
     * Accepted events of a period, in the requested order.
     *
     * @param query filters, period, order and page
     * @return the page of events
     */
    @Override
    @Transactional(readOnly = true)
    public IngestionPageDto<IngestedEventDto> history(IngestionHistoryQueryDto query) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        Period period = periodOf(query.getFrom(), query.getTo(), query.isAll(), now);
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        Specification<IngestedEvent> spec = (root, criteria, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            organizationId.ifPresent(orgId -> predicates.add(builder.equal(root.get("organizationId"), orgId)));
            predicates.add(builder.greaterThanOrEqualTo(root.<OffsetDateTime>get("receivedAt"), period.from()));
            predicates.add(builder.lessThan(root.<OffsetDateTime>get("receivedAt"), period.to()));
            if (hasText(query.getSourceTeam())) {
                predicates.add(builder.equal(root.get(SOURCE_TEAM), query.getSourceTeam().trim()));
            }
            if (hasText(query.getEventType())) {
                predicates.add(builder.equal(root.get(EVENT_TYPE), query.getEventType().trim()));
            }
            if (hasText(query.getQ())) {
                List<Predicate> matches = new ArrayList<>();
                matches.add(builder.like(builder.lower(root.<String>get(EVENT_TYPE)), likePattern(query.getQ()),
                        '\\'));
                addIn(matches, root.get(SOURCE_TEAM), query.getSearchSourceTeams());
                addIn(matches, root.get(EVENT_TYPE), query.getSearchEventTypes());
                predicates.add(builder.or(matches.toArray(new Predicate[0])));
            }
            return builder.and(predicates.toArray(new Predicate[0]));
        };
        Sort sort = sortOf(query.getSort(), query.getOrder(), "receivedAt");
        Page<IngestedEvent> page = ingestedEventRepository.findAll(spec,
                PageRequest.of(pageOf(query.getPage()), sizeOf(query.getSize(), IngestionHistoryQueryDto.DEFAULT_SIZE),
                        sort));
        return IngestionPageDto.of(page, mapper::toEventDto);
    }

    // An event of another organization answers as one that does not exist, so
    // an organization account cannot tell whether an id is in use.
    /**
     * One accepted event with the failures of the same event before it.
     *
     * @param id row of the event in ingested_event
     * @return the event and its trace
     */
    @Override
    @Transactional(readOnly = true)
    public IngestedEventDetailDto event(UUID id) {
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        IngestedEvent event = organizationId
                .map(orgId -> ingestedEventRepository.findByIdAndOrganizationId(id, orgId))
                .orElseGet(() -> ingestedEventRepository.findById(id))
                .orElseThrow(() -> new ResourceNotFoundException("Ingested event " + id + " not found"));
        List<IngestionFailure> trace = organizationId.isPresent()
                ? ingestionFailureRepository.findBySourceTeamAndEventIdAndOrganizationIdOrderByFailedAtDesc(
                        event.getSourceTeam(), event.getEventId(), event.getOrganizationId())
                : ingestionFailureRepository.findPlatformTrace(event.getSourceTeam(), event.getEventId(),
                        event.getOrganizationId());
        List<IngestionFailureDto> failures = trace.stream()
                .map(mapper::toFailureDto)
                .toList();
        return IngestedEventDetailDto.builder()
                .event(mapper.toEventDto(event))
                .failures(failures)
                .build();
    }

    private IngestionSourceOverviewDto sourceOverview(IngestionSource source, IngestionCounter counter,
            List<SourceEventTypeCount> typeCounts, List<SourceFailureCount> failureCounts,
            long detailedDeadLetters) {
        IngestionListenerProbe.ListenerState listener = listenerProbe.stateOf(source.topic());
        long processed = typeCounts.stream().mapToLong(SourceEventTypeCount::getEvents).sum();
        long open = failuresWith(failureCounts, IngestionFailureStatus.FAILED);
        long recovered = failuresWith(failureCounts, IngestionFailureStatus.RECOVERED);
        long totalDeadLettered = counter == null ? 0L : counter.getDeadLettered();
        List<EventTypeCountDto> eventTypes = typeCounts.stream()
                .sorted(Comparator.comparingLong(SourceEventTypeCount::getEvents).reversed()
                        .thenComparing(SourceEventTypeCount::getEventType))
                .map(count -> new EventTypeCountDto(count.getEventType(), count.getEvents()))
                .toList();
        return IngestionSourceOverviewDto.builder()
                .sourceTeam(source.sourceTeam())
                .topic(source.topic())
                .consumer(source.consumer())
                .enabled(source.enabled())
                .disabledReason(source.disabledReason())
                .status(status(source.enabled(), listener.state(), open, processed))
                .connection(listener.state())
                .assignedPartitions(listener.assignedPartitions())
                .lastEventAt(counter == null ? null : counter.getLastEventAt())
                .lastFailureAt(failureCounts.stream()
                        .map(SourceFailureCount::getLastFailedAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null))
                .eventsProcessed(processed)
                .failures(open + recovered)
                .openFailures(open)
                .recoveredFailures(recovered)
                .eventTypes(eventTypes)
                .totalProcessed(counter == null ? 0L : counter.getEventsProcessed())
                .totalDuplicates(counter == null ? 0L : counter.getDuplicatesDiscarded())
                .totalDeadLettered(totalDeadLettered)
                .deadLetteredWithoutDetail(Math.max(0L, totalDeadLettered - detailedDeadLetters))
                .build();
    }

    // The order of the checks is the order of IngestionSourceStatus: a source
    // nobody reads cannot be judged by its events, and a failing one is not
    // healthy only because other events got through.
    /**
     * State of a source in the period.
     * @param enabled whether the Backoffice ingests the source
     * @param connection state of its listener
     * @param openFailures failures of the period nothing recovered
     * @param processed events accepted in the period
     * @return the state
     */
    static IngestionSourceStatus status(boolean enabled, IngestionConnectionState connection, long openFailures,
            long processed) {
        if (!enabled) {
            return IngestionSourceStatus.DISABLED;
        }
        if (connection != IngestionConnectionState.CONNECTED) {
            return IngestionSourceStatus.DISCONNECTED;
        }
        if (openFailures > 0) {
            return IngestionSourceStatus.FAILING;
        }
        return processed > 0 ? IngestionSourceStatus.ACTIVE : IngestionSourceStatus.IDLE;
    }

    // A failure is one record, counted once whatever its status: the open and
    // the recovered ones add up to the failures of the period, never more.
    /**
     * Share of the period's records that failed, rounded half up to 4 decimals.
     *
     * @param processed events accepted in the period
     * @param failures failures recorded in the period
     * @return a rate between 0 and 1, or null when the period had no record
     */
    static BigDecimal errorRate(long processed, long failures) {
        long total = processed + failures;
        if (total <= 0) {
            return null;
        }
        return BigDecimal.valueOf(failures).divide(BigDecimal.valueOf(total), ERROR_RATE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Period of a request in UTC; to defaults to now, from to 24 h before to.
     *
     * @param from requested start, may be null
     * @param to requested end, may be null
     * @param now current instant
     * @return the period
     */
    static Period resolvePeriod(OffsetDateTime from, OffsetDateTime to, OffsetDateTime now) {
        OffsetDateTime end = to == null ? now : to.withOffsetSameInstant(ZoneOffset.UTC);
        OffsetDateTime start = from == null ? end.minus(DEFAULT_PERIOD) : from.withOffsetSameInstant(ZoneOffset.UTC);
        if (!start.isBefore(end)) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("field", "from"), "from must be before to");
        }
        if (Duration.between(start, end).compareTo(MAX_PERIOD) > 0) {
            throw new BackofficeException(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_OUT_OF_RANGE,
                    Map.of("field", "from", "max_days", MAX_PERIOD.toDays()),
                    "the period between from and to must not exceed " + MAX_PERIOD.toDays() + " days");
        }
        return new Period(start, end);
    }

    // The whole history starts at the epoch: no row is older, and the 31-day
    // limit does not apply because the admin asked for everything on purpose.
    /**
     * The whole history up to to, in UTC; to defaults to now.
     *
     * @param to requested end, may be null
     * @param now current instant
     * @return the period
     */
    static Period wholeHistory(OffsetDateTime to, OffsetDateTime now) {
        return new Period(ALL_HISTORY_START, to == null ? now : to.withOffsetSameInstant(ZoneOffset.UTC));
    }

    private static Period periodOf(OffsetDateTime from, OffsetDateTime to, boolean all, OffsetDateTime now) {
        return all ? wholeHistory(to, now) : resolvePeriod(from, to, now);
    }

    private static IngestionOverviewDto summarize(List<IngestionSourceOverviewDto> sources, Period period,
            OffsetDateTime now) {
        long processed = sources.stream().mapToLong(IngestionSourceOverviewDto::getEventsProcessed).sum();
        long open = sources.stream().mapToLong(IngestionSourceOverviewDto::getOpenFailures).sum();
        long recovered = sources.stream().mapToLong(IngestionSourceOverviewDto::getRecoveredFailures).sum();
        return IngestionOverviewDto.builder()
                .from(period.from())
                .to(period.to())
                .generatedAt(now)
                .sourcesTotal(sources.size())
                .sourcesActive(countWith(sources, IngestionSourceStatus.ACTIVE))
                .sourcesIdle(countWith(sources, IngestionSourceStatus.IDLE))
                .sourcesFailing(countWith(sources, IngestionSourceStatus.FAILING))
                .sourcesDisconnected(countWith(sources, IngestionSourceStatus.DISCONNECTED))
                .sourcesDisabled(countWith(sources, IngestionSourceStatus.DISABLED))
                .eventsProcessed(processed)
                .failures(open + recovered)
                .openFailures(open)
                .recoveredFailures(recovered)
                .errorRate(errorRate(processed, open + recovered))
                .lastProcessedAt(sources.stream()
                        .map(IngestionSourceOverviewDto::getLastEventAt)
                        .filter(Objects::nonNull)
                        .max(Comparator.naturalOrder())
                        .orElse(null))
                .sources(sources)
                .build();
    }

    private static int countWith(List<IngestionSourceOverviewDto> sources, IngestionSourceStatus status) {
        return (int) sources.stream().filter(source -> source.getStatus() == status).count();
    }

    private static long failuresWith(List<SourceFailureCount> counts, IngestionFailureStatus status) {
        return counts.stream()
                .filter(count -> count.getStatus() == status)
                .mapToLong(SourceFailureCount::getFailures)
                .sum();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    // The client resolves the visible names (source, event, reason) to codes:
    // an empty list adds nothing, so the text alone still searches the type.
    private static <T> void addIn(List<Predicate> matches, Path<T> path, List<? extends T> values) {
        if (values != null && !values.isEmpty()) {
            matches.add(path.in(values));
        }
    }

    // The searched text is literal: % and _ typed by the admin match
    // themselves, not any character.
    private static String likePattern(String text) {
        String escaped = text.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    // The DTO only lets through the columns of its list. Rows that tie on the
    // column keep the newest first, and the id makes the order stable, so a
    // row never shows on two pages.
    private static Sort sortOf(String column, Sort.Direction order, String instant) {
        Sort.Direction direction = order == null ? Sort.Direction.DESC : order;
        if (!hasText(column) || instant.equals(column)) {
            return Sort.by(new Sort.Order(direction, instant), new Sort.Order(direction, "id"));
        }
        return Sort.by(new Sort.Order(direction, column), Sort.Order.desc(instant), Sort.Order.desc("id"));
    }

    private static int pageOf(Integer page) {
        return page == null || page < 0 ? 0 : page;
    }

    private static int sizeOf(Integer size, int defaultSize) {
        return size == null || size < 1 ? defaultSize : size;
    }

    /**
     * Resolved period of a request, in UTC.
     *
     * @param from start, inclusive
     * @param to end, exclusive
     */
    record Period(OffsetDateTime from, OffsetDateTime to) {
    }
}
