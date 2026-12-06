package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** CON-106 payloads, the AIP-004 fail-closed request and the AIP-005 outcome mapping. */
class TutorAiEvidenceRecorderTest {

    private static final UUID SESSION = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID KEY = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID CLIENT = UUID.fromString("10000000-0000-0000-0000-000000000003");

    private static final AiRequestEvidence META = new AiRequestEvidence("SOCRATIC_TUTOR", "PRACTICE",
            Integer.valueOf(2), "asks_how_to", AiRequestEvidence.CLIENT_TUTOR, null, null);

    private final List<Recorded> recorded = new ArrayList<>();
    private boolean fail;
    private final TutorAiEvidenceRecorder recorder = new TutorAiEvidenceRecorder(new TutorAiEventSink() {
        @Override
        public void append(UUID sessionId, String type, ObjectNode payload) {
            append(sessionId, type, 1, payload);
        }

        @Override
        public void append(UUID sessionId, String type, int typeVersion, ObjectNode payload) {
            if (fail) {
                throw new IllegalStateException("The event store is not available");
            }
            recorded.add(new Recorded(sessionId, type, typeVersion, payload));
        }
    });

    @Test
    void recordsTheRequestWithItsStableIdentity() {
        recorder.recordRequest(SESSION, KEY, CLIENT, "Question", META);

        Recorded event = recorded.getFirst();
        assertThat(event.type()).isEqualTo("AI_REQUEST");
        assertThat(event.payload().get("interactionKey").asString()).isEqualTo(KEY.toString());
        assertThat(event.payload().get("clientRequestId").asString()).isEqualTo(CLIENT.toString());
        assertThat(event.payload().get("message").asString()).isEqualTo("Question");
    }

    @Test
    void theRequestIsVersionTwoAndCarriesPolicyModeHintStepIntentAndClient() {
        recorder.recordRequest(SESSION, KEY, CLIENT, "Question", META);

        Recorded event = recorded.getFirst();
        assertThat(event.version()).isEqualTo(2);
        assertThat(event.payload().get("aiPolicy").asString()).isEqualTo("SOCRATIC_TUTOR");
        assertThat(event.payload().get("attemptMode").asString()).isEqualTo("PRACTICE");
        assertThat(event.payload().get("hintStep").asInt()).isEqualTo(2);
        assertThat(event.payload().get("intentLabel").asString()).isEqualTo("asks_how_to");
        assertThat(event.payload().get("client").asString()).isEqualTo("tutor-extension");
        assertThat(event.payload().has("initiator")).isFalse();
        assertThat(event.payload().has("contextFiles")).isFalse();
    }

    @Test
    void omitsEmptyFields() {
        AiRequestEvidence empty = new AiRequestEvidence("AGENT", "ASSESSMENT", null, "other",
                AiRequestEvidence.CLIENT_ASSISTANT, "STUDENT", List.of(), java.util.UUID.randomUUID(), Boolean.FALSE, null);

        recorder.recordRequest(SESSION, KEY, null, "", empty);
        recorder.recordAssistantResponse(SESSION, KEY, java.util.UUID.randomUUID(),
                new TutorAiEvidenceRecorder.AssistantAnswer("", 5L, "s1", true, List.of()),
                new TutorAiEvidenceRecorder.TokenUsage(1, 2, 0), TutorAiEvidenceRecorder.ResponseLabels.NONE,
                new TutorAiEvidenceRecorder.Answerer(null, null, null, List.of(), null));

        var request = recorded.get(0).payload();
        assertThat(request.has("hintStep")).isFalse();
        assertThat(request.has("contextFiles")).isFalse();
        assertThat(request.has("message")).isFalse();
        var response = recorded.get(1).payload();
        assertThat(response.has("message")).isFalse();
        assertThat(response.has("codeFragments")).isFalse();
        assertThat(response.get("stepId").asString()).isEqualTo("s1");
        assertThat(response.get("continuation").asBoolean()).isTrue();
    }

