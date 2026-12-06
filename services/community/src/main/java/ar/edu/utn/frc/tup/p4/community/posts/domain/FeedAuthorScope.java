package ar.edu.utn.frc.tup.p4.community.posts.domain;

/** Which authors the feed lists; it narrows the posts shown, whatever the tab. */
public enum FeedAuthorScope {

    /** Posts of every author; the default. */
    ALL,

    /**
     * Posts by students and student moderators, plus those with no stored author role
     * (published before the role was recorded). Staff posts are left out.
     */
    STUDENTS;

    /** Query value that selects {@link #STUDENTS}. */
    private static final String STUDENTS_PARAM = "students";

    /**
     * Parses the {@code author_scope} query parameter.
     * @param value null (parameter absent) or exactly {@code students}
     * @return {@link #ALL} for null, {@link #STUDENTS} for {@code students}
     * @throws IllegalArgumentException for any other value
     */
    public static FeedAuthorScope fromParam(final String value) {
        if (value == null) {
            return ALL;
        }
        if (STUDENTS_PARAM.equals(value)) {
            return STUDENTS;
        }
        throw new IllegalArgumentException("Unknown author scope: '" + value + "'; expected '" + STUDENTS_PARAM + "'");
    }
}
