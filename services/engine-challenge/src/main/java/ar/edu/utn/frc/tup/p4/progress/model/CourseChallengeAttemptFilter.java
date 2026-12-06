package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Optional restrictions of the attempts of one challenge in a course.
 *
 * @param status attempt state to keep, null for every state
 * @param studentIds students to keep, empty for no student restriction
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseChallengeAttemptFilter(AttemptStatus status, Set<UUID> studentIds) {
    /** Filter that restricts nothing. */
    public static final CourseChallengeAttemptFilter NONE = new CourseChallengeAttemptFilter(null, Set.of());

    /**
     * Normalizes the student set: nulls and duplicates are dropped and the set becomes immutable.
     *
     * @param status attempt state to keep
     * @param studentIds students to keep
     */
    public CourseChallengeAttemptFilter {
        studentIds = studentIds == null ? Set.of() : copyWithoutNulls(studentIds);
    }

    /**
     * Tells whether a student restriction applies.
     *
     * @return true when at least one student was given
     */
    public boolean hasStudents() {
        return !studentIds.isEmpty();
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
