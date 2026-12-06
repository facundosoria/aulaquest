package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import tools.jackson.databind.node.JsonNodeFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

/** CON-502 and CON-500: page items carry flags and the projected confidence label. */
class AssessmentTimelineQueryServiceTest {

    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SESSION_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID EVENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID SERVER_EVENT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final EvidenceCursorCodec cursorCodec = mock(EvidenceCursorCodec.class);
    private final TimelineSummaryDerivation summaryDerivation = mock(TimelineSummaryDerivation.class);
    private final TimelinePreviewDerivation previewDerivation = mock(TimelinePreviewDerivation.class);
    private final FlagEvaluator flags = mock(FlagEvaluator.class);
    private final CorroborationPort corroboration = mock(CorroborationPort.class);
    private final AssessmentTimelineQueryService service = new AssessmentTimelineQueryService(events, cursorCodec,
            summaryDerivation, previewDerivation, new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000,
                    2000, 3, Duration.ofMinutes(5), Duration.ofMinutes(5), Duration.ofMinutes(5), 0.6, 25),
                    100, 500, true), flags,
            new ConfidenceProjectionService(corroboration));

    @BeforeEach
    void defaults() {
        when(summaryDerivation.erasureEventId(any())).thenReturn(null);
        when(summaryDerivation.summarize(anyString(), any())).thenReturn("summary");
        when(previewDerivation.preview(anyString(), any())).thenReturn(TimelinePreview.NONE);
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString()))
                .thenReturn(new FlagEvaluator.FlagEvaluation(List.of(), Map.of()));
        when(corroboration.corroborate(any())).thenReturn(Optional.empty());
        when(corroboration.corroborateAll(any())).thenReturn(Map.of());
    }

    @Test
    void carriesTheCodesOfTheFlagsThatReferenceTheEvent() {
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString())).thenReturn(
                new FlagEvaluator.FlagEvaluation(List.of(TimelineFlag.of(FlagCode.CLOCK_SKEW,
                        List.of(EVENT_ID), JsonNodeFactory.instance.objectNode())), Map.of()));
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(row("CLIENT_REPORTED")));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).flagCodes()).containsExactly("CLOCK_SKEW");
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void leavesTheCodesEmptyWhenNoFlagReferencesTheEvent() {
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(row("CLIENT_REPORTED")));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).flagCodes()).isEmpty();
    }

    @Test
    void presentsTheServerObservedLabelAsAttested() {
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(row("ATTESTED")));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.confidence()).isEqualTo("ATTESTED");
            assertThat(item.confidenceReferences()).isEmpty();
            assertThat(item.confidenceExplanation()).contains("Observed by the server");
        });
    }

    @Test
    void keepsTheClientDeclaredLabelWhenNoRuleMatches() {
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(row("CLIENT_REPORTED")));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.confidence()).isEqualTo("CLIENT_REPORTED");
            assertThat(item.confidenceReferences()).isEmpty();
            assertThat(item.confidenceExplanation()).contains("Declared by the client machine");
        });
    }

    @Test
    void promotesTheReadLabelWithoutChangingTheStoredRow() {
        AssessmentEventReadRepository.StoredEvent stored = row("CLIENT_REPORTED");
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(stored));
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString())).thenReturn(
                new FlagEvaluator.FlagEvaluation(List.of(), Map.of(EVENT_ID,
                        new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT_ID)))));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items().get(0).confidence()).isEqualTo("CORROBORATED");
        assertThat(page.items().get(0).confidenceReferences()).containsExactly(SERVER_EVENT_ID);
        assertThat(page.items().get(0).confidenceExplanation()).contains("GIT_PUSH_MATCH");
        assertThat(stored.confidence()).isEqualTo("CLIENT_REPORTED");
    }

    @Test
    void filtersByTheProjectedLabelNotByTheStoredOne() {
        AssessmentEventReadRepository.StoredEvent promoted = row("CLIENT_REPORTED");
        AssessmentEventReadRepository.StoredEvent attested = row(SERVER_EVENT_ID, "ATTESTED");
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100)).thenReturn(List.of(promoted, attested));
        when(flags.evaluateWithCorroboration(ATTEMPT_ID.toString())).thenReturn(
                new FlagEvaluator.FlagEvaluation(List.of(), Map.of(EVENT_ID,
                        new CorroborationPort.Corroboration("GIT_PUSH_MATCH", List.of(SERVER_EVENT_ID)))));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, "CORROBORATED"));

        assertThat(page.items()).singleElement().satisfies(item ->
                assertThat(item.eventId()).isEqualTo(EVENT_ID));
    }

    @Test
    void hidesTheRunRegistrationAndStillListsOtherServerFacts() {
        AssessmentEventReadRepository.StoredEvent clientRun = stored(EVENT_ID, "CLIENT", "RUN_FINISHED", "RUNNER",
                "CLIENT_REPORTED");
        AssessmentEventReadRepository.StoredEvent registration = stored(SERVER_EVENT_ID, "SERVER", "RUN_FINISHED",
                "RUN_OBSERVER", "ATTESTED");
        UUID pushId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        AssessmentEventReadRepository.StoredEvent push = stored(pushId, "SERVER", "GIT_PUSH_ACCEPTED", "GIT",
                "ATTESTED");
        when(events.findFirstPage(ATTEMPT_ID.toString(), null, 100))
                .thenReturn(List.of(clientRun, registration, push));

        TimelinePage page = service.read(ATTEMPT_ID,
                new AssessmentTimelineQueryService.TimelineQuery(null, null, null, null));

        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).eventId()).isEqualTo(EVENT_ID);
        assertThat(page.items().get(1).eventId()).isEqualTo(pushId);

        var complete = service.read(ATTEMPT_ID, new AssessmentTimelineQueryService.TimelineQuery(
                null, null, null, null, EvidenceReadFilter.NONE, true));
        assertThat(complete.items()).extracting(ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineItem::eventId)
                .containsExactly(EVENT_ID, SERVER_EVENT_ID, pushId);
    }

    @Test
    void routesATypeUnionWithoutADateRangeThroughEveryFilteredCursorPage() {
        var stored = row("CLIENT_REPORTED");
        var position = new CursorPosition(stored.serverTs(), stored.seq(), stored.stream(), stored.eventId());
        when(events.findFilteredPage(ATTEMPT_ID.toString(), "FILE_CHANGED,HEARTBEAT", null, 1,
                EvidenceReadFilter.NONE)).thenReturn(List.of(stored));
        when(cursorCodec.encode(position)).thenReturn("next");
        when(cursorCodec.decode("next")).thenReturn(position);
        when(events.findFilteredPage(ATTEMPT_ID.toString(), "FILE_CHANGED,HEARTBEAT", position, 10,
                EvidenceReadFilter.NONE)).thenReturn(List.of(row(SERVER_EVENT_ID, "ATTESTED")));

        var first = service.read(ATTEMPT_ID, new AssessmentTimelineQueryService.TimelineQuery(
                null, 1, "HEARTBEAT,FILE_CHANGED,HEARTBEAT", null));
        var next = service.read(ATTEMPT_ID, new AssessmentTimelineQueryService.TimelineQuery(
                first.nextCursor(), 10, "FILE_CHANGED,HEARTBEAT", null));

        assertThat(first.items()).extracting(item -> item.eventId()).containsExactly(EVENT_ID);
        assertThat(first.nextCursor()).isEqualTo("next");
        assertThat(next.items()).extracting(item -> item.eventId()).containsExactly(SERVER_EVENT_ID);
        assertThat(next.nextCursor()).isNull();
        verify(events).findFilteredPage(ATTEMPT_ID.toString(), "FILE_CHANGED,HEARTBEAT", position, 10,
                EvidenceReadFilter.NONE);
    }

    @Test
    void preservesExactDateAndSourcePredicatesForASingleType() {
        var filter = EvidenceReadFilter.parse("2026-10-05T10:00:00Z", "2026-10-05T11:00:00Z",
                EvidenceReadFilter.SourceFilter.parse("CLIENT", "AGENT", SESSION_ID.toString(), EVENT_ID.toString()));
        when(events.findFilteredPage(ATTEMPT_ID.toString(), "HEARTBEAT", null, 100, filter))
                .thenReturn(List.of(row("CLIENT_REPORTED")));

        var page = service.read(ATTEMPT_ID, new AssessmentTimelineQueryService.TimelineQuery(
                null, null, "HEARTBEAT", null, filter));

        assertThat(page.items()).extracting(item -> item.eventId()).containsExactly(EVENT_ID);
        verify(events).findFilteredPage(ATTEMPT_ID.toString(), "HEARTBEAT", null, 100, filter);
    }

    @Test
    void retainsTheUnfilteredDefaultWhenOptionalPredicatesAreAbsent() {
        var query = new AssessmentTimelineQueryService.TimelineQuery(null, null, " ", null, null);
        assertThat(query.type()).isNull();
        assertThat(query.filter()).isEqualTo(EvidenceReadFilter.NONE);
    }

    private AssessmentEventReadRepository.StoredEvent row(String confidence) {
        return row(EVENT_ID, confidence);
    }

    private AssessmentEventReadRepository.StoredEvent row(UUID eventId, String confidence) {
        return stored(eventId, "CLIENT", "HEARTBEAT", "AGENT", confidence);
    }

    private AssessmentEventReadRepository.StoredEvent stored(UUID eventId, String stream, String type, String source,
            String confidence) {
        return new AssessmentEventReadRepository.StoredEvent(eventId, SESSION_ID, stream, 1, type,
                Instant.parse("2026-10-05T10:00:00Z"), Instant.parse("2026-10-05T09:59:59Z"),
                source, confidence, "{}");
    }
}
