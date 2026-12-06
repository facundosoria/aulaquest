package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingInferenceSnapshotCodecTest {

    private final GradingInferenceSnapshotCodec codec = new GradingInferenceSnapshotCodec();

    @Test
    void fullInputRoundtripPreservesExactPrivateContentSourcesAndFingerprint() {
        var input = GradingPromptFixtures.request();
        var restored = codec.decode(codec.encode(input));

        assertThat(restored).isEqualTo(input);
        assertThat(restored.payloadHash()).isEqualTo(input.payloadHash());
        assertThat(restored.submission().files().getFirst().getContent()).isEqualTo(GradingPromptFixtures.SOURCE);
        assertThat(restored.selection().rubric().rubric().instructionSections().getFirst().content()).contains("PRIVATE_TEACHER_TEXT");
    }

    @Test
    void refactoringEvidenceRoundtripIsPreservedAndHashed() {
        String evidence = "{\"behavior\":{\"preserved\":true},\"maintainability\":{\"improved\":true}}";
        var input = GradingPromptFixtures.request(GradingPromptRenderer.REFACTORING_TEMPLATE,
                ProgrammingLanguage.JAVA, evidence);

        var restored = codec.decode(codec.encode(input));

        assertThat(restored.refactoringEvidence()).isEqualTo(evidence);
        assertThat(restored.payloadHash()).isEqualTo(input.payloadHash());
        assertThat(restored).isEqualTo(input);
    }

    @Test
    void malformedUnsupportedOrExtendedStorageNeverLeaksPrivateInputInTheFailure() {
        String original = codec.encode(GradingPromptFixtures.request());
        for (String invalid : List.of("null", "{}", "PRIVATE_INVALID_JSON", original + " {}",
                original.replace("\"formatVersion\":1", "\"formatVersion\":2"),
                original.replace("\"formatVersion\":1", "\"formatVersion\":1,\"formatVersion\":1"),
                original.replace("\"formatVersion\":1", "\"formatVersion\":1,\"unknown\":true"))) {
            assertThatThrownBy(() -> codec.decode(invalid)).isInstanceOf(IllegalStateException.class)
                    .hasMessage("The retained grading inference input is invalid").hasNoCause();
        }
    }

    @Test
    void privateCompletedOutcomeRoundtripAndFailureAreSanitized() {
        var request = GradingPromptFixtures.request();
        var completed = new GradingInferencePort.Completed(request.inferenceId(), request.payloadHash(),
                List.of(new CriterionScore("functional_correctness", BigDecimal.valueOf(50), "Private model output")), "Summary");

        assertThat(codec.decodeOutcome(codec.encodeOutcome(completed))).isEqualTo(completed);
        assertThatThrownBy(() -> codec.decodeOutcome("PRIVATE_INVALID_OUTPUT")).isInstanceOf(IllegalStateException.class)
                .hasMessage("The retained grading inference outcome is invalid").hasNoCause();
    }
}