    @Test
    void anEditorContextIsRecordedAsFactsAndOnlyWhenPresent() {
        AiRequestEvidence withEditor = new AiRequestEvidence("AGENT", "ASSESSMENT", null, "other",
                AiRequestEvidence.CLIENT_ASSISTANT, "STUDENT", List.of(), null, null,
                new AiRequestEvidence.EditorContext("src/Main.java", 3, 2, "abc", 10));

        recorder.recordRequest(SESSION, KEY, null, "Question", withEditor);
        recorder.recordRequest(SESSION, KEY, null, "Question", META);

        var editor = recorded.get(0).payload().get("editorContext");
        assertThat(editor.get("activePath").asString()).isEqualTo("src/Main.java");
        assertThat(editor.get("line").asInt()).isEqualTo(3);
        assertThat(editor.get("neighbourFiles").asInt()).isEqualTo(2);
        assertThat(editor.get("contentSha256").asString()).isEqualTo("abc");
        assertThat(editor.get("contentLines").asInt()).isEqualTo(10);
        assertThat(recorded.get(1).payload().has("editorContext")).isFalse();
    }

    @Test
    void anAssistantRequestCarriesTheInitiatorAndTheContextFilesAsPathAndHash() {
        AiRequestEvidence assistant = new AiRequestEvidence("ASSISTED", "ASSESSMENT", null, "asks_solution",
                AiRequestEvidence.CLIENT_ASSISTANT, "STUDENT",
                List.of(new AiRequestEvidence.ContextFile("src/Main.java", "abc")));

        recorder.recordRequest(SESSION, KEY, null, "Question", assistant);

        var payload = recorded.getFirst().payload();
        assertThat(payload.has("hintStep")).isFalse();
        assertThat(payload.get("initiator").asString()).isEqualTo("STUDENT");
        assertThat(payload.get("contextFiles").get(0).get("path").asString()).isEqualTo("src/Main.java");
        assertThat(payload.get("contextFiles").get(0).get("sha256").asString()).isEqualTo("abc");
    }

