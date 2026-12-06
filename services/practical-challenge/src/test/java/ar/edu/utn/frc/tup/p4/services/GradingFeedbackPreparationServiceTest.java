package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingPublicationRejectedException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.GradingReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.SemanticReviewFailedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPublicationSafetyPort;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GradingFeedbackPreparationServiceTest {
    private final ObjectProvider<GradingPublicationSafetyPort> provider = mock(ObjectProvider.class);
    private final GradingPublicationSafetyPort policy = mock(GradingPublicationSafetyPort.class);
    private final LlmGradingInferenceStore.Snapshot snapshot = mock(LlmGradingInferenceStore.Snapshot.class,
            RETURNS_DEEP_STUBS);
    private final GradingFeedbackPreparationService service = new GradingFeedbackPreparationService(provider);

    @BeforeEach
    void setUp() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(provider.getIfAvailable()).thenReturn(policy);
        when(snapshot.completed().comments()).thenReturn(List.of(mock(
                ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment.class)));
    }

    @Test
    void aVerdictThatRefusesTheCoreOutputIsDefinitive() {
        when(policy.assess(any(), any(), anyInt())).thenReturn(new GradingPublicationSafetyPort.Assessment(false, Set.of()));

        assertThatThrownBy(() -> service.prepare(snapshot)).isInstanceOf(GradingPublicationRejectedException.class)
                .hasMessage("Grading output has not passed publication safety review");
    }

    @Test
    void aRejectionKeepsTheViolationTheReviewNamed() {
        when(policy.assess(any(), any(), anyInt()))
                .thenReturn(new GradingPublicationSafetyPort.Assessment(false, Set.of(), "SOLUTION"));

        assertThatThrownBy(() -> service.prepare(snapshot)).isInstanceOf(GradingPublicationRejectedException.class)
                .extracting(failure -> ((GradingPublicationRejectedException) failure).getViolation())
                .isEqualTo("SOLUTION");
    }

    @Test
    void anApprovedCommentOutsideTheOutputIsDefinitive() {
        when(policy.assess(any(), any(), anyInt())).thenReturn(new GradingPublicationSafetyPort.Assessment(true, Set.of(1)));

        assertThatThrownBy(() -> service.prepare(snapshot)).isInstanceOf(GradingPublicationRejectedException.class);
    }

    @Test
    void anUnavailableOrFailingReviewIsTransient() {
        when(policy.assess(any(), any(), anyInt())).thenThrow(new IllegalStateException("peer detail"));
        assertTransient("Grading feedback review is unavailable");

        org.mockito.Mockito.doReturn(null).when(policy).assess(any(), any(), anyInt());
        assertTransient("Grading output has not passed publication safety review");

        when(provider.getIfAvailable()).thenReturn(null);
        assertTransient("Grading publication safety review is unavailable");
    }

    @Test
    void aTerminalFailureOfTheReviewOperationIsDefinitiveButNotAVerdict() {
        when(policy.assess(any(), any(), anyInt())).thenThrow(new SemanticReviewFailedException("INVALID_REQUEST"));

        assertThatThrownBy(() -> service.prepare(snapshot)).isInstanceOf(GradingReviewFailedException.class)
                .isNotInstanceOf(GradingPublicationRejectedException.class)
                .isInstanceOf(CodeReviewConflictException.class)
                .hasMessage("Grading feedback review failed terminally: INVALID_REQUEST");
    }

    @Test
    void aV6AnswerKeepsStrengthsAndImprovements() {
        var rubric = new ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric(
                ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric.create().criteria(), List.of());
        var selection = new ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection("attempt", "challenge",
                ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection.Mode.LLM,
                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion(java.util.UUID.randomUUID(), "challenge", 1,
                        "practical-grading-v6", rubric));
        var submission = new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest.Submission("attempt",
                "challenge", "cohort", "a".repeat(40), ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA,
                "Implement addition", List.of(ar.edu.utn.frc.tup.p4.engine.SourceFile.builder().path("src/Main.java")
                        .content("class Main {}").build()));
        var request = new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest(java.util.UUID.randomUUID(),
                selection, submission, new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest
                        .ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
        var completed = new GradingInferencePort.Completed(request.inferenceId(), request.payloadHash(), List.of(
                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore("functional_correctness",
                        java.math.BigDecimal.valueOf(80), "The cases pass.", "A full answer covers every case.",
                        List.of("Covers the main cases."), List.of("Check the empty input.")),
                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore("code_quality",
                        java.math.BigDecimal.valueOf(60), "The names are mixed.")),
                "Good start overall.", List.of(), 0, "PRIVATE_TEACHER_NOTE");
        var real = mock(LlmGradingInferenceStore.Snapshot.class);
        when(real.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(real.request()).thenReturn(request);
        when(real.completed()).thenReturn(completed);
        when(policy.assess(any(), any(), anyInt())).thenReturn(new GradingPublicationSafetyPort.Assessment(true, Set.of()));

        var content = service.prepare(real).content();

        var first = content.criteria().get(0);
        assertThat(first.strengths()).containsExactly("Covers the main cases.");
        assertThat(first.improvements()).containsExactly("Check the empty input.");
        assertThat(first.scoringGuidance()).isEqualTo("A full answer covers every case.");
        assertThat(content.criteria().get(1).strengths()).isNull();
        assertThat(content.criteria().get(1).improvements()).isNull();
        assertThat(new tools.jackson.databind.json.JsonMapper().writeValueAsString(content))
                .doesNotContain("PRIVATE_TEACHER_NOTE", "notes");
    }

    private void assertTransient(String message) {
        assertThatThrownBy(() -> service.prepare(snapshot)).isInstanceOf(CodeReviewConflictException.class)
                .isNotInstanceOf(GradingPublicationRejectedException.class).hasMessage(message);
        assertThat(message).isNotBlank();
    }
}
