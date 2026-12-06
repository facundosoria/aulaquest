package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCategory;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.ClipboardSignalProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The outside-paste signals: copy matching, the size floor and the focus context. */
class ClipboardSignalServiceTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER_SESSION = UUID.fromString("22222222-3333-2222-2222-222222222222");
    private static final Instant BASE = Instant.parse("2026-10-25T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final PasteAiCorrelationService pasteCorrelation = mock(PasteAiCorrelationService.class);
    private final ClipboardSignalService service = new ClipboardSignalService(events, pasteCorrelation,
            new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000, 2000, 3,
                    Duration.ofMinutes(5), Duration.ofMinutes(5), Duration.ofMinutes(5), 0.6, 25), 100, 500, true),
            new ClipboardSignalProperties(500, Duration.ofSeconds(20), Duration.ofSeconds(60), 500, 100, 1500),
            JsonMapper.builder().build(), new AgentEditCorrelationService(events, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)), null, null, null),
                    JsonMapper.builder().build()));

    private static EditActivityEvent event(String type, long seconds, String payload) {
        return new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(seconds), type, payload);
    }

    private static String paste(int bytes, String hash) {
        return "{\"file\":\"Main.java\",\"originalBytes\":" + bytes + ",\"textHash\":\"" + hash + "\"}";
    }

    private static String insertion(int chars, String hash) {
        return "{\"path\":\"Main.java\",\"insertedChars\":" + chars + ",\"insertedLines\":20,\"textHash\":\""
                + hash + "\",\"reason\":\"NO_KEYBOARD_PASTE\"}";
    }

    private List<TimelineFlag> run(Set<UUID> explained, EditActivityEvent... stored) {
        when(events.findClipboardEvents(ATTEMPT_ID)).thenReturn(List.of(stored));
        when(pasteCorrelation.analyze(ATTEMPT_ID)).thenReturn(explained.stream().map(id ->
                new PasteAiCorrelationService.PasteAiMatch(UUID.randomUUID(), id, "k", 900, BASE, BASE, 0.9))
                .toList());
        return service.analyze(ATTEMPT_ID).stream().filter(flag -> !"PASTE_BURST_VS_AI".equals(flag.code()))
                .toList();
    }

    @Test
    void flagsALargePasteWhoseTextWasNeverCopiedInTheEditor() {
        List<TimelineFlag> flags = run(Set.of(), event("EDITOR_PASTE", 10, paste(800, "h1")));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("EXTERNAL_PASTE");
            assertThat(flag.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL.name());
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(800);
        });
    }

    @Test
    void ignoresAPasteWhosePayloadWasErasedWithoutFailing() {
        assertThat(run(Set.of(), event("EDITOR_PASTE", 10,
                "{\"erased\":true,\"erasureEventId\":\"33333333-3333-3333-3333-333333333333\"}"))).isEmpty();
    }

    @Test
    void flagsALargeInsertionThatNoKeyboardPasteExplains() {
        List<TimelineFlag> flags = run(Set.of(), event("EDITOR_INSERTION", 10, insertion(800, "h1")));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("LARGE_INSERTION");
            assertThat(flag.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL.name());
            assertThat(flag.detail().path("chars").asLong()).isEqualTo(800);
            assertThat(flag.detail().path("file").asString()).isEqualTo("Main.java");
        });
    }

    @Test
    void ignoresASmallInsertionAndOneWhoseTextWasCopiedInTheEditor() {
        assertThat(run(Set.of(), event("EDITOR_INSERTION", 10, insertion(499, "h1")),
                event("EDITOR_COPY", 20, "{\"textHash\":\"h2\"}"),
                event("EDITOR_INSERTION", 30, insertion(900, "h2")))).isEmpty();
    }

    @Test
    void sumsTheOutsideTextOfTheAttemptIntoOneCumulativeSignal() {
        EditActivityEvent first = event("EDITOR_PASTE", 10, paste(400, "a"));
        EditActivityEvent second = event("EDITOR_PASTE", 20, paste(450, "b"));
        EditActivityEvent third = event("EDITOR_INSERTION", 30, insertion(450, "c"));
        EditActivityEvent fourth = event("EDITOR_PASTE", 40, paste(250, "d"));
        EditActivityEvent tiny = event("EDITOR_PASTE", 50, paste(99, "e"));

        List<TimelineFlag> flags = run(Set.of(), first, second, third, fourth, tiny);

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("CUMULATIVE_EXTERNAL_PASTE");
            assertThat(flag.category()).isEqualTo(FlagCategory.REVIEW_SIGNAL.name());
            assertThat(flag.detail().path("totalChars").asLong()).isEqualTo(1550);
            assertThat(flag.detail().path("events").asInt()).isEqualTo(4);
            assertThat(flag.evidenceEventIds()).containsExactly(second.eventId(), third.eventId(), first.eventId(),
                    fourth.eventId());
        });
    }

    @Test
    void doesNotSumTextCopiedInTheEditorOrBelowTheTotal() {
        assertThat(run(Set.of(), event("EDITOR_COPY", 5, "{\"textHash\":\"a\"}"),
                event("EDITOR_PASTE", 10, paste(1400, "a")), event("EDITOR_PASTE", 20, paste(400, "b")))).isEmpty();
    }

    @Test
    void capsTheEvidenceListedByTheCumulativeSignalButCountsEveryEvent() {
        EditActivityEvent[] pastes = new EditActivityEvent[60];
        for (int index = 0; index < pastes.length; index++) {
            pastes[index] = event("EDITOR_PASTE", index, paste(100 + index, "h" + index));
        }

        TimelineFlag flag = run(Set.of(), pastes).stream()
                .filter(candidate -> "CUMULATIVE_EXTERNAL_PASTE".equals(candidate.code())).findFirst().orElseThrow();

        assertThat(flag.evidenceEventIds()).hasSize(50);
        assertThat(flag.detail().path("events").asInt()).isEqualTo(60);
    }

    @Test
    void ignoresAPasteOfTextCopiedEarlierInTheEditor() {
        assertThat(run(Set.of(), event("EDITOR_COPY", 5, "{\"textHash\":\"h1\"}"),
                event("EDITOR_PASTE", 10, paste(800, "h1")))).isEmpty();
    }

    @Test
    void ignoresSmallPastesAndPastesAnotherFlagExplains() {
        EditActivityEvent explained = event("EDITOR_PASTE", 20, paste(900, "h2"));
        assertThat(run(Set.of(explained.eventId()), event("EDITOR_PASTE", 10, paste(499, "h1")), explained))
                .isEmpty();
    }

    @Test
    void reportsThePasteAfterALongAbsenceWithItsContext() {
        List<TimelineFlag> flags = run(Set.of(), event("APP_FOCUS_GAINED", 100, "{\"durationMs\":45000}"),
                event("EDITOR_PASTE", 130, paste(700, "h1")));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("PASTE_AFTER_FOCUS_LOSS");
            assertThat(flag.detail().path("absenceSeconds").asLong()).isEqualTo(45);
            assertThat(flag.detail().path("secondsAfterReturn").asLong()).isEqualTo(30);
        });
    }

    @Test
    void treatsAShortAbsenceOrALatePasteAsAPlainOutsidePaste() {
        assertThat(run(Set.of(), event("APP_FOCUS_GAINED", 100, "{\"durationMs\":5000}"),
                event("EDITOR_PASTE", 110, paste(700, "h1"))))
                .extracting(TimelineFlag::code).containsExactly("EXTERNAL_PASTE");
        assertThat(run(Set.of(), event("APP_FOCUS_GAINED", 100, "{\"durationMs\":45000}"),
                event("EDITOR_PASTE", 200, paste(700, "h1"))))
                .extracting(TimelineFlag::code).containsExactly("EXTERNAL_PASTE");
    }

    @Test
    void raisesPasteBurstVsAiFromTheCorrelationWithBothEventsAsEvidence() {
        UUID aiResponse = UUID.randomUUID();
        UUID pasteEvent = UUID.randomUUID();
        when(events.findClipboardEvents(ATTEMPT_ID)).thenReturn(List.of());
        when(pasteCorrelation.analyze(ATTEMPT_ID)).thenReturn(List.of(new PasteAiCorrelationService.PasteAiMatch(
                aiResponse, pasteEvent, "key-1", 2500, BASE, BASE.plusSeconds(60), 0.75)));

        assertThat(service.analyze(ATTEMPT_ID)).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("PASTE_BURST_VS_AI");
            assertThat(flag.severity()).isEqualTo("REVIEW");
            assertThat(flag.evidenceEventIds()).containsExactly(aiResponse, pasteEvent);
            assertThat(flag.detail().get("interactionKey").asString()).isEqualTo("key-1");
            assertThat(flag.detail().get("similarity").asDouble()).isEqualTo(0.75);
            assertThat(flag.detail().get("windowSeconds").asLong()).isEqualTo(300L);
            assertThat(flag.detail().get("pasteChars").asInt()).isEqualTo(2500);
            assertThat(flag.detail().get("pasteAt").asString()).isEqualTo(BASE.plusSeconds(60).toString());
        });
    }

    @Test
    void aShortReturnDoesNotEraseALongAbsenceThePasteStillFollows() {
        List<TimelineFlag> flags = run(Set.of(), event("APP_FOCUS_GAINED", 100, "{\"durationMs\":40000}"),
                event("APP_FOCUS_GAINED", 110, "{\"durationMs\":1000}"),
                event("EDITOR_PASTE", 130, paste(700, "h1")));

        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.code()).isEqualTo("PASTE_AFTER_FOCUS_LOSS");
            assertThat(flag.detail().path("absenceSeconds").asLong()).isEqualTo(40);
            assertThat(flag.detail().path("secondsAfterReturn").asLong()).isEqualTo(30);
        });
    }

    @Test
    void keepsTheAbsenceOfEachSessionApart() {
        List<TimelineFlag> flags = run(Set.of(), event("APP_FOCUS_GAINED", 100, "{\"durationMs\":40000}"),
                new EditActivityEvent(UUID.randomUUID(), OTHER_SESSION, BASE.plusSeconds(110), "EDITOR_PASTE",
                        paste(700, "h1")));

        assertThat(flags).extracting(TimelineFlag::code).containsExactly("EXTERNAL_PASTE");
    }

    @Test
    void skipsEventsWithUnreadablePayloads() {
        assertThat(run(Set.of(), event("EDITOR_PASTE", 10, "not json"))).isEmpty();
    }
}
