package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringTestFilesResolver;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegradeInputsRefactoringTest {

    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    @Mock
    private WorkspaceSolutionSnapshotProvider snapshots;
    @Mock
    private InstructorTestFilesProvider instructorTests;
    @Mock
    private EvaluationRubricService rubrics;
    @Mock
    private EngineCorrectionJpaRepository corrections;
    @Mock
    private AttemptTemplateBindingService templateBindings;
    @Mock
    private BugFixGrading bugFixGrading;
    @Mock
    private ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading refactoringGrading;
    @Mock
    private RefactoringTestFilesResolver refactoringTestFiles;

    @Test
    void resolvesThePinnedTestsCommitFromTheBinding() {
        RegradeInputs inputs = new RegradeInputs(snapshots, instructorTests, rubrics, corrections, templateBindings,
                bugFixGrading);
        inputs.setRefactoringGrading(refactoringGrading);
        UUID baselineId = UUID.randomUUID();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(challenge()).build();
        when(templateBindings.templateVersion(attempt)).thenReturn(TEMPLATE);
        when(templateBindings.refactoringTestsCommitSha(attempt)).thenReturn(TESTS);
        when(templateBindings.refactoringBaselineId(attempt)).thenReturn(baselineId);
        when(refactoringGrading.baselineForAttempt(baselineId.toString(), attempt.getPracticalChallenge(),
                TEMPLATE, TESTS, null)).thenReturn(ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity
                        .pending("challenge-1", TEMPLATE, TESTS, java.time.Instant.now()));

        var references = inputs.refactoringReferences(attempt);

        assertThat(references.templateSha()).isEqualTo(TEMPLATE);
        assertThat(references.testsSha()).isEqualTo(TESTS);
        assertThat(references.baselineId()).isEqualTo(baselineId.toString());
    }

    @Test
    void readsThePinnedTestsThroughTheRefactoringResolver() {
        RegradeInputs inputs = new RegradeInputs(snapshots, instructorTests, rubrics, corrections, templateBindings,
                bugFixGrading);
        inputs.setRefactoringTestFiles(refactoringTestFiles);
        PracticalChallengeEntity challenge = challenge();
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(challenge).build();
        RefactoringEvaluationReferences references = new RefactoringEvaluationReferences(TEMPLATE, TESTS, "baseline-1");
        FileContent test = FileContent.builder().path("tests/hidden/T.js").content("test").build();
        when(refactoringTestFiles.pinnedTests(challenge, TEMPLATE, TESTS)).thenReturn(List.of(test));

        assertThat(inputs.testsFor(attempt, references)).containsExactly(test);
        verify(refactoringTestFiles).pinnedTests(challenge, TEMPLATE, TESTS);
    }

    private static PracticalChallengeEntity challenge() {
        return PracticalChallengeEntity.builder().id("challenge-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
    }
}
