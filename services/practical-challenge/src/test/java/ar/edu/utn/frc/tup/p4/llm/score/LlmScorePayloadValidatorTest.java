package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** External schema fixtures, including agreed events not yet published by T07. */
class LlmScorePayloadValidatorTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final LlmScorePayloadValidator validator = new LlmScorePayloadValidator();

    @Test
    void preservesAnInstitutionalScoreAndOptionalSparseJustifications() throws Exception {
        ObjectNode payload = calculated();
        payload.putObject("justifications").put("autonomy", "😀".repeat(280));

        assertThat(validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload)).isEqualTo(87);
        payload.remove("justifications");
        assertThat(validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload)).isEqualTo(87);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "INVALID"})
    void refusesUnknownRubricKinds(String kind) throws Exception {
        ObjectNode payload = calculated().put("rubric_kind", kind);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("rubric_kind must be DEFAULT_INSTITUTIONAL or MODULAR_CUSTOM");
    }

    @Test
    void acceptsModularCustomRubricWithCustomDimensions() throws Exception {
        ObjectNode payload = calculated();
        payload.put("rubric_kind", "MODULAR_CUSTOM");
        ObjectNode dims = mapper.createObjectNode()
                .put("hypothesis", 85)
                .put("verification", 78)
                .put("technical_context", 80);
        payload.set("dimensions", dims);
        ObjectNode just = mapper.createObjectNode()
                .put("hypothesis", "Identified the likely cause before asking for help.")
                .put("verification", "Tested the change but missed the edge case.")
                .put("technical_context", "Included the full error and code fragment.");
        payload.set("justifications", just);

        assertThat(validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload)).isEqualTo(87);
    }

    @Test
    void acceptsSingleDimensionRubric() throws Exception {
        ObjectNode payload = calculated();
        payload.put("rubric_kind", "MODULAR_CUSTOM");
        payload.put("score", 64);
        payload.set("dimensions", mapper.createObjectNode().put("autonomy", 64));

        assertThat(validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload)).isEqualTo(64);
    }

    @Test
    void rejectsEmptyDimensions() throws Exception {
        ObjectNode payload = calculated();
        payload.set("dimensions", mapper.createObjectNode());

        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("dimensions must contain at least one dimension");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Hypothesis", "technical-context", "TECHNICAL_CONTEXT", "camelCase", "hypo thesis", ""})
    void rejectsInvalidDimensionKeyFormat(String key) throws Exception {
        ObjectNode payload = calculated().put("rubric_kind", "MODULAR_CUSTOM");
        ObjectNode dims = mapper.createObjectNode().put(key, 80);
        payload.set("dimensions", dims);

        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("dimension keys must contain only lowercase Unicode letters, decimal digits or underscores");
    }

    @ParameterizedTest
    @ValueSource(strings = {"comprensi\u00f3n", "ni\u00f1ez", "1er_intento", "1dimension", "_context", "\u0661_intento"})
    void acceptsDimensionKeysPublishedByTheEvaluator(String key) throws Exception {
        ObjectNode payload = calculated().put("rubric_kind", "MODULAR_CUSTOM");
        payload.putObject("dimensions").put(key, 80);
        payload.putObject("justifications").put(key, "The evidence supports this score.");

        assertThat(validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload)).isEqualTo(87);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "extra", "custom"})
    void requiresExactlyTheInstitutionalDimensions(String scenario) throws Exception {
        ObjectNode payload = calculated();
        ObjectNode dimensions = (ObjectNode) payload.path("dimensions");
        switch (scenario) {
            case "missing" -> dimensions.remove("autonomy");
            case "extra" -> dimensions.put("hypothesis", 80);
            default -> payload.putObject("dimensions").put("hypothesis", 80);
        }

        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("DEFAULT_INSTITUTIONAL requires exactly the five institutional dimensions");
    }

    @Test
    void rejectsJustificationsOutsideTheModularDimensions() throws Exception {
        ObjectNode payload = calculated().put("rubric_kind", "MODULAR_CUSTOM");
        payload.putObject("dimensions").put("hypothesis", 80);
        payload.putObject("justifications").put("clarity", "Not a dimension of this rubric.");

        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("justifications must map dimension keys to text");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void rejectsOutOfRangeDimensionScore(int score) throws Exception {
        ObjectNode payload = calculated();
        payload.set("dimensions", mapper.createObjectNode().put("autonomy", score));

        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class)
                .hasMessage("autonomy must be an integer from 0 to 100");
    }

    @Test
    void requiresRubricKindAndRejectsNullInsteadOfTreatingItAsOptional() throws Exception {
        ObjectNode payload = calculated();
        payload.remove("rubric_kind");
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .hasMessage("rubric_kind is required");
        payload.putNull("rubric_kind");
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .hasMessage("rubric_kind is required");
        payload.put("rubric_kind", "");
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .hasMessage("rubric_kind is required");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{\"other\":\"text\"}", "{\"clarity\":null}",
            "{\"clarity\":2}", "{\"clarity\":\"\"}"})
    void rejectsMalformedJustifications(String value) throws Exception {
        ObjectNode payload = calculated();
        payload.set("justifications", mapper.readTree(value));
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void rejectsJustificationsBeyondTheCodePointLimit() throws Exception {
        ObjectNode payload = calculated();
        payload.putObject("justifications").put("clarity", "😀".repeat(281));
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_CALCULATED, payload))
                .hasMessage("justifications must contain 1 to 280 Unicode code points");
    }

    @ParameterizedTest
    @ValueSource(strings = {"score", "dimensions", "justifications", "retry_from"})
    void rejectsGradeOrRetryFieldsInNotEvaluatedEventsEvenWhenNull(String field) {
        ObjectNode payload = mapper.createObjectNode().put("reason", "NO_CHAT").putNull(field);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_NOT_EVALUATED, payload))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "5.5", "\"5\"", "null", "2147483648"})
    void rejectsInvalidRetryCounts(String count) throws Exception {
        ObjectNode payload = mapper.createObjectNode().put("occurred_at", "2026-10-09T12:00:00Z");
        payload.set("attempt_count", mapper.readTree(count));
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_DEFERRED_RETRY_EXHAUSTED, payload))
                .hasMessage("attempt_count must be a positive integer of retries performed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-09T12:00:00+00:00", "invalidZ", ""})
    void rejectsInvalidTerminalUtcTimes(String time) {
        ObjectNode payload = mapper.createObjectNode().put("attempt_count", 5).put("occurred_at", time);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_DEFERRED_RETRY_EXHAUSTED, payload))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @Test
    void acceptsAnUnderReviewEventWithOrWithoutAChallenge() {
        ObjectNode payload = mapper.createObjectNode().put("review_due_at", "2026-10-10T08:00:00Z");
        assertThat(validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload)).isNull();
        payload.putNull("challenge_id");
        assertThat(validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload)).isNull();
        payload.put("challenge_id", "d13396e1-0643-4c8f-b895-e88743790ad7");
        assertThat(validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"score", "dimensions", "justifications", "retry_from"})
    void rejectsGradeOrRetryFieldsInUnderReviewEvents(String field) {
        ObjectNode payload = mapper.createObjectNode().put("review_due_at", "2026-10-10T08:00:00Z")
                .putNull(field);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload))
                .isInstanceOf(InvalidLlmEventException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10-10T08:00:00+00:00", "invalidZ", ""})
    void rejectsAMissingOrNonUtcReviewDeadline(String time) {
        ObjectNode payload = mapper.createObjectNode().put("review_due_at", time);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload))
                .isInstanceOf(InvalidLlmEventException.class);
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW,
                mapper.createObjectNode())).hasMessage("review_due_at is required");
    }

    @Test
    void rejectsAChallengeIdThatIsNotAUuid() {
        ObjectNode payload = mapper.createObjectNode().put("review_due_at", "2026-10-10T08:00:00Z")
                .put("challenge_id", "not-a-uuid");
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_UNDER_REVIEW, payload))
                .hasMessage("challenge_id must be a UUID");
    }

    @Test
    void rejectsUnknownTerminalReasons() {
        ObjectNode payload = mapper.createObjectNode().put("reason", "MODEL_UNAVAILABLE");
        assertThatThrownBy(() -> validator.validate(LlmScoreProcessor.SCORE_NOT_EVALUATED, payload))
                .hasMessage("reason is not supported");
    }

    private ObjectNode calculated() throws Exception {
        return (ObjectNode) mapper.readTree("""
                {"score":87,"rubric_kind":"DEFAULT_INSTITUTIONAL",
                 "rubric_version_id":"d13396e1-0643-4c8f-b895-e88743790ad7",
                 "dimensions":{"autonomy":80,"clarity":81,"progression":82,"compliance":83,"efficiency":84},
                 "evaluator":{"provider":"fake","model":"fixture"}}
                """);
    }
}
