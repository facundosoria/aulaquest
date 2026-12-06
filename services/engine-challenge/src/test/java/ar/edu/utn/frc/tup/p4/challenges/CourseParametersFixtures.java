package ar.edu.utn.frc.tup.p4.challenges;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import java.util.Map;

/** Global Courses snapshots shared by the challenge authoring and Marketplace fixtures. */
public final class CourseParametersFixtures {

    /** Standard PAR-01 amounts. */
    public static final Map<String, Integer> XP_BY_DIFFICULTY = Map.of("easy", 100, "medium", 250, "hard", 500);
    /** Standard PAR-02 amounts. */
    public static final Map<String, Integer> XP_BY_COMPLEXITY = Map.of("low", 10, "medium", 20, "high", 30);
    /** Standard PAR-03 amounts. */
    public static final Map<String, Integer> COINS_BY_REQUIREMENT = Map.of("mandatory", 100, "optional", 50);
    /** Global revisions of the six consumed parameters. */
    public static final Map<String, Integer> VERSIONS = Map.of(
            CourseParameters.PAR_01, 1, CourseParameters.PAR_02, 1, CourseParameters.PAR_03, 1,
            CourseParameters.PAR_04, 1, CourseParameters.PAR_05, 1, CourseParameters.PAR_13, 1);

    private CourseParametersFixtures() {
    }

    /** Builds a global snapshot with three retries.
     * @return global snapshot */
    public static CourseParameters global() {
        return global(XP_BY_COMPLEXITY, 3);
    }

    /** Builds a global snapshot with a chosen retry ceiling.
     * @param maxRetries PAR-13 ceiling
     * @return global snapshot */
    public static CourseParameters global(int maxRetries) {
        return global(XP_BY_COMPLEXITY, maxRetries);
    }

    /** Builds a global snapshot with chosen PAR-02 amounts and three retries.
     * @param xpByComplexity experience by lowercase complexity key
     * @return global snapshot */
    public static CourseParameters global(Map<String, Integer> xpByComplexity) {
        return global(xpByComplexity, 3);
    }

    /** Builds a global snapshot with chosen PAR-02 amounts and retry ceiling.
     * @param xpByComplexity experience by lowercase complexity key
     * @param maxRetries PAR-13 ceiling
     * @return global snapshot */
    public static CourseParameters global(Map<String, Integer> xpByComplexity, int maxRetries) {
        return new CourseParameters(XP_BY_DIFFICULTY, xpByComplexity, 15, 20, maxRetries,
                COINS_BY_REQUIREMENT, VERSIONS, null, null, null);
    }
}
