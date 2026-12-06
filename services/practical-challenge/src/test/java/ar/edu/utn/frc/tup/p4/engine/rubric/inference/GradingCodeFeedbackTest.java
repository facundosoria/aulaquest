package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingCodeFeedbackTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String COMMENT = """
            {"criterion_id":"code_quality","path":"Main.java","start_line":2,"end_line":2,
             "body":"Review whether this name communicates the responsibility of the class."}
            """;
    private final GradingModelOutputReader reader = new GradingModelOutputReader();
    private final GradingCodeCommentValidator validator = new GradingCodeCommentValidator();

    @Test
    void v2AddsGuidanceOnlyCommentsWithoutChangingPinnedV1TextOrSchema() {
        var old = new GradingPromptRenderer().render(GradingPromptFixtures.request("practical-grading-v1",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA));
        var current = new GradingPromptRenderer().render(request());
        var schema = JSON.readTree(current.outputSchemaJson());

        assertThat(old.templateVersion()).isEqualTo("practical-grading-v1");
        assertThat(JSON.readTree(old.outputSchemaJson()).path("properties").has("comments")).isFalse();
        assertThat(current.templateVersion()).isEqualTo("practical-grading-v2");
        assertThat(current.inputJson()).isEqualTo(old.inputJson());
        assertThat(current.payloadHash()).isNotEqualTo(old.payloadHash());
        assertThat(current.systemInstructions()).contains("Provide learning guidance, not the answer", "general summary",
                "Never provide replacement code", "criterion feedback, the summary and every code comment");
        assertThat(schema.path("properties").path("comments").path("maxItems").asInt()).isEqualTo(100);
        assertThat(schema.path("properties").path("comments").path("items").path("additionalProperties").asBoolean()).isFalse();
        assertThat(schema.path("properties").path("comments").path("items").path("properties").has("suggestion")).isFalse();
        assertThat(current.toString()).doesNotContain("PRIVATE_TEACHER_TEXT");
    }

    @Test
    void acceptsGeneralFeedbackAndAnOptionalEmptyCommentCollection() {
        var output = read("[]");
        assertThat(output.comments()).isEmpty();
        assertThat(output.summary()).isEqualTo("Improve the edge case handling.");
        assertThat(output.discardedCommentCount()).isZero();
        assertThat(new GradingInferenceResponseValidator().validate(request(), output).grade()).isEqualByComparingTo("62.00");
    }

    @Test
    void validLineCommentUsesTheExactRetainedSourceAndCriterion() {
        var output = read("[" + COMMENT + "]");
        assertThat(output.comments()).containsExactly(new GradingCodeComment("code_quality", "Main.java", 2, 2,
                "Review whether this name communicates the responsibility of the class."));
        assertThat(output.discardedCommentCount()).isZero();
        assertThat(output.comments().getFirst().toString()).doesNotContain("Main.java", "Review whether");
        assertThatThrownBy(() -> output.comments().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "1", "[]",
            "{\"criterion_id\":\"code_quality\",\"path\":\"Main.java\",\"start_line\":3,\"end_line\":3,\"body\":\"Bad anchor\"}",
            "{\"criterion_id\":\"code_quality\",\"path\":\"Missing.java\",\"start_line\":1,\"end_line\":1,\"body\":\"Bad file\"}"})
    void dropsIndividualMalformedObservationsWithoutChangingTheValidGrade(String bad) {
        var output = read("[" + COMMENT + "," + bad + "]");
        assertThat(output.comments()).hasSize(1);
        assertThat(output.discardedCommentCount()).isEqualTo(1);
        assertThat(new GradingInferenceResponseValidator().validate(request(), output).grade()).isEqualByComparingTo("62.00");
    }

    @Test
    void rejectsUnknownFieldsReplacementSuggestionsBadRangesUnicodeAndNonIntegerLinesPerComment() {
        for (String invalid : List.of(COMMENT.replace("\"body\":", "\"suggestion\":\"return answer;\",\"body\":"),
                COMMENT.replace("\"code_quality\"", "\"unknown\""), COMMENT.replace("Main.java", "../Main.java"),
                COMMENT.replace("Main.java", "main.java"), COMMENT.replace("\"start_line\":2", "\"start_line\":0"),
                COMMENT.replace("\"start_line\":2", "\"start_line\":2.0"), COMMENT.replace("\"end_line\":2", "\"end_line\":1"),
                COMMENT.replace("\"start_line\":2", "\"start_line\":2147483648"),
                COMMENT.replace("Review whether this name communicates the responsibility of the class.", " "),
                COMMENT.replace("Review whether this name communicates the responsibility of the class.", "\\uD800"),
                COMMENT.replace("Review whether this name communicates the responsibility of the class.", "x".repeat(5001)))) {
            var output = read("[" + invalid + "," + COMMENT + "]");
            assertThat(output.comments()).hasSize(1);
            assertThat(output.discardedCommentCount()).isEqualTo(1);
        }
    }

    @Test
    void duplicatesAreDiscardedButDuplicateJsonMembersStillRejectTheUntrustworthyEnvelope() {
        assertThat(read("[" + COMMENT + "," + COMMENT + "]").discardedCommentCount()).isEqualTo(1);
        assertThatThrownBy(() -> read("[" + COMMENT.replace("\"path\":", "\"path\":\"Other.java\",\"path\":") + "]"))
                .isInstanceOf(IllegalArgumentException.class).hasNoCause();
    }

    @Test
    void optionalCommentsNeverRepairInvalidScoresOrEnvelopeAndCorrelationStillPrecedesParsing() {
        for (String invalid : List.of(body("[]").replace("\"score\":90", "\"score\":101"),
                body("[]").replace("\"comments\":[]", "\"comments\":null"),
                body("[]").replace("\"comments\":[]", "\"extra\":[],\"comments\":[]"),
                GradingPromptFixtures.OUTPUT, body("[]") + " {}", body("[" + (COMMENT + ",").repeat(100) + COMMENT + "]"))) {
            assertThatThrownBy(() -> reader.read(request(), request().inferenceId(), request().payloadHash(), invalid))
                    .isInstanceOf(IllegalArgumentException.class).hasNoCause();
        }
        assertThatThrownBy(() -> reader.read(request(), UUID.randomUUID(), request().payloadHash(), "PRIVATE_INVALID_JSON"))
                .hasMessage("Inference output must match the retained request identity and input").hasNoCause();
        var unknown = GradingPromptFixtures.request("practical-grading-unknown", ProgrammingLanguage.JAVA);
        assertThatThrownBy(() -> reader.read(unknown, unknown.inferenceId(), unknown.payloadHash(), body("[]")))
                .hasMessage("The pinned grading response contract is not supported");
    }

    @Test
    void v1DoesNotAcceptTheNewFieldAndHistoricalStoredOutputStillDecodesWithoutComments() {
        var old = GradingPromptFixtures.request();
        assertThatThrownBy(() -> reader.read(old, old.inferenceId(), old.payloadHash(), body("[]")))
                .isInstanceOf(IllegalArgumentException.class);
        var output = reader.read(old, old.inferenceId(), old.payloadHash(), GradingPromptFixtures.OUTPUT);
        var codec = new GradingInferenceSnapshotCodec();
        var historic = JSON.readTree(codec.encodeOutcome(output));
        ((tools.jackson.databind.node.ObjectNode) historic).remove("comments");
        ((tools.jackson.databind.node.ObjectNode) historic).remove("discardedCommentCount");
        assertThat(codec.decodeOutcome(JSON.writeValueAsString(historic))).isEqualTo(output);
        assertThat(codec.decodeOutcome(codec.encodeOutcome(read("[" + COMMENT + "]"))).comments()).hasSize(1);
    }

    @Test
    void adapterFilteringPreservesScoresAndCountsDiscardedAnchorsWithoutRetainingBadText() {
        var output = read("[" + COMMENT + "]");
        var comments = new ArrayList<>(output.comments());
        comments.add(new GradingCodeComment("code_quality", "Main.java", 999, 999, "PRIVATE_INVALID_COMMENT"));
        var adapterOutput = new GradingInferencePort.Completed(output.inferenceId(), output.payloadHash(), output.scores(),
                output.summary(), comments, 0);
        var filtered = validator.filter(request(), adapterOutput);
        assertThat(filtered.scores()).isEqualTo(output.scores());
        assertThat(filtered.comments()).isEqualTo(output.comments());
        assertThat(filtered.discardedCommentCount()).isEqualTo(1);
        assertThat(new GradingInferenceSnapshotCodec().encodeOutcome(filtered)).doesNotContain("PRIVATE_INVALID_COMMENT");
        assertThatThrownBy(() -> new GradingInferencePort.Completed(output.inferenceId(), output.payloadHash(), output.scores(),
                output.summary(), comments, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThat(output.scores().getFirst().score()).isEqualByComparingTo(BigDecimal.valueOf(90));
    }

    @Test
    void v5CommentsAreKeptBeforeStorage() {
        var v5 = GradingPromptFixtures.requestV5("es");
        String body = GradingPromptFixtures.OUTPUT_V5.replace("\"comments\":[]", "\"comments\":[" + COMMENT + "]");
        var output = reader.read(v5, v5.inferenceId(), v5.payloadHash(), body);
        assertThat(output.comments()).hasSize(1);

        var filtered = validator.filter(v5, output);

        assertThat(filtered.comments()).isEqualTo(output.comments());
        assertThat(filtered.discardedCommentCount()).isZero();
        assertThat(filtered).isEqualTo(output);
    }

    private GradingInferencePort.Completed read(String comments) {
        var request = request();
        return reader.read(request, request.inferenceId(), request.payloadHash(), body(comments));
    }

    private static String body(String comments) {
        return GradingPromptFixtures.OUTPUT.stripTrailing().replaceFirst("}$", ",\"comments\":" +
                java.util.regex.Matcher.quoteReplacement(comments) + "}");
    }

    private static GradingInferenceRequest request() {
        return GradingPromptFixtures.request(GradingPromptRenderer.COMMENT_TEMPLATE, ProgrammingLanguage.JAVA);
    }
}
