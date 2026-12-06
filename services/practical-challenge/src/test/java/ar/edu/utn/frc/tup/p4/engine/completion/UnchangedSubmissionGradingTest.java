package ar.edu.utn.frc.tup.p4.engine.completion;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionChangeService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UnchangedSubmissionGradingTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final BigDecimal PERFECT = new BigDecimal("100.00");

    @Mock
    private AttemptSubmissionChangeService changes;

    private EngineResult completed() {
        return EngineResult.builder().status(EngineResultStatus.COMPLETED).quality(PERFECT).verdict(Verdict.PASSED)
                .feedback(List.of("engine feedback")).feedbackItems(List.of()).build();
    }

    @Test
    void failsACompletedEvaluationWhoseSubmissionEqualsTheStartingTree() {
        when(changes.findUnchanged(ATTEMPT_ID)).thenReturn(Optional.of(Boolean.TRUE));

        EngineResult applied = new UnchangedSubmissionGrading(changes).apply(ATTEMPT_ID, completed());

        assertThat(applied.getQuality()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(applied.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(applied.getTypeGateMet()).isFalse();
        assertThat(applied.getFeedbackItems()).singleElement().satisfies(item -> {
            assertThat(item.messageKey()).isEqualTo(UnchangedSubmissionGrading.NO_CHANGES_KEY);
            assertThat(item.category()).isEqualTo(UnchangedSubmissionGrading.CATEGORY);
            assertThat(item.severity()).isEqualTo(FeedbackSeverity.ERROR);
        });
        assertThat(applied.getFeedback()).hasSize(2).contains("engine feedback");
        assertThat(applied.getFeedbackItems().get(0).code()).isEqualTo("PRACTICAL_FEEDBACK_NO_CHANGES");
    }

    @Test
    void keepsTheEvaluationWhenTheStudentChangedSomething() {
        when(changes.findUnchanged(ATTEMPT_ID)).thenReturn(Optional.of(Boolean.FALSE));
        EngineResult result = completed();

        assertThat(new UnchangedSubmissionGrading(changes).apply(ATTEMPT_ID, result)).isSameAs(result);
    }

    @Test
    void keepsTheEvaluationWhenTheChangeCannotBeProven() {
        when(changes.findUnchanged(ATTEMPT_ID)).thenReturn(Optional.empty());
        EngineResult result = completed();

        assertThat(new UnchangedSubmissionGrading(changes).apply(ATTEMPT_ID, result)).isSameAs(result);
    }

    @Test
    void leavesAnEvaluationThatIsNotCompletedUntouched() {
        EngineResult pending = EngineResult.builder().status(EngineResultStatus.PARTIAL_PENDING).build();
        UnchangedSubmissionGrading rule = new UnchangedSubmissionGrading(changes);

        assertThat(rule.apply(ATTEMPT_ID, pending)).isSameAs(pending);
        assertThat(rule.apply(ATTEMPT_ID, null)).isNull();
        verifyNoInteractions(changes);
    }

    @Test
    void appliesAComparisonMadeEarlierWithoutReadingGitAgain() {
        UnchangedSubmissionGrading rule = new UnchangedSubmissionGrading(changes);
        EngineResult kept = completed();

        EngineResult failed = rule.apply(Optional.of(Boolean.TRUE), completed());

        assertThat(failed.getVerdict()).isEqualTo(Verdict.NOT_PASSED);
        assertThat(failed.getTypeGateMet()).isFalse();
        assertThat(rule.apply(Optional.of(Boolean.FALSE), kept)).isSameAs(kept);
        assertThat(rule.apply(Optional.<Boolean>empty(), kept)).isSameAs(kept);
        verifyNoInteractions(changes);
    }
}
