package ar.edu.utn.frc.tup.p4.inline.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Inclusive, 1-based range of lines of a source file.
 * @param from the first line of the range
 * @param to the last line of the range
 */
public record LineRange(
        @JsonProperty("from") int from,
        @JsonProperty("to") int to) {

    /**
     * Tells whether the range is well formed: it starts at line 1 or later
     * and does not end before it starts.
     * @return true for a well-formed range
     */
    @JsonIgnore
    public boolean isWellFormed() {
        return from >= 1 && to >= from;
    }

    /**
     * Tells whether this range shares at least one line with another one.
     * @param other the other range
     * @return true when both ranges overlap
     */
    public boolean overlaps(LineRange other) {
        return from <= other.to() && other.from() <= to;
    }

    /**
     * Readable form of the range, used in validation messages.
     * @return the range as {@code from-to}
     */
    public String label() {
        return from == to ? String.valueOf(from) : from + "-" + to;
    }
}
