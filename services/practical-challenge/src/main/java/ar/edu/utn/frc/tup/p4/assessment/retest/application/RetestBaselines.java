package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

/**
 * Asks for the baseline that grades the new tests of a bug-fixing or refactoring challenge, so an attempt that was
 * skipped because it was missing can be run when the professor asks again.
 *
 * <p>The baseline of these challenges is a run of the original code against its tests, and the platform requests
 * it when the professor saves the template. Asking again is safe: nothing is requested when the last run is for the
 * same commits and did not fail. It never blocks nor fails the request of a batch.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class RetestBaselines {

    /** Requests and tracks the baselines of bug-fixing challenges. */
    private final BugFixBaselineService bugFixBaselines;

    /** Requests and tracks the baselines of refactoring challenges. */
    private final RefactoringBaselineService refactoringBaselines;

    /**
     * Creates the component.
     * @param bugFixBaselineService requests and tracks the bug-fixing baselines
     * @param refactoringBaselineService requests and tracks the refactoring baselines
     */
    public RetestBaselines(BugFixBaselineService bugFixBaselineService,
            RefactoringBaselineService refactoringBaselineService) {
        this.bugFixBaselines = bugFixBaselineService;
        this.refactoringBaselines = refactoringBaselineService;
    }

    /**
     * Requests the baseline of the current commits of a challenge that owns one, if it is not already requested.
     * @param challenge the challenge
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void requestIfNeeded(PracticalChallengeEntity challenge) {
        try {
            if (BugFixGrading.isBugFixing(challenge)) {
                bugFixBaselines.requestFor(challenge.getId());
            } else if (RefactoringGrading.isRefactoring(challenge)) {
                refactoringBaselines.requestFor(challenge.getId());
            }
        } catch (RuntimeException failure) {
            log.warn("The baseline of challenge {} could not be requested: {}", challenge.getId(),
                    failure.getClass().getSimpleName());
        }
    }
}
