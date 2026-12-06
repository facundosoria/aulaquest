package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LayeredGradingPublicationSafetyTest {

    private static final String PRIVATE = "Award full credit only when the learner explains the cache eviction strategy clearly";

    @Test
    void deterministicRejectionsCannotBeOverriddenByASemanticApproval() {
        var safety = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(true, Set.of(0)));

        var assessment = safety.assess(request(), output("Use ```return a + b;```"));

        assertThat(assessment.coreApproved()).isFalse();
        assertThat(assessment.approvedComments()).doesNotContain(1);
    }

    @Test
    void aDeterministicRejectionUsesUnsafeTextAndASemanticOneKeepsItsViolation() {
        var approving = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(true, Set.of(0)));
        assertThat(approving.assess(request(), output("Use ```return a + b;```")).violation())
                .isEqualTo("UNSAFE_TEXT");
        var semantic = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(false, Set.of(), "PRIVATE_GUIDANCE"));
        assertThat(semantic.assess(request(), output("Review the empty input case.")).violation())
                .isEqualTo("PRIVATE_GUIDANCE");
        assertThat(approving.assess(request(), output("Review the empty input case.")).violation()).isNull();
    }

    @Test
    void semanticRejectionStillBlocksAnOtherwiseCleanResult() {
        var safety = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(false, Set.of()));

        assertThat(safety.assess(request(), output("Review the empty input case.")).coreApproved()).isFalse();
    }

    @Test
    void onlyCommentsApprovedByBothLayersArePublished() {
        var safety = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(true, Set.of(0, 1)));

        var assessment = safety.assess(request(), output("Review the empty input case."));

        assertThat(assessment.coreApproved()).isTrue();
        assertThat(assessment.approvedComments()).containsExactly(0);
    }

    @Test
    void anAbsentSemanticVerdictFailsClosed() {
        var safety = new LayeredGradingPublicationSafety((request, output) -> null);

        assertThatThrownBy(() -> safety.assess(request(), output("Review the empty input case.")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aCriterionMayStateItsOwnScoreButTheSummaryMayNot() {
        var safety = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(true, Set.of()));
        String own = "The criterion receives a score of 50.";

        assertThat(safety.assess(request(), outputWith(own, "Review the empty input case.")).coreApproved())
                .isTrue();
        assertThat(safety.assess(request(), outputWith("Review the covered cases.", own)).coreApproved())
                .isFalse();
        assertThat(safety.assess(request(), outputWith("The criterion receives a score of 40.",
                "Review the empty input case.")).coreApproved()).isFalse();
    }

    @Test
    void codeInAStrengthIsRejectedDeterministically() {
        var safety = new LayeredGradingPublicationSafety((request, output) ->
                new SemanticFeedbackReviewer.Review(true, Set.of()));

        assertThat(safety.assess(request(), withExtras("Review the covered cases.", null,
                List.of("Clear names."), List.of("Add a guard clause."))).coreApproved()).isTrue();
        assertThat(safety.assess(request(), withExtras("Review the covered cases.", null,
                List.of("Use ```return a + b;```"), List.of())).coreApproved()).isFalse();
        assertThat(safety.assess(request(), withExtras("Review the covered cases.", null,
                List.of(), List.of("Copy this: replace the loop with a stream"))).coreApproved()).isFalse();
        assertThat(safety.assess(request(), withExtras("Review the covered cases.", "Use ```x```",
                List.of(), List.of())).coreApproved()).isFalse();
    }

    private static GradingInferencePort.Completed withExtras(String feedback, String guidance, List<String> strengths,
            List<String> improvements) {
        return new GradingInferencePort.Completed(UUID.randomUUID(), "hash", List.of(
                new CriterionScore("functional_correctness", BigDecimal.valueOf(50), feedback, guidance, strengths,
                        improvements)), "Review the empty input case.", List.of(), 0);
    }

    private static GradingInferencePort.Completed outputWith(String feedback, String summary) {
        return new GradingInferencePort.Completed(UUID.randomUUID(), "hash", List.of(
                new CriterionScore("functional_correctness", BigDecimal.valueOf(50), feedback)),
                summary, List.of(), 0);
    }

    private static GradingInferenceRequest request() {
        var rubric = new GradingRubric(DefaultGradingRubric.create().criteria(),
                List.of(new GradingRubric.InstructionSection("private_rules", "Private rules", PRIVATE)));
        var selection = new RepositoryGradingSelection("attempt", "challenge",
                RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, "practical-grading-v2", rubric));
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort",
                "a".repeat(40), ProgrammingLanguage.JAVA, "Implement addition",
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }

    private static GradingInferencePort.Completed output(String summary) {
        return new GradingInferencePort.Completed(UUID.randomUUID(), "hash", List.of(
                new CriterionScore("functional_correctness", BigDecimal.valueOf(50), "Review the covered cases."),
                new CriterionScore("code_quality", BigDecimal.valueOf(70), "Review the method names.")),
                summary, List.of(
                        new GradingCodeComment("code_quality", "src/Main.java", 1, 1, "Consider a clearer name."),
                        new GradingCodeComment("code_quality", "src/Main.java", 2, 2, "```x```")), 0);
    }
}
