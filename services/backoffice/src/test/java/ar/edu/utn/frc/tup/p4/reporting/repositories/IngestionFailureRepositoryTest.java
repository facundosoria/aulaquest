package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionListenerProbe;
import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionSourceCatalog;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDetailDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionHistoryQueryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionPageDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.mappers.IngestionMonitorMapper;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.IngestionMonitorServiceImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Sort;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Checks the queries of the ingestion monitor (V57) over a real database: the
 * recovery of a failure, the period counts and the filters of the lists.
 */
@Tag("integration")
@DataJpaTest
class IngestionFailureRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private static final UUID ORG_A = TestOrganizations.ORGANIZATION_ID;
    private static final UUID ORG_B = TestOrganizations.OTHER_ORGANIZATION_ID;

    @Autowired
    private IngestionFailureRepository failureRepository;

    @Autowired
    private IngestedEventRepository eventRepository;

    @Autowired
    private IngestionCounterRepository counterRepository;

    private IngestionMonitorServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new IngestionMonitorServiceImpl(mock(IngestionSourceCatalog.class),
                mock(IngestionListenerProbe.class), counterRepository, eventRepository, failureRepository,
                new IngestionMonitorMapper(new ModelMapper(), mock(EventCourseResolver.class)),
                Clock.fixed(NOW, ZoneId.of("UTC")));
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void actAsOrganization(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static void actAsPlatform() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    private IngestionFailure failure(String team, String eventId, IngestionFailureReason reason,
            boolean deadLettered, OffsetDateTime failedAt, String detail) {
        return failure(team, eventId, ORG_A, reason, deadLettered, failedAt, detail);
    }

    private IngestionFailure failure(String team, String eventId, UUID organizationId, IngestionFailureReason reason,
            boolean deadLettered, OffsetDateTime failedAt, String detail) {
        IngestionFailure failure = new IngestionFailure();
        failure.setOrganizationId(organizationId);
        failure.setSourceTeam(team);
        failure.setTopic("challenges.events");
        failure.setKafkaPartition(0);
        failure.setKafkaOffset(1L);
        failure.setEventId(eventId);
        failure.setEventType("CHALLENGE_COMPLETED");
        failure.setConsumer("challenges-results-consumer");
        failure.setReasonCode(reason);
        failure.setStage(reason.stage());
        failure.setDetail(detail);
        failure.setDeadLettered(deadLettered);
        failure.setAttempts(1);
        failure.setStatus(IngestionFailureStatus.FAILED);
        failure.setFailedAt(failedAt);
        return failureRepository.saveAndFlush(failure);
    }

    private IngestedEvent event(String team, String eventId, String type, String producer,
            OffsetDateTime receivedAt) {
        return event(team, eventId, ORG_A, type, producer, receivedAt);
    }

    private IngestedEvent event(String team, String eventId, UUID organizationId, String type, String producer,
            OffsetDateTime receivedAt) {
        IngestedEvent event = new IngestedEvent();
        event.setOrganizationId(organizationId);
        event.setEventId(eventId);
        event.setSourceTeam(team);
        event.setTopic(team + ".topic");
        event.setEventType(type);
        event.setProducer(producer);
        event.setOccurredAt(receivedAt);
        event.setReceivedAt(receivedAt);
        return eventRepository.saveAndFlush(event);
    }

    @Test
    @DisplayName("Processing an event recovers only the open failures of its eventId and team")
    void markRecovered_recoversOnlyTheOpenFailuresOfTheEvent() {
        // GIVEN
        IngestionFailure sameEvent = failure("T03", "evt-1", IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusHours(2), null);
        IngestionFailure otherTeam = failure("T05", "evt-1", IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusHours(2), null);
        IngestionFailure otherEvent = failure("T03", "evt-2", IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusHours(2), null);

        // WHEN
        int recovered = failureRepository.markRecovered("T03", "evt-1", ORG_A, NOW_UTC,
                IngestionFailureStatus.RECOVERED);

        // THEN
        assertEquals(1, recovered);
        IngestionFailure reloaded = failureRepository.findById(sameEvent.getId()).orElseThrow();
        assertEquals(IngestionFailureStatus.RECOVERED, reloaded.getStatus());
        assertNotNull(reloaded.getRecoveredAt());
        assertEquals(IngestionFailureStatus.FAILED,
                failureRepository.findById(otherTeam.getId()).orElseThrow().getStatus());
        assertEquals(IngestionFailureStatus.FAILED,
                failureRepository.findById(otherEvent.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("The period counts split each team by status and leave out failures outside [from, to)")
    void countBySourceTeamAndStatus_countsOnlyThePeriod() {
        // GIVEN
        failure("T03", "a", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusHours(1), null);
        failure("T03", "b", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusHours(2), null);
        failure("T03", "c", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusDays(3), null);
        failure("T03", "d", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC, null);
        failureRepository.markRecovered("T03", "b", ORG_A, NOW_UTC, IngestionFailureStatus.RECOVERED);

        // WHEN
        List<SourceFailureCount> counts = failureRepository.countBySourceTeamAndStatus(NOW_UTC.minusDays(1), NOW_UTC);

        // THEN
        Map<IngestionFailureStatus, Long> byStatus = counts.stream()
                .collect(Collectors.toMap(SourceFailureCount::getStatus, SourceFailureCount::getFailures));
        assertEquals(Map.of(IngestionFailureStatus.FAILED, 1L, IngestionFailureStatus.RECOVERED, 1L), byStatus);
    }

    @Test
    @DisplayName("Only the failures that went to the DLT count against ingestion_counter.dead_lettered")
    void countDeadLetteredBySourceTeam_leavesOutProcessingFailures() {
        // GIVEN
        failure("T02", "a", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC, null);
        failure("T02", "b", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC, null);

        // WHEN
        List<SourceDeadLetterCount> counts = failureRepository.countDeadLetteredBySourceTeam();

        // THEN
        assertEquals(1, counts.size());
        assertEquals("T02", counts.get(0).getSourceTeam());
        assertEquals(1L, counts.get(0).getFailures());
    }

    @Test
    @DisplayName("Accepted events of the period are counted per team and type")
    void countBySourceTeamAndEventType_groupsThePeriod() {
        // GIVEN
        event("T02", "e1", "COURSE_CREATED", "tema-02", NOW_UTC.minusHours(1));
        event("T02", "e2", "COURSE_CREATED", "tema-02", NOW_UTC.minusHours(2));
        event("T02", "e3", "COURSE_CLOSED", "tema-02", NOW_UTC.minusHours(3));
        event("T02", "e4", "COURSE_CREATED", "tema-02", NOW_UTC.minusDays(2));

        // WHEN
        List<SourceEventTypeCount> counts = eventRepository.countBySourceTeamAndEventType(NOW_UTC.minusDays(1),
                NOW_UTC);

        // THEN
        Map<String, Long> byType = counts.stream()
                .collect(Collectors.toMap(SourceEventTypeCount::getEventType, SourceEventTypeCount::getEvents));
        assertEquals(Map.of("COURSE_CREATED", 2L, "COURSE_CLOSED", 1L), byType);
    }

    @Test
    @DisplayName("The failures list filters by team, status and stage and searches the event type ignoring case")
    void failures_filtersAndSearch() {
        // GIVEN
        failure("T03", "x-1", IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(5), null);
        failure("T03", "x-2", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusMinutes(4), null);
        failure("T02", "x-3", IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(3), null);

        // WHEN
        IngestionPageDto<IngestionFailureDto> page = service.failures(IngestionFailureQueryDto.builder()
                .sourceTeam("T03").stage(IngestionFailureStage.PAYLOAD).status(IngestionFailureStatus.FAILED)
                .q("challenge_comp").build());

        // THEN
        assertEquals(1, page.getTotalElements());
        assertEquals("x-1", page.getContent().get(0).getEventId());
    }

    @Test
    @DisplayName("The failures search never matches an eventId, a record key or the technical detail")
    void failures_searchByIdentifierKeyOrDetail_findsNothing() {
        // GIVEN
        IngestionFailure failure = failure("T03", "evt-secret", IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusMinutes(5), "Cannot deserialize course_id");
        failure.setRecordKey("key-secret");
        failureRepository.saveAndFlush(failure);

        // WHEN
        long byEventId = service.failures(IngestionFailureQueryDto.builder().q("evt-secret").build())
                .getTotalElements();
        long byKey = service.failures(IngestionFailureQueryDto.builder().q("key-secret").build())
                .getTotalElements();
        long byDetail = service.failures(IngestionFailureQueryDto.builder().q("course_id").build())
                .getTotalElements();

        // THEN
        assertEquals(0, byEventId);
        assertEquals(0, byKey);
        assertEquals(0, byDetail);
    }

    @Test
    @DisplayName("The failures search adds the teams, types and reasons whose visible name matched the text")
    void failures_searchWithResolvedNames_matchesAnyOfThem() {
        // GIVEN
        failure("T03", "by-team", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(5), null);
        failure("T05", "by-reason", IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusMinutes(4),
                null);
        failure("T07", "neither", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(3), null);

        // WHEN: "desafios" names no event type, but names T03; the client also resolved a reason
        IngestionPageDto<IngestionFailureDto> page = service.failures(IngestionFailureQueryDto.builder()
                .q("desafios").searchSourceTeams(List.of("T03"))
                .searchReasons(List.of(IngestionFailureReason.MALFORMED_ENVELOPE)).build());

        // THEN
        assertEquals(List.of("by-reason", "by-team"), page.getContent().stream()
                .map(IngestionFailureDto::getEventId).toList());
    }

    @Test
    @DisplayName("Resolved names without a text search nothing: the lists only widen a search")
    void failures_resolvedNamesWithoutText_filterNothing() {
        // GIVEN
        failure("T03", "a", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(5), null);
        failure("T05", "b", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(4), null);

        // WHEN
        IngestionPageDto<IngestionFailureDto> page = service.failures(IngestionFailureQueryDto.builder()
                .searchSourceTeams(List.of("T03")).build());

        // THEN
        assertEquals(2, page.getTotalElements());
    }

    @Test
    @DisplayName("A % or _ typed in the search matches itself, not any character")
    void history_searchWithWildcards_isLiteral() {
        // GIVEN
        event("T03", "e1", "SCORE_50%_REACHED", "tema-03", NOW_UTC.minusMinutes(2));
        event("T03", "e2", "SCOREX50YREACHED", "tema-03", NOW_UTC.minusMinutes(1));

        // WHEN
        IngestionPageDto<IngestedEventDto> page = service.history(IngestionHistoryQueryDto.builder()
                .q("_50%").build());

        // THEN
        assertEquals(1, page.getTotalElements());
        assertEquals("e1", page.getContent().get(0).getEventId());
    }

    @Test
    @DisplayName("The history search matches the type and the resolved teams and types, never the eventId or producer")
    void history_search_matchesWhatTheListShows() {
        // GIVEN
        event("T02", "by-type", "COURSE_CREATED", "tema-02", NOW_UTC.minusMinutes(4));
        event("T03", "by-team", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(3));
        event("T05", "by-name", "PRACTICE_SUBMITTED", "tema-05", NOW_UTC.minusMinutes(2));
        event("T07", "course-secret", "LLM_EVALUATED", "course-producer", NOW_UTC.minusMinutes(1));

        // WHEN: the client resolved "curso" to T03 and to a type by its visible name
        IngestionPageDto<IngestedEventDto> page = service.history(IngestionHistoryQueryDto.builder()
                .q("course").searchSourceTeams(List.of("T03"))
                .searchEventTypes(List.of("PRACTICE_SUBMITTED")).build());

        // THEN
        assertEquals(List.of("by-name", "by-team", "by-type"), page.getContent().stream()
                .map(IngestedEventDto::getEventId).toList());
    }

    @Test
    @DisplayName("The failures sort by the chosen column across the pages, the newest first on a tie")
    void failures_sortedBySource_ordersEveryPage() {
        // GIVEN
        failure("T05", "t05", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(5), null);
        failure("T02", "t02-old", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(4), null);
        failure("T02", "t02-new", IngestionFailureReason.PROCESSING_ERROR, false, NOW_UTC.minusMinutes(3), null);

        // WHEN: two rows per page
        IngestionPageDto<IngestionFailureDto> first = service.failures(IngestionFailureQueryDto.builder()
                .sort("sourceTeam").order(Sort.Direction.ASC).size(2).build());
        IngestionPageDto<IngestionFailureDto> second = service.failures(IngestionFailureQueryDto.builder()
                .sort("sourceTeam").order(Sort.Direction.ASC).size(2).page(1).build());

        // THEN
        assertEquals(List.of("t02-new", "t02-old"), first.getContent().stream()
                .map(IngestionFailureDto::getEventId).toList());
        assertEquals(List.of("t05"), second.getContent().stream().map(IngestionFailureDto::getEventId).toList());
    }

    @Test
    @DisplayName("The history sorts by event type when asked, and by reception otherwise")
    void history_sortedByType_ordersByTheType() {
        // GIVEN
        event("T03", "b", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(2));
        event("T02", "a", "COURSE_CREATED", "tema-02", NOW_UTC.minusMinutes(3));
        event("T03", "c", "CHALLENGE_ABORTED", "tema-03", NOW_UTC.minusMinutes(1));

        // WHEN
        IngestionPageDto<IngestedEventDto> byType = service.history(IngestionHistoryQueryDto.builder()
                .sort("eventType").order(Sort.Direction.DESC).build());
        IngestionPageDto<IngestedEventDto> oldestFirst = service.history(IngestionHistoryQueryDto.builder()
                .order(Sort.Direction.ASC).build());

        // THEN
        assertEquals(List.of("a", "b", "c"), byType.getContent().stream().map(IngestedEventDto::getEventId).toList());
        assertEquals(List.of("a", "b", "c"), oldestFirst.getContent().stream()
                .map(IngestedEventDto::getEventId).toList());
    }

    @Test
    @DisplayName("The whole history (all) lists events older than 31 days")
    void history_all_listsEventsOlderThanTheLimit() {
        // GIVEN
        event("T03", "old", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusDays(200));
        event("T03", "new", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusHours(1));

        // WHEN
        IngestionPageDto<IngestedEventDto> page = service.history(IngestionHistoryQueryDto.builder()
                .all(true).build());

        // THEN
        assertEquals(2, page.getTotalElements());
    }

    @Test
    @DisplayName("The history pages newest first and filters by team and type")
    void history_pagesNewestFirst() {
        // GIVEN
        event("T03", "old", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusHours(3));
        event("T03", "new", "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusHours(1));
        event("T03", "aborted", "CHALLENGE_ABORTED", "tema-03", NOW_UTC.minusHours(2));
        event("T02", "course", "CHALLENGE_COMPLETED", "tema-02", NOW_UTC.minusHours(2));

        // WHEN
        IngestionPageDto<IngestedEventDto> page = service.history(IngestionHistoryQueryDto.builder()
                .sourceTeam("T03").eventType("CHALLENGE_COMPLETED").size(1).build());

        // THEN
        assertEquals(2, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals("new", page.getContent().get(0).getEventId());
    }

    @Test
    @DisplayName("The same eventId in two organizations: processing it in A recovers A's failure and the unscoped one, never B's")
    void markRecovered_sameEventIdInTwoOrganizations_recoversOnlyItsOwn() {
        // GIVEN
        IngestionFailure ofA = failure("T03", "evt-ab", ORG_A, IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusHours(1), null);
        IngestionFailure ofB = failure("T03", "evt-ab", ORG_B, IngestionFailureReason.INVALID_PAYLOAD, true,
                NOW_UTC.minusHours(1), null);
        IngestionFailure unscoped = failure("T03", "evt-ab", null, IngestionFailureReason.MISSING_PRODUCER, true,
                NOW_UTC.minusHours(1), null);

        // WHEN
        int recovered = failureRepository.markRecovered("T03", "evt-ab", ORG_A, NOW_UTC,
                IngestionFailureStatus.RECOVERED);

        // THEN
        assertEquals(2, recovered);
        assertEquals(IngestionFailureStatus.RECOVERED, failureRepository.findById(ofA.getId()).orElseThrow().getStatus());
        assertEquals(IngestionFailureStatus.RECOVERED,
                failureRepository.findById(unscoped.getId()).orElseThrow().getStatus());
        assertEquals(IngestionFailureStatus.FAILED, failureRepository.findById(ofB.getId()).orElseThrow().getStatus());
    }

    @Test
    @DisplayName("An organization account lists only its failures: neither another organization's nor the unscoped ones")
    void failures_organizationAccount_listsOnlyItsOwn() {
        // GIVEN
        failure("T03", "evt-ab", ORG_A, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(3), null);
        failure("T03", "evt-ab", ORG_B, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(2), null);
        failure("T03", null, null, IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusMinutes(1), null);
        actAsOrganization(ORG_A);

        // WHEN
        IngestionPageDto<IngestionFailureDto> page = service.failures(IngestionFailureQueryDto.builder().build());

        // THEN
        assertEquals(1, page.getTotalElements());
        assertEquals("evt-ab", page.getContent().get(0).getEventId());
    }

    @Test
    @DisplayName("The platform lists the failures of every organization and the unscoped ones")
    void failures_platform_listsEveryFailure() {
        // GIVEN
        failure("T03", "evt-ab", ORG_A, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(3), null);
        failure("T03", "evt-ab", ORG_B, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(2), null);
        failure("T03", null, null, IngestionFailureReason.MALFORMED_ENVELOPE, true, NOW_UTC.minusMinutes(1), null);
        actAsPlatform();

        // WHEN
        IngestionPageDto<IngestionFailureDto> page = service.failures(IngestionFailureQueryDto.builder().build());

        // THEN
        assertEquals(3, page.getTotalElements());
    }

    @Test
    @DisplayName("An organization account sees only its events in the history, even with the same eventId in another one")
    void history_organizationAccount_listsOnlyItsOwn() {
        // GIVEN
        IngestedEvent ofA = event("T03", "evt-ab", ORG_A, "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(2));
        event("T03", "evt-ab", ORG_B, "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(1));
        actAsOrganization(ORG_A);

        // WHEN
        IngestionPageDto<IngestedEventDto> page = service.history(IngestionHistoryQueryDto.builder().build());

        // THEN
        assertEquals(1, page.getTotalElements());
        assertEquals(ofA.getId(), page.getContent().get(0).getId());
    }

    @Test
    @DisplayName("The detail of another organization's event answers as one that does not exist")
    void event_ofAnotherOrganization_isNotFoundLikeAMissingOne() {
        // GIVEN
        IngestedEvent ofB = event("T03", "evt-ab", ORG_B, "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(1));
        UUID missing = UUID.randomUUID();
        actAsOrganization(ORG_A);

        // WHEN
        ResourceNotFoundException foreign = assertThrows(ResourceNotFoundException.class, () -> service.event(ofB.getId()));
        ResourceNotFoundException absent = assertThrows(ResourceNotFoundException.class, () -> service.event(missing));

        // THEN
        assertEquals(foreign.getMessage().replace(ofB.getId().toString(), "<id>"),
                absent.getMessage().replace(missing.toString(), "<id>"));
    }

    @Test
    @DisplayName("The trace of an event shows its organization's failures only; the platform also sees the unscoped ones")
    void event_trace_isScopedToTheOrganizationOfTheEvent() {
        // GIVEN
        IngestedEvent ofA = event("T03", "evt-ab", ORG_A, "CHALLENGE_COMPLETED", "tema-03", NOW_UTC.minusMinutes(1));
        failure("T03", "evt-ab", ORG_A, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(5), null);
        failure("T03", "evt-ab", ORG_B, IngestionFailureReason.INVALID_PAYLOAD, true, NOW_UTC.minusMinutes(4), null);
        failure("T03", "evt-ab", null, IngestionFailureReason.MISSING_PRODUCER, true, NOW_UTC.minusMinutes(3), null);

        // WHEN
        actAsOrganization(ORG_A);
        IngestedEventDetailDto organizationView = service.event(ofA.getId());
        actAsPlatform();
        IngestedEventDetailDto platformView = service.event(ofA.getId());

        // THEN
        assertEquals(List.of(IngestionFailureReason.INVALID_PAYLOAD), organizationView.getFailures().stream()
                .map(IngestionFailureDto::getReasonCode).toList());
        assertEquals(List.of(IngestionFailureReason.MISSING_PRODUCER, IngestionFailureReason.INVALID_PAYLOAD),
                platformView.getFailures().stream().map(IngestionFailureDto::getReasonCode).toList());
    }
}
