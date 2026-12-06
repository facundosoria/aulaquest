package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;

import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Asking for the baseline of the new tests: only for a challenge that owns one, with the service of its kind, and
 * never at the cost of the request.
 */
class RetestBaselinesTest {

    private final BugFixBaselineService bugFix = mock(BugFixBaselineService.class);
    private final RefactoringBaselineService refactoring = mock(RefactoringBaselineService.class);
    private final RetestBaselines baselines = new RetestBaselines(bugFix, refactoring);

    @Test
    void aBugFixingChallengeGetsItsBaselineRequested() {
        baselines.requestIfNeeded(challenge("java-bug-fixing-v1"));

        verify(bugFix).requestFor("challenge-1");
        verify(refactoring, never()).requestFor(any());
    }

    @Test
    void aRefactoringChallengeGetsItsBaselineRequested() {
        baselines.requestIfNeeded(challenge("java-refactoring-v1"));

        verify(refactoring).requestFor("challenge-1");
        verify(bugFix, never()).requestFor(any());
    }

    @Test
    void anotherKindOfChallengeRequestsNothing() {
        baselines.requestIfNeeded(challenge("java-algorithms-v1"));

        verify(bugFix, never()).requestFor(any());
        verify(refactoring, never()).requestFor(any());
    }

    @Test
    void aFailureToRequestItNeverBreaksTheRequestOfTheBatch() {
        doThrow(new IllegalStateException("down")).when(bugFix).requestFor("challenge-1");
        doThrow(new IllegalStateException("down")).when(refactoring).requestFor("challenge-1");

        baselines.requestIfNeeded(challenge("java-bug-fixing-v1"));
        baselines.requestIfNeeded(challenge("java-refactoring-v1"));

        verify(bugFix).requestFor("challenge-1");
        verify(refactoring).requestFor("challenge-1");
    }

    private static PracticalChallengeEntity challenge(String typeId) {
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getId()).thenReturn(typeId);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn("challenge-1");
        when(challenge.getChallengeType()).thenReturn(type);
        return challenge;
    }
}
