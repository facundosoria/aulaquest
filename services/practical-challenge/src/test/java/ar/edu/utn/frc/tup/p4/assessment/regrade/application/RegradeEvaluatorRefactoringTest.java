package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.completion.EvaluationCompletionService;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegradeEvaluatorRefactoringTest {

    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final String BASELINE = "00000000-0000-0000-0000-000000000001";

    @Mock
    private EngineService engine;
    @Mock
    private EvaluationCompletionService completion;
    @Mock
    private BugFixGrading bugFixGrading;
    @Mock
    private AttemptRegradeRepository regrades;
    @Mock
    private RefactoringGrading refactoringGrading;

    @Test
    void appliesThePinnedReferencesWithoutCreatingNewEvidence() {
        RegradeEvaluator evaluator = new RegradeEvaluator(engine, completion, bugFixGrading, regrades,
                Clock.systemUTC());
        evaluator.setRefactoringGrading(refactoringGrading);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
        EvaluationProfile profile = EvaluationProfile.builder().id("profile-1").version(1).build();
        EngineResult completed = EngineResult.builder().status(EngineResultStatus.COMPLETED)
                .quality(BigDecimal.valueOf(80)).feedback(List.of()).feedbackItems(List.of()).build();
        when(completion.complete(any(), any(), eq(profile), any(), eq(1))).thenReturn(completed);
        when(bugFixGrading.apply(eq(challenge), any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(refactoringGrading.apply(eq(challenge), any())).thenAnswer(invocation -> invocation.getArgument(1));

        evaluator.evaluate(List.of(), profile, RunnerResult.of(null, List.of()), 1, challenge, null,
                new RefactoringEvaluationReferences(TEMPLATE, TESTS, BASELINE));

        ArgumentCaptor<EngineResult> captured = ArgumentCaptor.forClass(EngineResult.class);
        verify(bugFixGrading).apply(eq(challenge), captured.capture(), any());
        assertThat(captured.getValue().getEvaluatedTemplateCommitSha()).isEqualTo(TEMPLATE);
        assertThat(captured.getValue().getEvaluatedTestsCommitSha()).isEqualTo(TESTS);
        assertThat(captured.getValue().getEvaluatedRefactoringBaselineId()).isEqualTo(BASELINE);
        verify(refactoringGrading).apply(eq(challenge), any());
    }
}
