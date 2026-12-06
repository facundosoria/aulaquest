package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.List;
import org.springframework.data.domain.Sort;

/**
 * Allowed orderings of the attempts of a course.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CourseAttemptOrder {
    /**
     * Oldest delivery first: the professor correction queue.
     * Attempts without a delivery come last.
     */
    SUBMITTED_AT_ASC("submitted_at_asc"),

    /**
     * Newest delivery first.
     * Attempts without a delivery come last.
     */
    SUBMITTED_AT_DESC("submitted_at_desc");

    /** Wire representation of this order. */
    private final String wire;

    CourseAttemptOrder(String wireValue) {
        this.wire = wireValue;
    }

    /**
     * Sort used when no order is requested: the newest start first.
     * Ties always break by id so a page boundary never repeats or skips an attempt.
     *
     * @return the default sort
     */
    public static Sort defaultSort() {
        return Sort.by(Sort.Order.desc("startedAt"), Sort.Order.desc("id"));
    }

    /**
     * Gives the database sort of this order, with the attempts without a delivery last.
     *
     * @return the sort, ending in the id so ties never shuffle between pages
     */
    public Sort sort() {
        if (this == SUBMITTED_AT_ASC) {
            return Sort.by(Sort.Order.asc("submittedAt").nullsLast(), Sort.Order.asc("id"));
        }
        return Sort.by(Sort.Order.desc("submittedAt").nullsLast(), Sort.Order.desc("id"));
    }

    /**
     * Resolves the requested order from its wire value.
     *
     * @param input wire value, null to keep the default order
     * @return the requested order, or null for the default one
     */
    public static CourseAttemptOrder fromWire(String input) {
        if (input == null) {
            return null;
        }
        for (CourseAttemptOrder order : values()) {
            if (order.wire.equals(input)) {
                return order;
            }
        }
        throw ValidationException.notAllowed(
                "sort must be one of submitted_at_asc, submitted_at_desc", "sort", input,
                List.of("submitted_at_asc", "submitted_at_desc"));
    }
}
