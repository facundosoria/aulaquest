package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Restrictions and order of the latest attempt per student page.
 *
 * @param studentIds students to keep, empty for every student with attempts
 * @param statuses states the latest attempt must be in, empty for any
 * @param order requested order
 */
@SuppressWarnings("PMD.CommentSize")
public record StudentLatestAttemptFilter(
        Set<UUID> studentIds, Set<AttemptStatus> statuses, StudentLatestAttemptOrder order) {

    /**
     * Normalizes the values: nulls are dropped and the default order applies when none was given.
     *
     * @param studentIds students to keep
     * @param statuses states of the latest attempt to keep
     * @param order requested order
     */
    public StudentLatestAttemptFilter {
        studentIds = studentIds == null ? Set.of() : copyWithoutNulls(studentIds);
        statuses = statuses == null ? Set.of() : copyWithoutNulls(statuses);
        order = order == null ? StudentLatestAttemptOrder.STARTED_AT_DESC : order;
    }

    /**
     * Builds a filter from the raw request values.
     *
     * @param studentIds requested students, may hold nulls and duplicates
     * @param statuses requested states, may hold nulls and duplicates
     * @param sort wire value of the order
     * @return the normalized filter
     */
    public static StudentLatestAttemptFilter of(
            Collection<UUID> studentIds, Collection<AttemptStatus> statuses, String sort) {
        return new StudentLatestAttemptFilter(
                studentIds == null ? Set.of() : new LinkedHashSet<>(studentIds),
                statuses == null ? Set.of() : new LinkedHashSet<>(statuses),
                StudentLatestAttemptOrder.fromWire(sort));
    }

    private static <T> Set<T> copyWithoutNulls(Collection<T> source) {
        Set<T> copy = new LinkedHashSet<>();
        for (T value : source) {
            if (Objects.nonNull(value)) {
                copy.add(value);
            }
        }
        return Set.copyOf(copy);
    }
}