    @Test
    void anAssistantResponseStoresIntentAndGuardActionOnlyWhenPresent() {
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 1L, List.of()),
                new TutorAiEvidenceRecorder.TokenUsage(1L, 2L, 0L),
                new TutorAiEvidenceRecorder.ResponseLabels("asks_solution", "TRIMMED"),
                new TutorAiEvidenceRecorder.Answerer(null, null, null, List.of(), null));
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 1L, List.of()),
                new TutorAiEvidenceRecorder.TokenUsage(1L, 2L, 0L), new TutorAiEvidenceRecorder.ResponseLabels(" ", null),
                new TutorAiEvidenceRecorder.Answerer(null, null, null, List.of(), null));

        assertThat(recorded.get(0).payload().get("intentLabel").asString()).isEqualTo("asks_solution");
        assertThat(recorded.get(0).payload().get("guardAction").asString()).isEqualTo("TRIMMED");
        assertThat(recorded.get(1).payload().has("intentLabel")).isFalse();
        assertThat(recorded.get(1).payload().has("guardAction")).isFalse();
    }

    @Test
    void anAssistantResponseCarriesFingerprintsAndTokensButNoCode() {
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L,
                List.of(new TutorAiEvidenceRecorder.CodeFragment("sha256:a", "sha256:b", 3))),
                new TutorAiEvidenceRecorder.TokenUsage(812L, 96L, 0L), TutorAiEvidenceRecorder.ResponseLabels.NONE,
                new TutorAiEvidenceRecorder.Answerer(null, null, null, List.of(), null));

        Recorded event = recorded.getFirst();
        assertThat(event.type()).isEqualTo("AI_RESPONSE");
        assertThat(event.version()).isEqualTo(2);
        assertThat(event.payload().get("state").asString()).isEqualTo("ANSWERED");
        assertThat(event.payload().get("client").asString()).isEqualTo("tpi-assistant");
        assertThat(event.payload().get("codeFragments").get(0).get("normalizedFingerprint").asString())
                .isEqualTo("sha256:b");
        assertThat(event.payload().get("promptTokens").asLong()).isEqualTo(812L);
        assertThat(event.payload().get("completionTokens").asLong()).isEqualTo(96L);
    }

    @Test
    void anAssistantResponseNamesProviderModelAndCredentialOnlyWhenKnown() {
        var usage = new TutorAiEvidenceRecorder.TokenUsage(1L, 1L, 0L);
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L, List.of()), usage,
                TutorAiEvidenceRecorder.ResponseLabels.NONE, new TutorAiEvidenceRecorder.Answerer("openai", "gpt-x", "STUDENT", List.of(), null));
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L, List.of()), usage,
                TutorAiEvidenceRecorder.ResponseLabels.NONE, new TutorAiEvidenceRecorder.Answerer(null, " ", null, List.of(), null));

        var named = recorded.get(0).payload();
        assertThat(named.get("provider").asString()).isEqualTo("openai");
        assertThat(named.get("model").asString()).isEqualTo("gpt-x");
        assertThat(named.get("credentialScope").asString()).isEqualTo("STUDENT");
        assertThat(recorded.get(1).payload().has("provider")).isFalse();
        assertThat(recorded.get(1).payload().has("model")).isFalse();
        assertThat(recorded.get(1).payload().has("credentialScope")).isFalse();
    }

    @Test
    void anAssistantResponseRecordsTheSkippedKeysAsProviderAndReasonAndTheClassifierStatus() {
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L, List.of()),
                new TutorAiEvidenceRecorder.TokenUsage(1L, 1L, 0L), TutorAiEvidenceRecorder.ResponseLabels.NONE,
                new TutorAiEvidenceRecorder.Answerer("openai", "gpt-x", "COURSE",
                        List.of(new TutorAiEvidenceRecorder.SkippedKey("gemini", "provider_not_admitted")),
                        "UNREADABLE"));

        var payload = recorded.get(0).payload();
        assertThat(payload.get("credentialScope").asString()).isEqualTo("COURSE");
        assertThat(payload.get("skippedKeys")).hasSize(1);
        assertThat(payload.get("skippedKeys").get(0).propertyNames()).containsExactlyInAnyOrder("provider", "reason");
        assertThat(payload.get("skippedKeys").get(0).get("reason").asString()).isEqualTo("provider_not_admitted");
        assertThat(payload.get("classifierStatus").asString()).isEqualTo("UNREADABLE");
    }

    @Test
    void anAssistantResponseWithoutSkippedKeysNorClassifierStatusStoresNeitherMember() {
        var usage = new TutorAiEvidenceRecorder.TokenUsage(1L, 1L, 0L);
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L, List.of()), usage,
                TutorAiEvidenceRecorder.ResponseLabels.NONE, new TutorAiEvidenceRecorder.Answerer("openai", "gpt-x", "SYSTEM", List.of(), null));
        recorder.recordAssistantResponse(SESSION, KEY, new TutorAiEvidenceRecorder.AssistantAnswer("answer", 120L, List.of()), usage,
                TutorAiEvidenceRecorder.ResponseLabels.NONE, new TutorAiEvidenceRecorder.Answerer("openai", "gpt-x", "SYSTEM", null, " "));

        assertThat(recorded.get(0).payload().has("skippedKeys")).isFalse();
        assertThat(recorded.get(0).payload().has("classifierStatus")).isFalse();
        assertThat(recorded.get(1).payload().has("skippedKeys")).isFalse();
        assertThat(recorded.get(1).payload().has("classifierStatus")).isFalse();
    }

    @Test
    void anAssistantRejectionIsMappedLikeTheTutorOne() {
        recorder.recordAssistantRejected(SESSION, KEY, true);
        recorder.recordAssistantRejected(SESSION, KEY, false);

        assertThat(recorded).extracting(event -> event.payload().get("reasonCode").asString())
                .containsExactly("LIMIT", "UPSTREAM_ERROR");
    }

    @Test
    void recordsTheRequestWithoutAClientIdentity() {
        recorder.recordRequest(SESSION, KEY, null, "Question", META);

        assertThat(recorded.getFirst().payload().has("clientRequestId")).isFalse();
    }

    @Test
    void recordsTheResponseWithItsStateAndLatency() {
        recorder.recordResponse(SESSION, KEY, TutorState.BLOCKED, "Notice", "conversation-1", 42L, "tutor-extension");

        Recorded event = recorded.getFirst();
        assertThat(event.type()).isEqualTo("AI_RESPONSE");
        assertThat(event.payload().get("state").asString()).isEqualTo("blocked");
        assertThat(event.payload().get("message").asString()).isEqualTo("Notice");
        assertThat(event.payload().get("conversationId").asString()).isEqualTo("conversation-1");
        assertThat(event.payload().get("latencyMs").asLong()).isEqualTo(42L);
    }

    @Test
    void recordsTheTokensTheModelSpentOnTheTutorTurn() {
        recorder.recordResponse(SESSION, KEY, new TutorMessage("Answer", TutorState.COMPLETED, "conversation-1", null, null,
                new TutorMessage.Usage(812L, 64L)), 42L, "tutor-extension");

        ObjectNode payload = recorded.getFirst().payload();
        assertThat(payload.get("promptTokens").asLong()).isEqualTo(812L);
        assertThat(payload.get("completionTokens").asLong()).isEqualTo(64L);
    }

    @Test
    void leavesTheTokensOutWhenTheProviderReportedNone() {
        recorder.recordResponse(SESSION, KEY, new TutorMessage("Answer", TutorState.COMPLETED, "conversation-1", null, null,
                null), 42L, "tutor-extension");

        assertThat(recorded.getFirst().payload().has("promptTokens")).isFalse();
        assertThat(recorded.getFirst().payload().has("completionTokens")).isFalse();
    }

    @Test
    void mapsAQuotaRejectionToLimitAndEveryOtherFailureToUpstreamError() {
        recorder.recordRejected(SESSION, KEY, TutorInteractionOutcome.QUOTA_REJECTED);
        recorder.recordRejected(SESSION, KEY, TutorInteractionOutcome.TIMED_OUT);
        recorder.recordRejected(SESSION, KEY, TutorInteractionOutcome.ERROR);

        assertThat(recorded).extracting(event -> event.payload().get("reasonCode").asString())
                .containsExactly("LIMIT", "UPSTREAM_ERROR", "UPSTREAM_ERROR");
    }

    @Test
    void recordsNothingWithoutAnAssessmentSession() {
        recorder.recordRequest(null, KEY, CLIENT, "Question", META);
        recorder.recordResponse(null, KEY, TutorState.COMPLETED, "Answer", "conversation-1", 1L, "tutor-extension");
        recorder.recordRejected(null, KEY, TutorInteractionOutcome.ERROR);

        assertThat(recorded).isEmpty();
    }

    @Test
    void refusesToHideAMissingRequestEvidence() {
        fail = true;

        assertThatThrownBy(() -> recorder.recordRequest(SESSION, KEY, CLIENT, "Question", META))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void neverThrowsWhenAnOutcomeCannotBeStored() {
        fail = true;

        assertThatCode(() -> recorder.recordResponse(SESSION, KEY, TutorState.COMPLETED, "Answer", "c", 1L, "tutor-extension"))
                .doesNotThrowAnyException();
        assertThatCode(() -> recorder.recordRejected(SESSION, KEY, TutorInteractionOutcome.ERROR))
                .doesNotThrowAnyException();
    }

    private record Recorded(UUID sessionId, String type, int version, ObjectNode payload) {
    }
}
