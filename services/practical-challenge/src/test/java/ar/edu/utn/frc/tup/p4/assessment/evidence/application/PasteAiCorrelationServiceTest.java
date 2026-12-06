package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AiFragment;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The paste-vs-AI correlation rules of TML-013 and the P13 agreement. */
class PasteAiCorrelationServiceTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER_SESSION = UUID.fromString("22222222-3333-2222-2222-222222222222");
    private static final Instant BASE = Instant.parse("2026-10-08T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AiCodeFragmentService fragments = mock(AiCodeFragmentService.class);

    private PasteAiCorrelationService service(int sizeChars, Duration window, double similarity, int minTokens) {
        EvidenceProperties properties = new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000,
                sizeChars, 3, Duration.ofMinutes(5), Duration.ofMinutes(5), window, similarity, minTokens),
                100, 500, true);
        return new PasteAiCorrelationService(events, properties, JsonMapper.builder().build(), fragments,
                new AiEvidenceProperties(null, new AiEvidenceProperties.Fragments(3), null, null));
    }

    @Test
    void matchesALargePasteThatFollowsASimilarCompletedResponseWithinTheWindow() {
        UUID responseId = UUID.randomUUID();
        UUID pasteId = UUID.randomUUID();
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", words(1, 10)),
                paste(pasteId, SESSION, BASE.plusSeconds(60), words(1, 10) + " w11")));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID);

        assertThat(matches).singleElement().satisfies(match -> {
            assertThat(match.aiResponseEventId()).isEqualTo(responseId);
            assertThat(match.pasteEventId()).isEqualTo(pasteId);
            assertThat(match.interactionKey()).isEqualTo("key-" + responseId);
            assertThat(match.similarity()).isEqualTo(0.857);
            assertThat(match.pasteChars()).isEqualTo((words(1, 10) + " w11").length());
            assertThat(match.aiResponseAt()).isEqualTo(BASE);
            assertThat(match.pasteAt()).isEqualTo(BASE.plusSeconds(60));
        });
    }

    @Test
    void matchesAnExactCopyWithFullSimilarityDespiteCaseAndSpacing() {
        UUID responseId = UUID.randomUUID();
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", "Alpha Beta Gamma Delta Epsilon Zeta"),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(30), "  ALPHA   beta gamma delta epsilon zeta  ")));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID);

        assertThat(matches).singleElement()
                .satisfies(match -> assertThat(match.similarity()).isEqualTo(1.0));
    }

    @Test
    void ignoresAPasteOutsideTheWindowOrBeforeTheResponse() {
        UUID responseId = UUID.randomUUID();
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", words(1, 10)),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(6 * 60), words(1, 10)),
                paste(UUID.randomUUID(), SESSION, BASE.minusSeconds(60), words(1, 10))));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresADissimilarPaste() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "completed", words(1, 10)),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(60), words(50, 10))));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresPastesBelowTheSizeOrTokenMinimums() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "completed", words(1, 10)),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(60), words(1, 10) + " w11")));

        assertThat(service(5000, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
        assertThat(service(10, Duration.ofMinutes(5), 0.5, 20).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresPastesWithoutRecordedContent() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "completed", words(1, 10)),
                new AssessmentEventReadRepository.PasteAiEvent(UUID.randomUUID(), SESSION,
                        BASE.plusSeconds(60), "EDITOR_PASTE", "{\"content\":\"\"}"),
                new AssessmentEventReadRepository.PasteAiEvent(UUID.randomUUID(), SESSION,
                        BASE.plusSeconds(61), "EDITOR_PASTE", "not-json")));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresResponsesThatAreNotCompletedOrHaveNoMessage() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "blocked", words(1, 10)),
                response(UUID.randomUUID(), SESSION, BASE.plusSeconds(1), "completed", ""),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(60), words(1, 10))));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void ignoresAPasteOfAnotherSession() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "completed", words(1, 10)),
                paste(UUID.randomUUID(), OTHER_SESSION, BASE.plusSeconds(60), words(1, 10))));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void explainsEachResponseWithAtMostOnePasteAndPrefersTheClosestOne() {
        UUID responseId = UUID.randomUUID();
        UUID closest = UUID.randomUUID();
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", words(1, 10)),
                paste(closest, SESSION, BASE.plusSeconds(10), words(1, 10) + " w11"),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(20), words(1, 10) + " w12")));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID);

        assertThat(matches).singleElement()
                .satisfies(match -> assertThat(match.pasteEventId()).isEqualTo(closest));
    }

    @Test
    void pairsEachResponseWithItsOwnPasteAndConsumesEachPasteOnce() {
        UUID firstResponse = UUID.randomUUID();
        UUID firstPaste = UUID.randomUUID();
        UUID secondResponse = UUID.randomUUID();
        UUID secondPaste = UUID.randomUUID();
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(firstResponse, SESSION, BASE, "completed", words(1, 10)),
                paste(firstPaste, SESSION, BASE.plusSeconds(30), words(1, 10) + " w11"),
                response(secondResponse, SESSION, BASE.plusSeconds(60), "completed", words(1, 10)),
                paste(secondPaste, SESSION, BASE.plusSeconds(90), words(1, 10) + " w12")));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID);

        assertThat(matches).hasSize(2);
        assertThat(matches.get(0).aiResponseEventId()).isEqualTo(firstResponse);
        assertThat(matches.get(0).pasteEventId()).isEqualTo(firstPaste);
        assertThat(matches.get(1).aiResponseEventId()).isEqualTo(secondResponse);
        assertThat(matches.get(1).pasteEventId()).isEqualTo(secondPaste);
    }

    @Test
    void aSmallPasteWhoseHashIsAReturnedFragmentIsExplainedByFingerprint() {
        UUID responseId = UUID.randomUUID();
        UUID pasteId = UUID.randomUUID();
        String code = "int a = 1;\nint b = 2;\nreturn a + b;";
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", "no similar text here"),
                hashedPaste(pasteId, SESSION, BASE.plusSeconds(20), "sha256:"
                        + AiFragmentFingerprints.fingerprintOf(code), "short")));
        when(fragments.sync(ATTEMPT_ID)).thenReturn(List.of(new AiFragment(SESSION, responseId, "AI_RESPONSE",
                "sha256:" + AiFragmentFingerprints.fingerprintOf(code), null, 3, BASE)));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(2000, Duration.ofMinutes(5), 0.6, 25).analyze(ATTEMPT_ID);

        assertThat(matches).singleElement().satisfies(match -> {
            assertThat(match.aiResponseEventId()).isEqualTo(responseId);
            assertThat(match.pasteEventId()).isEqualTo(pasteId);
            assertThat(match.interactionKey()).isEqualTo("key-" + responseId);
            assertThat(match.similarity()).isEqualTo(1.0);
        });
    }

    @Test
    void aPasteWithReindentedTextMatchesTheNormalizedFingerprint() {
        UUID responseId = UUID.randomUUID();
        String returned = "if (x) {\n    run();\n}\nreturn;";
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", "unrelated"),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(5), "if (x) {  run(); }   return;")));
        when(fragments.sync(ATTEMPT_ID)).thenReturn(List.of(new AiFragment(SESSION, responseId, "AI_RESPONSE",
                "sha256:other", "sha256:" + AiFragmentFingerprints.normalizedFingerprintOf(returned), 4, BASE)));

        assertThat(service(2000, Duration.ofMinutes(5), 0.6, 25).analyze(ATTEMPT_ID)).hasSize(1);
    }

    @Test
    void aFragmentOnlyExplainsAPasteOfItsSessionInsideTheWindow() {
        UUID responseId = UUID.randomUUID();
        String code = "one line";
        String hash = AiFragmentFingerprints.fingerprintOf(code);
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(responseId, SESSION, BASE, "completed", "unrelated"),
                hashedPaste(UUID.randomUUID(), SESSION, BASE.plusSeconds(5), hash, code),
                hashedPaste(UUID.randomUUID(), OTHER_SESSION, BASE.plusSeconds(5), hash, code),
                hashedPaste(UUID.randomUUID(), SESSION, BASE.plusSeconds(3600), hash, code)));
        when(fragments.sync(ATTEMPT_ID)).thenReturn(List.of(
                new AiFragment(SESSION, responseId, "AI_RESPONSE", hash, null, 5, BASE)));

        List<PasteAiCorrelationService.PasteAiMatch> matches =
                service(2000, Duration.ofMinutes(5), 0.6, 25).analyze(ATTEMPT_ID);

        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().pasteAt()).isEqualTo(BASE.plusSeconds(5));
    }

    @Test
    void noReturnedCodeLeavesTheSimilarityMatchesAlone() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                hashedPaste(UUID.randomUUID(), SESSION, BASE, "abc", "text")));

        assertThat(service(2000, Duration.ofMinutes(5), 0.6, 25).analyze(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void anAssistantAnsweredResponseExplainsAPasteLikeACompletedOne() {
        for (String state : List.of("ANSWERED", "answered")) {
            UUID responseId = UUID.randomUUID();
            when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                    response(responseId, SESSION, BASE, state, words(1, 10)),
                    paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(60), words(1, 10) + " w11")));

            assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).hasSize(1);
        }
    }

    @Test
    void aFailedResponseStillDoesNotExplainAPaste() {
        when(events.findPasteAiEvents(ATTEMPT_ID)).thenReturn(List.of(
                response(UUID.randomUUID(), SESSION, BASE, "FAILED", words(1, 10)),
                paste(UUID.randomUUID(), SESSION, BASE.plusSeconds(60), words(1, 10) + " w11")));

        assertThat(service(10, Duration.ofMinutes(5), 0.5, 2).analyze(ATTEMPT_ID)).isEmpty();
    }

    private static AssessmentEventReadRepository.PasteAiEvent hashedPaste(UUID eventId, UUID sessionId,
            Instant at, String textHash, String content) {
        return new AssessmentEventReadRepository.PasteAiEvent(eventId, sessionId, at, "EDITOR_PASTE",
                "{\"textHash\":\"" + textHash + "\",\"content\":\"" + content.replace("\n", "\\n") + "\"}");
    }

    private static AssessmentEventReadRepository.PasteAiEvent paste(UUID eventId, UUID sessionId,
            Instant at, String content) {
        return new AssessmentEventReadRepository.PasteAiEvent(eventId, sessionId, at, "EDITOR_PASTE",
                "{\"content\":\"" + content + "\"}");
    }

    private static AssessmentEventReadRepository.PasteAiEvent response(UUID eventId, UUID sessionId,
            Instant at, String state, String message) {
        return new AssessmentEventReadRepository.PasteAiEvent(eventId, sessionId, at, "AI_RESPONSE",
                "{\"interactionKey\":\"key-" + eventId + "\",\"state\":\"" + state
                        + "\",\"message\":\"" + message + "\"}");
    }

    private static String words(int from, int count) {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                text.append(' ');
            }
            text.append('w').append(from + index);
        }
        return text.toString();
    }
}
