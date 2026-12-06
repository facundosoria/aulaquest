package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Optional challenge and student restrictions of the course attempt queue.
 *
 * @param challengeIds challenges to keep, empty for no challenge restriction
 * @param studentIds students to keep, empty for no student restriction
 * @param matchAny true to keep attempts that match either list, false to require both
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseAttemptFilter(Set<UUID> challengeIds, Set<UUID> studentIds, boolean matchAny) {
    /** Wire value that requires every given list to match. */
    private static final String MATCH_ALL = "all";
    /** Wire value that requires any given list to match. */
    private static final String MATCH_ANY = "any";

    /** Filter that restricts nothing. */
    public static final CourseAttemptFilter NONE = new CourseAttemptFilter(Set.of(), Set.of(), false);
    /** Scope code: no restriction. */
    public static final int SCOPE_ALL = 0;
    /** Scope code: only the students apply. */
    public static final int SCOPE_STUDENTS = 1;
    /** Scope code: only the challenges apply. */
    public static final int SCOPE_CHALLENGES = 2;
    /** Scope code: both lists must match. */
    public static final int SCOPE_BOTH = 3;
    /** Scope code: either list may match. */
    public static final int SCOPE_EITHER = 4;

    /**
     * Normalizes the sets: nulls are dropped and the sets become immutable.
     *
     * @param challengeIds challenges to keep
     * @param studentIds students to keep
     * @param matchAny whether either list is enough
     */
    public CourseAttemptFilter {
        challengeIds = challengeIds == null ? Set.of() : copyWithoutNulls(challengeIds);
        studentIds = studentIds == null ? Set.of() : copyWithoutNulls(studentIds);
    }

    /**
     * Builds a filter from the raw request values.
     *
     * @param challengeIds requested challenges, may hold nulls and duplicates
     * @param studentIds requested students, may hold nulls and duplicates
     * @param match wire value of the match mode: all (default) or any
     * @return the normalized filter
     */
    public static CourseAttemptFilter of(Collection<UUID> challengeIds, Collection<UUID> studentIds, String match) {
        boolean any;
        if (match == null || MATCH_ALL.equals(match)) {
            any = false;
        } else if (MATCH_ANY.equals(match)) {
            any = true;
        } else {
            throw ValidationException.notAllowed(
                    "match must be one of all, any", "match", match, List.of(MATCH_ALL, MATCH_ANY));
        }
        return new CourseAttemptFilter(
                challengeIds == null ? Set.of() : new LinkedHashSet<>(challengeIds),
                studentIds == null ? Set.of() : new LinkedHashSet<>(studentIds),
                any);
    }

    /**
     * Tells whether a challenge restriction applies.
     *
     * @return true when at least one challenge was given
     */
    public boolean hasChallenges() {
        return !challengeIds.isEmpty();
    }

    /**
     * Tells whether a student restriction applies.
     *
     * @return true when at least one student was given
     */
    public boolean hasStudents() {
        return !studentIds.isEmpty();
    }

    /**
     * Summarizes which restrictions apply in one code, so the query needs no separate flags.
     * With only one list given, the match mode does not matter: that single list filters.
     *
     * @return one of the SCOPE constants
     */
    public int scope() {
        if (hasStudents() && hasChallenges()) {
            return matchAny ? SCOPE_EITHER : SCOPE_BOTH;
        }
        if (hasStudents()) {
            return SCOPE_STUDENTS;
        }
        return hasChallenges() ? SCOPE_CHALLENGES : SCOPE_ALL;
    }

    private static Set<UUID> copyWithoutNulls(Collection<UUID> source) {
        Set<UUID> copy = new LinkedHashSet<>();
        for (UUID id : source) {
            if (Objects.nonNull(id)) {
                copy.add(id);
            }
        }
        return Set.copyOf(copy);
    }
}
