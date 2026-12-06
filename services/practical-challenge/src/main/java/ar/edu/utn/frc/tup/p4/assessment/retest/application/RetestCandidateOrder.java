package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;

import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;

/** The orders in which the candidates of a challenge can be listed. */
@SuppressWarnings("PMD.CommentSize")
public enum RetestCandidateOrder {

    /** Oldest delivery first; the ones without a delivery instant come last. */
    SUBMITTED_AT_ASC("submitted_at_asc", Comparator.comparing(RetestCandidate::submittedAt,
            Comparator.nullsLast(Comparator.<Instant>naturalOrder()))),

    /** Newest delivery first; the ones without a delivery instant come last. */
    SUBMITTED_AT_DESC("submitted_at_desc", Comparator.comparing(RetestCandidate::submittedAt,
            Comparator.nullsLast(Comparator.<Instant>reverseOrder()))),

    /** By student, from A to Z; the ones without a student come last. */
    STUDENT_ID_ASC("student_id_asc", Comparator.comparing(RetestCandidate::studentId,
            Comparator.nullsLast(Comparator.<String>naturalOrder()))),

    /** By student, from Z to A; the ones without a student come last. */
    STUDENT_ID_DESC("student_id_desc", Comparator.comparing(RetestCandidate::studentId,
            Comparator.nullsLast(Comparator.<String>reverseOrder())));

    /** Value of the {@code sort} parameter. */
    private final String wire;

    /** Order of the candidates, ties broken by attempt id so a page never repeats or skips a row. */
    private final Comparator<RetestCandidate> sorting;

    RetestCandidateOrder(String wireValue, Comparator<RetestCandidate> order) {
        this.wire = wireValue;
        this.sorting = order.thenComparing(RetestCandidate::attemptId);
    }

    /**
     * Comparator of this order.
     * @return the comparator
     */
    public Comparator<RetestCandidate> comparator() {
        return sorting;
    }

    /**
     * Finds an order by its wire value.
     * @param value the value of {@code sort}
     * @return the order, empty when the value is not one of them
     */
    public static Optional<RetestCandidateOrder> fromWire(String value) {
        for (RetestCandidateOrder order : values()) {
            if (order.wire.equals(value)) {
                return Optional.of(order);
            }
        }
        return Optional.empty();
    }
}
