package ar.edu.utn.frc.tup.p4.progress;

import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;

/** Cohort-effective Courses parameters for the progress and grade fixtures. */
public final class ProgressParametersFixtures {

    private ProgressParametersFixtures() {
    }

    /**
     * Builds an effective cohort snapshot with the given PAR-13 ceiling.
     *
     * @param maxRetries retry ceiling of the cohort
     * @return validated cohort-effective snapshot with revision zero
     */
    public static CourseParameters cohort(int maxRetries) {
        CourseParameters global = CourseParametersFixtures.global(maxRetries);
        return new CourseParameters(global.xpByDifficulty(), global.personalizedXpByComplexity(),
                global.qualityVariationPercent(), global.aiBonusPenaltyPercent(), global.maxRetries(),
                global.coinsByRequirement(), global.versions(), 0L, null, null);
    }
}
