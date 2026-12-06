package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingModelOutputReaderTest {

    private final GradingModelOutputReader reader = new GradingModelOutputReader();
    private final GradingInferenceRequest request = GradingPromptFixtures.request();

    @Test
    void readsOnlyScoresAndFeedbackThenUsesPracticalWeightsInRubricOrder() {
        var output = read(GradingPromptFixtures.OUTPUT);
        var grade = new GradingInferenceResponseValidator().validate(request, output);

        assertThat(grade.grade()).isEqualByComparingTo("62.00");
        assertThat(grade.criteria()).extracting(value -> value.criterionId()).containsExactly("functional_correctness", "code_quality");
        assertThat(output.inferenceId()).isEqualTo(request.inferenceId());
        assertThat(output.payloadHash()).isEqualTo(request.payloadHash());
    }

    @ParameterizedTest
    @MethodSource("invalidOutputs")
    void rejectsAmbiguousMalformedOrExtendedOutputWithoutEchoingModelContent(String body) {
        assertThatThrownBy(() -> read(body)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Model output does not match the pinned grading response contract")
                .hasNoCause();
    }

    @Test
    void acceptsTheRefactoringV3CommentsContract() {
        var refactoring = GradingPromptFixtures.request(GradingPromptRenderer.REFACTORING_TEMPLATE,
                ProgrammingLanguage.JAVA, "{\"behavior\":{\"preserved\":true}}");
        String body = GradingPromptFixtures.OUTPUT.replace("\"summary\":", "\"comments\":[],\"summary\":");

        var output = reader.read(refactoring, refactoring.inferenceId(), refactoring.payloadHash(), body);

        assertThat(output.scores()).hasSize(2);
        assertThat(output.comments()).isEmpty();
    }

    @Test
    void theReadableTextTemplateRejectsASingleLetterFeedbackOrSummaryThatV1StillAccepts() {
        var v1 = GradingPromptFixtures.request(DefaultGradingRubric.LEGACY_PROMPT_TEMPLATE_VERSION, ProgrammingLanguage.JAVA);
        String letters = GradingPromptFixtures.OUTPUT.replace("Improve the naming.", "A").replace("Improve the edge case handling.", "S");
        String shortSummary = GradingPromptFixtures.OUTPUT.replace("Improve the edge case handling.", "S");
        String padded = GradingPromptFixtures.OUTPUT.replace("Improve the naming.", "A" + " ".repeat(20));

        assertThat(reader.read(v1, v1.inferenceId(), v1.payloadHash(), letters).summary()).isEqualTo("S");
        for (String body : new String[] {letters, shortSummary, padded}) {
            assertThatThrownBy(() -> read(body)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Model output does not match the pinned grading response contract");
        }
        assertThat(read(GradingPromptFixtures.OUTPUT).summary()).isEqualTo("Improve the edge case handling.");
    }

    @Test
    void v5RequiresNonBlankBoundedScoringGuidanceAndCommentsWhileV4AndV1RejectThem() {
        var v5 = GradingPromptFixtures.requestV5("es");
        String v5WithComment = GradingPromptFixtures.OUTPUT_V5.replace("\"comments\":[]",
                "\"comments\":[{\"criterion_id\":\"code_quality\",\"path\":\"Main.java\",\"start_line\":1,\"end_line\":2,\"body\":\"Usá un nombre descriptivo para la clase.\"}]");
        var v5Output = reader.read(v5, v5.inferenceId(), v5.payloadHash(), v5WithComment);
        assertThat(v5Output.scores()).extracting(s -> s.scoringGuidance())
                .containsExactly("Use clear, descriptive identifiers across all classes and methods.",
                        "Pass all functional requirements and boundary test cases.");
        assertThat(v5Output.comments()).singleElement().satisfies(comment -> {
            assertThat(comment.criterionId()).isEqualTo("code_quality");
            assertThat(comment.path()).isEqualTo("Main.java");
            assertThat(comment.body()).isEqualTo("Usá un nombre descriptivo para la clase.");
        });

        // v5 rejects missing comments, missing scoring_guidance, too-short, or too-long scoring_guidance
        String v5WithoutComments = GradingPromptFixtures.OUTPUT_V5.replace("\"comments\":[],", "");
        assertThatThrownBy(() -> reader.read(v5, v5.inferenceId(), v5.payloadHash(), v5WithoutComments))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> reader.read(v5, v5.inferenceId(), v5.payloadHash(), GradingPromptFixtures.OUTPUT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Model output does not match the pinned grading response contract");
        String shortGuidance = GradingPromptFixtures.OUTPUT_V5.replace(
                "Use clear, descriptive identifiers across all classes and methods.", "Too short");
        assertThatThrownBy(() -> reader.read(v5, v5.inferenceId(), v5.payloadHash(), shortGuidance))
                .isInstanceOf(IllegalArgumentException.class);
        String tooLongGuidance = GradingPromptFixtures.OUTPUT_V5.replace(
                "Use clear, descriptive identifiers across all classes and methods.",
                "A".repeat(GradingPromptRenderer.MAX_SCORING_GUIDANCE_LENGTH + 1));
        assertThatThrownBy(() -> reader.read(v5, v5.inferenceId(), v5.payloadHash(), tooLongGuidance))
                .isInstanceOf(IllegalArgumentException.class);

        // v4 and v1 remain unchanged and reject extra scoring_guidance / comments fields
        assertThatThrownBy(() -> read(GradingPromptFixtures.OUTPUT_V5))
                .isInstanceOf(IllegalArgumentException.class);
        var v1 = GradingPromptFixtures.request(DefaultGradingRubric.LEGACY_PROMPT_TEMPLATE_VERSION, ProgrammingLanguage.JAVA);
        assertThatThrownBy(() -> reader.read(v1, v1.inferenceId(), v1.payloadHash(), GradingPromptFixtures.OUTPUT_V5))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mismatchedTransportIdentityIsRejectedBeforeParsingUntrustedOutput() {
        assertThatThrownBy(() -> reader.read(request, UUID.randomUUID(), request.payloadHash(), "PRIVATE_INVALID_BODY"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Inference output must match the retained request identity and input");
        assertThatThrownBy(() -> reader.read(request, request.inferenceId(), "0".repeat(64), GradingPromptFixtures.OUTPUT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsWhitespaceAroundACompleteObjectWithoutRewritingFeedback() {
        var output = read("\n\t " + GradingPromptFixtures.OUTPUT.replace("Improve the naming.", "  Keep this spacing.  ") + "\r\n ");

        assertThat(output.scores().getFirst().feedback()).isEqualTo("  Keep this spacing.  ");
    }

    @Test
    void aLocalAdapterDoubleCanRenderThenDecodeWithoutModelEchoesOfIdentity() {
        GradingInferencePort fake = input -> {
            var prompt = new GradingPromptRenderer().render(input);
            assertThat(prompt.inputJson()).doesNotContain(input.inferenceId().toString(), input.payloadHash());
            return reader.read(input, prompt.inferenceId(), prompt.payloadHash(), GradingPromptFixtures.OUTPUT);
        };

        var result = (GradingInferencePort.Completed) fake.infer(request);
        assertThat(new GradingInferenceResponseValidator().validate(request, result).grade()).isEqualByComparingTo("62.00");
    }

    private final GradingInferenceRequest v6Request = GradingPromptFixtures.requestV6();

    private GradingInferencePort.Completed readV6(String body) {
        return reader.read(v6Request, v6Request.inferenceId(), v6Request.payloadHash(), body);
    }

    @Test
    void v6ReadsStrengthsImprovementsGuidanceAndPrivateNotesInRubricOrder() {
        var output = readV6(GradingPromptFixtures.OUTPUT_V6);

        assertThat(output.scores()).extracting(value -> value.criterionId())
                .containsExactly("functional_correctness", "code_quality");
        var quality = output.scores().get(1);
        assertThat(quality.strengths()).containsExactly("Small methods.");
        assertThat(quality.improvements()).containsExactly("Rename the helper.");
        assertThat(quality.scoringGuidance()).isEqualTo("Use clear identifiers.");
        assertThat(output.scores().get(0).strengths()).isEmpty();
        assertThat(output.notesForTeacher()).isEqualTo("The last file looks truncated.");
        assertThat(output.comments()).isEmpty();
    }

    @Test
    void v6AcceptsAFencedAnswerWithAPreamble() {
        var fixes = new java.util.ArrayList<GradingOutputNormalizer.Normalization>();
        String body = "Here is my grading {as asked}:\n```json\n" + GradingPromptFixtures.OUTPUT_V6 + "```\nHope it helps.";

        var output = reader.read(v6Request, v6Request.inferenceId(), v6Request.payloadHash(), body, fixes::add);

        assertThat(output.scores()).hasSize(2);
        assertThat(fixes).contains(GradingOutputNormalizer.Normalization.WRAPPER_STRIPPED);
    }

    @Test
    void v6CoercesANumericStringAndADecimalScore() {
        String body = GradingPromptFixtures.OUTPUT_V6.replace("\"score\":90", "\"score\":\"85\"")
                .replace("\"score\":50", "\"score\":50.0");
        var fixes = new java.util.ArrayList<GradingOutputNormalizer.Normalization>();

        var output = reader.read(v6Request, v6Request.inferenceId(), v6Request.payloadHash(), body, fixes::add);

        assertThat(output.scores()).extracting(value -> value.score().intValue()).containsExactly(50, 85);
        assertThat(fixes).containsOnly(GradingOutputNormalizer.Normalization.SCORE_COERCED);
        assertThat(fixes).hasSize(2);
    }

    @Test
    void v6NormalizesTheCriterionIdentifier() {
        var output = readV6(GradingPromptFixtures.OUTPUT_V6.replace("\"code_quality\"", "\" Code_Quality \""));

        assertThat(output.scores()).extracting(value -> value.criterionId())
                .containsExactly("functional_correctness", "code_quality");
    }

    @Test
    void aLongFeedbackIsTrimmedNotRejected() {
        String longText = "x".repeat(6000);
        String body = GradingPromptFixtures.OUTPUT_V6.replace("Improve the naming.", longText)
                .replace("Use clear identifiers.", "g".repeat(2000))
                .replace("The last file looks truncated.", "n".repeat(3000));

        var output = readV6(body);

        assertThat(output.scores().get(1).feedback()).hasSize(GradingOutputNormalizer.MAX_FEEDBACK_LENGTH);
        assertThat(output.scores().get(1).scoringGuidance()).hasSize(GradingOutputNormalizer.MAX_GUIDANCE_LENGTH);
        assertThat(output.notesForTeacher()).hasSize(GradingOutputNormalizer.MAX_NOTES_LENGTH);
    }

    @Test
    void moreThanTwoStrengthsKeepTheFirstTwo() {
        String body = GradingPromptFixtures.OUTPUT_V6.replace("\"strengths\":[\"Small methods.\"]",
                "\"strengths\":[\"One.\",\"\",\"Two.\",\"Three.\",\"" + "s".repeat(400) + "\"]");

        var strengths = readV6(body).scores().get(1).strengths();

        assertThat(strengths).containsExactly("One.", "Two.");
    }

    @Test
    void unknownFieldsAreIgnoredInV6ButStillRejectedInV4() {
        String v6 = GradingPromptFixtures.OUTPUT_V6.replace("\"summary\":", "\"level\":\"high\",\"summary\":")
                .replace("\"score\":50", "\"score\":50,\"confidence\":0.9");
        var fixes = new java.util.ArrayList<GradingOutputNormalizer.Normalization>();

        var output = reader.read(v6Request, v6Request.inferenceId(), v6Request.payloadHash(), v6, fixes::add);

        assertThat(output.scores()).hasSize(2);
        assertThat(fixes).containsExactly(GradingOutputNormalizer.Normalization.UNKNOWN_FIELD_IGNORED,
                GradingOutputNormalizer.Normalization.UNKNOWN_FIELD_IGNORED);
        String v4 = GradingPromptFixtures.OUTPUT.replace("\"summary\":", "\"level\":\"high\",\"summary\":");
        assertThatThrownBy(() -> read(v4)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Model output does not match the pinned grading response contract");
    }

    @Test
    void duplicateKeysAreStillRejected() {
        String body = GradingPromptFixtures.OUTPUT_V6.replace("\"score\":90", "\"score\":90,\"score\":10");

        assertThatThrownBy(() -> readV6(body)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Model output does not match the pinned grading response contract").hasNoCause();
        assertThatThrownBy(() -> readV6("```json\n" + body + "\n```")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @MethodSource("v6AnswersThatNeedACorrection")
    void aMissingCriterionOrEmptyFeedbackAsksForACorrection(String body) {
        assertThatThrownBy(() -> readV6(body)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Model output does not match the pinned grading response contract").hasNoCause();
    }

    private static Stream<String> v6AnswersThatNeedACorrection() {
        String valid = GradingPromptFixtures.OUTPUT_V6;
        return Stream.of(
                valid.replace("\"criterion_id\":\"code_quality\"", "\"criterion_id\":\"other\""),
                valid.replace("\"criterion_id\":\"code_quality\"", "\"criterion_id\":\"functional_correctness\""),
                valid.replace("\"score\":90", "\"score\":\"high\""),
                valid.replace("\"score\":90", "\"score\":90.5"),
                valid.replace("\"score\":90", "\"score\":101"),
                valid.replace("\"score\":90,", ""),
                valid.replace("\"Improve the naming.\"", "\"  \""),
                valid.replace("\"Improve the naming.\"", "null"),
                valid.replace("\"summary\":\"Improve the edge case handling.\"", "\"summary\":\"\""),
                "not json at all", "", "[]");
    }

    private GradingInferencePort.Completed read(String body) {
        return reader.read(request, request.inferenceId(), request.payloadHash(), body);
    }

    private static Stream<String> invalidOutputs() {
        String valid = GradingPromptFixtures.OUTPUT;
        return Stream.of(null, "", " ", "null", "[]", "42", "\"PRIVATE_MODEL_TEXT\"", "{}",
                "```json\n" + valid + "\n```", "Explanation: " + valid, valid + " {}", valid + " PRIVATE_SUFFIX",
                valid.replace("\"summary\":", "\"grade\":100,\"summary\":"),
                valid.replace("\"score\":90", "\"score\":90,\"weight\":30"),
                valid.replace("\"score\":90", "\"score\":90,\"score\":10"),
                valid.replace("\"summary\":", "\"summary\":\"PRIVATE_DUPLICATE\",\"summary\":"),
                valid.replace("\"criterion_id\"", "\"criterionId\""),
                valid.replace("\"score\":90", "\"score\":\"90\""),
                valid.replace("\"score\":90", "\"score\":90.0"),
                valid.replace("\"score\":90", "\"score\":9e1"),
                valid.replace("\"score\":90", "\"score\":90.5"),
                valid.replace("\"score\":90", "\"score\":null"),
                valid.replace("\"score\":90", "\"score\":true"),
                valid.replace("\"score\":90", "\"score\":101"),
                valid.replace("\"score\":90", "\"score\":-1"),
                valid.replace("\"score\":90", "\"score\":99999999999999999999999999"),
                valid.replace("\"code_quality\"", "\"functional_correctness\""),
                valid.replace("\"code_quality\"", "\"unknown_criterion\""),
                valid.replace("\"Improve the naming.\"", "\" \""),
                valid.replace("\"Improve the naming.\"", "null"),
                valid.replace("\"Improve the edge case handling.\"", "[]"),
                valid.replace("\"criteria\":[", "\"criteria\":[null,"),
                valid.replace("\"criteria\":[", "\"criteria\":{\"items\":["),
                valid.replace("\"feedback\":\"Improve the naming.\"", "\"feedback\":\"PRIVATE_MODEL_TEXT\",\"extra\":true"),
                valid.replace("\"score\":90", "\"score\":90,\"\\u0073core\":10"),
                valid.replace("\"criteria\":", "\"criteria\":[],\"criteria\":"),
                valid.replace("\"Improve the naming.\"", "\"\\ud800\""),
                valid.replace("\"Improve the naming.\"", "[\"feedback\"]"),
                valid.replace("\"Improve the edge case handling.\"", "null"),
                valid.replace("\"Improve the edge case handling.\"", "123"),
                valid.replace("\"Improve the edge case handling.\"", "\" \""),
                valid.replace("\"summary\":", "\"inference_id\":\"PRIVATE_ID\",\"summary\":"),
                valid.replace("\"criterion_id\":\"code_quality\"", "\"criterion_id\":null"),
                valid.replace("\"criterion_id\":\"code_quality\"", "\"criterion_id\":[]"),
                valid.replace("\"criterion_id\":\"code_quality\"", "\"criterion_id\":\" \""),
                valid + " // PRIVATE_TRAILING_COMMENT");
    }
}
