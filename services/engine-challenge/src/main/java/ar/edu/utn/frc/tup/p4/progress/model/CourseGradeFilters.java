package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Optional scope a course grade request restricts itself to.
 *
 * <p>The engine does not store which challenges belong to a cohort, nor its roster: the roadmap
 * that places challenges in a course lives in Roadmap and the enrollment lives in Courses. Until
 * both arrive through a contract, the caller may hand the engine the slice it is rendering, and
 * the engine answers for exactly that slice.
 *
 * @param studentIds students to answer for, empty to use the students with attempts in the course
 * @param challengeIds challenges to consider, empty to use the challenges attempted in the course
 * @param mandatoryChallengeIds challenges the course marks as mandatory, empty when unreported
 * @param rule aggregation rule requested by the caller, or {@code null} for the configured default
 * @param approvalThreshold course threshold requested by the caller, or {@code null} for the default
 * @param rosterPage zero-based page of the inferred roster; ignored when {@code studentIds} is given
 * @param rosterSize students per page of the inferred roster, at most {@link #MAX_ROSTER_PAGE_SIZE}
 * @param enrolledCount students enrolled in the course as the caller knows them, or {@code null};
 *     only the summary reads it, as the denominator of the students it has not seen
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseGradeFilters(
        List<UUID> studentIds,
        List<UUID> challengeIds,
        List<UUID> mandatoryChallengeIds,
        CourseGradeRule rule,
        Integer approvalThreshold,
        int rosterPage,
        int rosterSize,
        Integer enrolledCount) {

    /** Largest roster page; a bigger course is read page by page (06-H8). */
    public static final int MAX_ROSTER_PAGE_SIZE = 200;

    /**
     * Creates filters without an enrolled denominator.
     *
     * @param students students to answer for
     * @param challenges challenges to consider
     * @param mandatory mandatory challenges reported by the caller
     * @param requestedRule requested aggregation rule, or {@code null}
     * @param threshold requested course threshold, or {@code null}
     * @param page zero-based page of the inferred roster
     * @param size students per page of the inferred roster
     */
    public CourseGradeFilters(
            List<UUID> students,
            List<UUID> challenges,
            List<UUID> mandatory,
            CourseGradeRule requestedRule,
            Integer threshold,
            int page,
            int size) {
        this(students, challenges, mandatory, requestedRule, threshold, page, size, null);
    }

    /**
     * Creates filters, dropping repeated identifiers and replacing absent lists.
     *
     * @param studentIds students to answer for, or {@code null}
     * @param challengeIds challenges to consider, or {@code null}
     * @param mandatoryChallengeIds mandatory challenges reported by the caller, or {@code null}
     * @param rule requested aggregation rule, or {@code null}
     * @param approvalThreshold requested course threshold, or {@code null}
     * @return the normalized filters
     */
    public static CourseGradeFilters of(
            List<UUID> studentIds,
            List<UUID> challengeIds,
            List<UUID> mandatoryChallengeIds,
            CourseGradeRule rule,
            Integer approvalThreshold) {
        return new CourseGradeFilters(distinct(studentIds), distinct(challengeIds), distinct(mandatoryChallengeIds),
                rule, approvalThreshold, 0, MAX_ROSTER_PAGE_SIZE);
    }

    /**
     * Returns the same filters reading another page of the inferred roster.
     *
     * @param page zero-based roster page
     * @param size students per page
     * @return the filters for that roster page
     */
    public CourseGradeFilters withRosterPage(int page, int size) {
        return new CourseGradeFilters(studentIds, challengeIds, mandatoryChallengeIds, rule, approvalThreshold,
                page, size, enrolledCount);
    }

    /**
     * Returns the same filters with the number of students enrolled in the course.
     *
     * @param enrolled students enrolled as the caller knows them, or {@code null} for none
     * @return the filters with that denominator
     */
    public CourseGradeFilters withEnrolledCount(Integer enrolled) {
        return new CourseGradeFilters(studentIds, challengeIds, mandatoryChallengeIds, rule, approvalThreshold,
                rosterPage, rosterSize, enrolled);
    }

    /**
     * Returns the same filters for an explicit set of students.
     *
     * @param students students to answer for; empty falls back to the inferred roster
     * @return the filters for those students
     */
    public CourseGradeFilters withStudentIds(List<UUID> students) {
        return new CourseGradeFilters(distinct(students), challengeIds, mandatoryChallengeIds, rule, approvalThreshold,
                0, rosterSize, enrolledCount);
    }

    /**
     * Creates filters without scope and without overrides.
     *
     * @return filters that consider every attempt of the course
     */
    public static CourseGradeFilters empty() {
        return of(null, null, null, null, null);
    }

    private static List<UUID> distinct(List<UUID> identifiers) {
        if (identifiers == null) {
            return List.of();
        }
        return identifiers.stream().filter(Objects::nonNull).distinct().toList();
    }
}
