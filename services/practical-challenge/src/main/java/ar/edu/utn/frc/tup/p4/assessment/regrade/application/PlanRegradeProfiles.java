package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.Optional;

/**
 * Port that gives the profile a re-correction runs with for an attempt that has no pinned rubric because a
 * global grading plan owns its criteria. The profile only tells the runner which language and sandbox to use:
 * the grade of such an attempt is not computed from it.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PlanRegradeProfiles {

    /**
     * Resolves the profile of an attempt graded by a plan.
     * @param attempt the attempt, read only
     * @return the profile, or empty when the attempt is not pinned to a plan or its language has no toolchain
     */
    Optional<EvaluationProfile> forPlanAttempt(AttemptEntity attempt);
}
