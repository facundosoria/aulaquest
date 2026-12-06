package ar.edu.utn.frc.tup.p4.services.courseCohort;

/**
 * Rule the participants and invitations lists share for their search: a term
 * shorter than {@link #MIN_LENGTH} characters searches nothing, so one or two
 * letters do not match half the cohort.
 */
public final class CohortSearchTerms {

    /** Fewest characters, spaces at the ends left out, a search needs. */
    public static final int MIN_LENGTH = 3;

    private CohortSearchTerms() {
    }

    /**
     * The term to search by, or null when there is nothing to search.
     *
     * @param search term typed by the caller
     * @return the trimmed term, or null when blank or shorter than {@link #MIN_LENGTH}
     */
    public static String searchable(String search) {
        if (search == null) {
            return null;
        }
        String trimmed = search.trim();
        return trimmed.length() < MIN_LENGTH ? null : trimmed;
    }
}
