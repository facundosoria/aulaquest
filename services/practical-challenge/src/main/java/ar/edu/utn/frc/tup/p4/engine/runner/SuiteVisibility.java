package ar.edu.utn.frc.tup.p4.engine.runner;

/**
 * What the student may see of a suite (HU-8.4). The sandbox declares it in the
 * grading manifest and answers it back, and never filters: the projection of a
 * correction belongs to this service, which is the one that knows who is
 * reading it.
 */
public enum SuiteVisibility {

    /**
     * Status, name and tags of every test. The contract default.
     */
    TESTS,

    /**
     * The state of the suite and its score; the tests stay hidden.
     */
    STATUS,

    /**
     * Only the score; the tests and the state of the suite stay hidden.
     */
    SCORE;

    /**
     * Resolves the value the sandbox answered.
     * @param answered the {@code visibility} of the suite, may be null
     * @return the answered visibility; a missing one is {@link #TESTS}, which
     *         is the contract default, and a value this version does not know
     *         is {@link #SCORE}, the most restrictive one, so a contract this
     *         build lags behind cannot leak what it was told to hide
     */
    public static SuiteVisibility fromAnswered(String answered) {
        if (answered == null || answered.isBlank()) {
            return TESTS;
        }
        String normalized = answered.trim();
        for (SuiteVisibility visibility : values()) {
            if (visibility.name().equalsIgnoreCase(normalized)) {
                return visibility;
            }
        }
        return SCORE;
    }

    /**
     * Whether this visibility hides the individual tests of its suite.
     * @return {@code true} for everything but the contract default
     */
    public boolean hidesIndividualTests() {
        return this != TESTS;
    }
}
