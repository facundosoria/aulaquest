package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;

/**
 * Where a boost applies when nobody chose it: every challenge and also exams,
 * which is how Mercado delivered every boost before the professor could
 * choose (boost-challenge-scope D1).
 */
public final class BoostEligibility {

    /** Scope of a boost without a stored one. */
    public static final ChallengeApplicability DEFAULT_SCOPE = ChallengeApplicability.ALL;

    /** Exam eligibility of a boost without a stored one. */
    public static final boolean DEFAULT_USABLE_IN_EXAMS = true;

    private BoostEligibility() {
    }

    /**
     * Resolves the scope of a boost.
     *
     * @param scope stored or requested scope, maybe {@code null}
     * @return the scope, or {@link #DEFAULT_SCOPE} when absent
     */
    public static ChallengeApplicability scopeOrDefault(ChallengeApplicability scope) {
        return scope != null ? scope : DEFAULT_SCOPE;
    }

    /**
     * Resolves whether a boost also applies to exams.
     *
     * @param usableInExams stored or requested flag, maybe {@code null}
     * @return the flag, or {@link #DEFAULT_USABLE_IN_EXAMS} when absent
     */
    public static boolean usableInExamsOrDefault(Boolean usableInExams) {
        return usableInExams != null ? usableInExams : DEFAULT_USABLE_IN_EXAMS;
    }
}
