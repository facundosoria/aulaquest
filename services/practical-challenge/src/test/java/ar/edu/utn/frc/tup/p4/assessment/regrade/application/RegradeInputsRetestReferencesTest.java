package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The references a retest of a bug-fixing attempt is graded with: the template the attempt started from, the tests
 * the challenge has now and the ready baseline of that pair; and the tests those references name.
 */
class RegradeInputsRetestReferencesTest {

    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final java.util.Set<ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck> CHECKS =
            java.util.Set.of(ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck.NAMING);

    private final InstructorTestFilesProvider instructorTests = mock(InstructorTestFilesProvider.class);
    private final AttemptTemplateBindingService bindings = mock(AttemptTemplateBindingService.class);
    private final BugFixGrading bugFixGrading = mock(BugFixGrading.class);
    private final RegradeInputs inputs = new RegradeInputs(mock(WorkspaceSolutionSnapshotProvider.class),
            instructorTests, mock(EvaluationRubricService.class), mock(EngineCorrectionJpaRepository.class), bindings,
            bugFixGrading);

    @Test
    void theReferencesAreTheTemplateOfTheAttemptTheCurrentTestsAndTheirReadyBaseline() {
        AttemptEntity attempt = attempt("java-bug-fixing-v1");
        String baseline = UUID.randomUUID().toString();
        when(bindings.templateVersion(attempt)).thenReturn(TEMPLATE);
        when(bugFixGrading.pinBaseline(attempt.getPracticalChallenge(), TEMPLATE, TESTS)).thenReturn(baseline);

        when(bindings.typeRuleVersion(attempt)).thenReturn(BugFixGrading.NO_REGRESSION_RULE_VERSION);

        assertThat(inputs.retestReferences(attempt)).isEqualTo(new BugFixEvaluationReferences(TEMPLATE, TESTS, baseline,
                BugFixGrading.NO_REGRESSION_RULE_VERSION));
    }

    @Test
    void aBaselineThatIsNotReadyForTheNewTestsStopsTheRetest() {
        AttemptEntity attempt = attempt("java-bug-fixing-v1");
        when(bindings.templateVersion(attempt)).thenReturn(TEMPLATE);
        when(bugFixGrading.pinBaseline(attempt.getPracticalChallenge(), TEMPLATE, TESTS)).thenThrow(
                new BugFixBaselineException(org.springframework.http.HttpStatus.CONFLICT,
                        ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                        "not ready"));

        assertThatThrownBy(() -> inputs.retestReferences(attempt)).isInstanceOf(BugFixBaselineException.class);
    }

    @Test
    void theRefactoringReferencesAreTheStarterOfTheAttemptTheCurrentTestsAndTheirReadyBaseline() {
        RefactoringGrading refactoring = mock(RefactoringGrading.class);
        inputs.setRefactoringGrading(refactoring);
        AttemptEntity attempt = attempt("java-refactoring-v1");
        String baseline = UUID.randomUUID().toString();
        when(bindings.templateVersion(attempt)).thenReturn(TEMPLATE);
        when(bindings.refactoringSourceHash(attempt)).thenReturn("s".repeat(64));
        when(refactoring.pinBaseline(attempt.getPracticalChallenge(), TEMPLATE, TESTS, CHECKS)).thenReturn(baseline);

        assertThat(inputs.retestRefactoringReferences(attempt, CHECKS))
                .isEqualTo(new RefactoringEvaluationReferences(TEMPLATE, TESTS, baseline));
        verify(refactoring).baselineForAttempt(baseline, attempt.getPracticalChallenge(), TEMPLATE, TESTS,
                "s".repeat(64));
    }

    @Test
    void aRefactoringBaselineThatDoesNotMatchTheStarterStopsTheRetest() {
        RefactoringGrading refactoring = mock(RefactoringGrading.class);
        inputs.setRefactoringGrading(refactoring);
        AttemptEntity attempt = attempt("java-refactoring-v1");
        String baseline = UUID.randomUUID().toString();
        when(bindings.templateVersion(attempt)).thenReturn(TEMPLATE);
        when(refactoring.pinBaseline(attempt.getPracticalChallenge(), TEMPLATE, TESTS, CHECKS)).thenReturn(baseline);
        when(refactoring.baselineForAttempt(baseline, attempt.getPracticalChallenge(), TEMPLATE, TESTS, null))
                .thenThrow(new RefactoringBaselineException(org.springframework.http.HttpStatus.CONFLICT,
                        ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                        "no match"));

        assertThatThrownBy(() -> inputs.retestRefactoringReferences(attempt, CHECKS))
                .isInstanceOf(RefactoringBaselineException.class);
    }

    @Test
    void withoutTheRefactoringModuleOrForAnotherKindThereAreNoRefactoringReferences() {
        assertThat(inputs.retestRefactoringReferences(attempt("java-refactoring-v1"), CHECKS)).isNull();
        inputs.setRefactoringGrading(mock(RefactoringGrading.class));
        assertThat(inputs.retestRefactoringReferences(attempt("java-algorithms-v1"), CHECKS)).isNull();
    }

    @Test
    void theRefactoringTestsAreTheOnesOfTheReferences() {
        AttemptEntity attempt = attempt("java-refactoring-v1");
        List<FileContent> tests = List.of(FileContent.builder().path("T.java").content("class T {}").build());
        when(instructorTests.fetchPinnedTestFiles("challenge-1", TEMPLATE, TESTS)).thenReturn(tests);

        assertThat(inputs.testsFor(attempt, new RefactoringEvaluationReferences(TEMPLATE, TESTS,
                UUID.randomUUID().toString()))).isSameAs(tests);
    }

    @Test
    void anotherKindOfChallengeHasNoReferences() {
        assertThat(inputs.retestReferences(attempt("java-algorithms-v1"))).isNull();
    }

    @Test
    void theTestsAreTheOnesOfTheReferencesAndAChallengeWithoutTestsFailsClosed() {
        AttemptEntity attempt = attempt("java-bug-fixing-v1");
        BugFixEvaluationReferences references = new BugFixEvaluationReferences(TEMPLATE, TESTS,
                UUID.randomUUID().toString());
        List<FileContent> tests = List.of(FileContent.builder().path("T.java").content("class T {}").build());
        when(instructorTests.fetchPinnedTestFiles("challenge-1", TEMPLATE, TESTS)).thenReturn(tests);

        assertThat(inputs.testsFor(attempt, references)).isSameAs(tests);

        when(instructorTests.fetchPinnedTestFiles("challenge-1", TEMPLATE, TESTS)).thenReturn(List.of());
        assertThatThrownBy(() -> inputs.testsFor(attempt, references)).isInstanceOf(EngineInputNotFoundException.class);
    }

    private static AttemptEntity attempt(String challengeTypeId) {
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getId()).thenReturn(challengeTypeId);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn("challenge-1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(challenge.getTestsVersionCommitSha()).thenReturn(TESTS);
        return AttemptEntity.builder().id("attempt-1").practicalChallenge(challenge).build();
    }
}
