package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.Arrays;
import java.util.List;

/**
 * Allowed orderings of the latest attempt per student of a challenge.
 */
public enum StudentLatestAttemptOrder {
    /** Newest start first; students whose latest attempt never started come last. */
    STARTED_AT_DESC("started_at_desc"),
    /** Solving first, then pending correction, then completed, then failed. */
    STATUS("status"),
    /** Highest score first; students without a score come last. */
    SCORE_DESC("score_desc"),
    /** Lowest score first; students without a score come last. */
    SCORE_ASC("score_asc");

    /** Wire representation of this order. */
    private final String wire;

    StudentLatestAttemptOrder(String wireValue) {
        this.wire = wireValue;
    }

    /**
     * Returns the stable wire name of this order.
     *
     * @return wire value
     */
    public String wireValue() {
        return wire;
    }

    /**
     * Resolves the requested order from its wire value.
     *
     * @param input wire value, null for the default order
     * @return the requested order, {@link #STARTED_AT_DESC} when absent
     */
    public static StudentLatestAttemptOrder fromWire(String input) {
        if (input == null) {
            return STARTED_AT_DESC;
        }
        for (StudentLatestAttemptOrder order : values()) {
            if (order.wire.equals(input)) {
                return order;
            }
        }
        List<String> allowed = Arrays.stream(values()).map(order -> order.wire).toList();
        throw ValidationException.notAllowed(
                "sort must be one of " + String.join(", ", allowed), "sort", input, allowed);
    }
}
