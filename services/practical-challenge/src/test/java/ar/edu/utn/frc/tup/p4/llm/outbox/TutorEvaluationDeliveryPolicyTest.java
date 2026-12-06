package ar.edu.utn.frc.tup.p4.llm.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class TutorEvaluationDeliveryPolicyTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void turnLimitAcceptsTheBoundaryAndRejectsTheNextTurn() throws Exception {
        assertThat(policy(false).retentionReason(body(Collections.nCopies(200, turn("Hint"))))).isNull();
        assertThat(policy(false).retentionReason(body(Collections.nCopies(201, turn("Hint")))))
                .isEqualTo("TURN_COUNT_EXCEEDED");
    }

    @Test
    void contentLimitCountsUnicodeCodePointsInsteadOfUtf16Units() throws Exception {
        String emoji = new String(Character.toChars(0x1F600));
        assertThat(policy(false).retentionReason(body(List.of(turn(emoji.repeat(4000)))))).isNull();
        assertThat(policy(false).retentionReason(body(List.of(turn(emoji.repeat(4001))))))
                .isEqualTo("TURN_CONTENT_EXCEEDED");
    }

    @Test
    void byteLimitIncludesTheCompleteEnvelopeAndAcceptsTheExactBoundary() throws Exception {
        String original = body(List.of(turn("Hint")));
        String exact = original + " ".repeat(512 * 1024 - original.length());
        assertThat(policy(false).retentionReason(exact)).isNull();
        assertThat(policy(false).retentionReason(exact + " ")).isEqualTo("EVENT_BYTES_EXCEEDED");
        String unicodeEnvelope = mapper.writeValueAsString(Map.of("metadata", "é".repeat(263000),
                "payload", Map.of("transcript", List.of(turn("Hint")))));
        assertThat(policy(false).retentionReason(unicodeEnvelope))
                .isEqualTo("EVENT_BYTES_EXCEEDED");
    }

    @Test
    void noEvidenceNeedsVerifiedPeerReadinessAndNeverCreatesAResponse() throws Exception {
        String empty = body(List.of());
        assertThat(policy(false).retentionReason(empty)).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(policy(true).retentionReason(empty)).isNull();
        var unavailable = Map.of("role", "student", "content", "Question", "outcome", "unavailable");
        String failed = body(List.of(unavailable));
        assertThat(policy(false).retentionReason(failed)).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(policy(true).retentionReason(failed)).isNull();
        assertThat(policy(false).retentionReason(body(List.of(turn(" ")))))
                .isEqualTo("NO_USABLE_EVIDENCE");
    }

    @Test
    void onlyAnEmptyTranscriptProvesThatTheStudentNeverOpenedTheTutor() throws Exception {
        assertThat(policy(false).noChat(body(List.of()))).isTrue();
        assertThat(policy(true).noChat(body(List.of()))).isTrue();
        var unavailable = Map.of("role", "student", "content", "Question", "outcome", "unavailable");
        assertThat(policy(false).noChat(body(List.of(unavailable)))).isFalse();
        assertThat(policy(false).noChat(body(List.of(turn(" "))))).isFalse();
        assertThat(policy(false).noChat(body(List.of(turn("Hint"))))).isFalse();
    }

    @Test
    void malformedOrOversizedEvidenceNeverCountsAsNoChat() throws Exception {
        assertThat(policy(false).noChat(null)).isFalse();
        assertThat(policy(false).noChat("{not json")).isFalse();
        assertThat(policy(false).noChat(body(List.of()) + "{}")).isFalse();
        assertThat(policy(false).noChat("{\"payload\":{}}")).isFalse();
        assertThat(policy(false).noChat("{\"payload\":{\"transcript\":\"\"}}")).isFalse();
        String empty = body(List.of());
        assertThat(policy(false).noChat(empty + " ".repeat(512 * 1024 - empty.length()))).isTrue();
        assertThat(policy(false).noChat(empty + " ".repeat(512 * 1024 - empty.length() + 1))).isFalse();
    }

    @Test
    void enrichedEventsRequireTheOutcomeGateEvenWithNoEvidenceReadiness() throws Exception {
        String enriched = enriched("challenge_id");
        assertThat(gateDisabled().retentionReason(enriched)).isEqualTo("OUTCOME_CONTRACT_PENDING");
        assertThat(policy(false).retentionReason(enriched)).isNull();
    }

    @Test
    void rowsStoredBeforeTheSnakeCaseWireStillCountAsEnrichedThroughTheirCamelCaseKey() throws Exception {
        String legacy = enriched("challengeId");
        assertThat(gateDisabled().retentionReason(legacy)).isEqualTo("OUTCOME_CONTRACT_PENDING");
        assertThat(policy(false).retentionReason(legacy)).isNull();
    }

    @Test
    void anEventCarryingBothChallengeKeysIsEnrichedAndKeepsTheOutcomeValidation() throws Exception {
        var invalidOutcome = Map.of("role", "tutor", "content", "Hint", "outcome", "pending");
        String both = mapper.writeValueAsString(Map.of("payload", Map.of("challenge_id", "challenge",
                "challengeId", "challenge", "transcript", List.of(invalidOutcome))));

        assertThat(policy(false).retentionReason(both)).isEqualTo("INVALID_SNAPSHOT");
        assertThat(gateDisabled().retentionReason(enriched("challenge_id", "challengeId")))
                .isEqualTo("OUTCOME_CONTRACT_PENDING");
    }

    @Test
    void aPayloadWithoutAnyChallengeKeyIsTheLegacyShapeAndNeedsNoOutcome() throws Exception {
        assertThat(gateDisabled().retentionReason(body(List.of(turn("Hint"))))).isNull();
    }

    @Test
    void aChallengeIdAloneDoesNotMakeTheLegacyShapeOutcomeAware() throws Exception {
        // The legacy event now carries challenge_id for the calibration gate; its turns have no outcome.
        assertThat(gateDisabled().retentionReason(legacyWithChallenge(List.of(turn("Hint"))))).isNull();
        assertThat(gateDisabled().retentionReason(legacyWithChallenge(List.of()))).isNull();
        assertThat(policy(false).retentionReason(legacyWithChallenge(List.of(turn("Hint"))))).isNull();
    }

    @Test
    void aTurnOutcomeMakesTheEventOutcomeAwareWithoutAnyChallengeKey() throws Exception {
        var completed = Map.of("role", "tutor", "content", "Hint", "outcome", "completed");
        String body = body(List.of(completed));
        assertThat(gateDisabled().retentionReason(body)).isEqualTo("OUTCOME_CONTRACT_PENDING");
        assertThat(policy(false).retentionReason(body)).isNull();
    }

    @Test
    void aConversationIdMarksTheSnapshotEvenWhenItsTranscriptIsEmpty() throws Exception {
        for (String key : List.of("conversation_id", "conversationId")) {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("challenge_id", "challenge");
            payload.put(key, null);
            payload.put("transcript", List.of());
            String body = mapper.writeValueAsString(Map.of("payload", payload));
            assertThat(gateDisabled().retentionReason(body)).as(key).isEqualTo("OUTCOME_CONTRACT_PENDING");
            assertThat(policy(true).retentionReason(body)).as(key).isNull();
        }
    }

    @Test
    void anOutcomeAwareEventStillRequiresEveryTurnToCarryAnOutcome() throws Exception {
        var withOutcome = Map.of("role", "tutor", "content", "Hint", "outcome", "completed");
        assertThat(policy(false).retentionReason(body(List.of(withOutcome, turn("No outcome")))))
                .isEqualTo("INVALID_SNAPSHOT");
    }

    @Test
    void malformedEvidenceIsRetainedWithNoContentInTheDiagnostic() {
        for (String value : List.of("null", "not json", "{}", "{} {}", "{\"payload\":{\"transcript\":[{}]}}")) {
            assertThat(policy(false).retentionReason(value)).isEqualTo("INVALID_SNAPSHOT");
        }
    }

    private TutorEvaluationDeliveryPolicy gateDisabled() {
        return new TutorEvaluationDeliveryPolicy(mapper, new TutorEvaluationSnapshotProperties(false),
                new TutorEvaluationDeliveryProperties(true));
    }

    private String legacyWithChallenge(List<?> turns) throws Exception {
        return mapper.writeValueAsString(Map.of("payload", Map.of("challenge_id", "challenge", "transcript", turns)));
    }

    private String enriched(String... challengeKeys) throws Exception {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        for (String key : challengeKeys) {
            payload.put(key, "challenge");
        }
        payload.put("transcript", List.of(Map.of("role", "tutor", "content", "Hint", "outcome", "completed")));
        return mapper.writeValueAsString(Map.of("payload", payload));
    }

    private TutorEvaluationDeliveryPolicy policy(boolean ready) {
        return new TutorEvaluationDeliveryPolicy(mapper, new TutorEvaluationSnapshotProperties(true),
                new TutorEvaluationDeliveryProperties(ready));
    }

    private Map<String, String> turn(String content) {
        return Map.of("role", "tutor", "content", content);
    }

    private String body(List<?> turns) throws Exception {
        return mapper.writeValueAsString(Map.of("payload", Map.of("transcript", turns)));
    }
}
