package ar.edu.utn.frc.tup.p4.inline.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * A blank the professor declared in a code completion challenge.
 * @param id the identifier of the blank, as written in its source marker
 * @param kind how the student answers it
 * @param options the options to pick from, for {@link BlankKind#OPTIONS}
 * @param correct the right answer: an option, or the expected text
 * @param accepted other texts accepted, for {@link BlankKind#FREE_TEXT}
 */
@SuppressWarnings("PMD.UnusedAssignment")
public record BlankEntry(
        @JsonProperty("id") String id,
        @JsonProperty("kind") BlankKind kind,
        @JsonProperty("options") List<String> options,
        @JsonProperty("correct") String correct,
        @JsonProperty("accepted") List<String> accepted) {

    /**
     * Creates the blank with immutable copies of its lists.
     * @param id the identifier of the blank
     * @param kind how the student answers it
     * @param options the options, null for none
     * @param correct the right answer
     * @param accepted the other accepted texts, null for none
     */
    public BlankEntry {
        options = options == null ? List.of() : List.copyOf(options);
        accepted = accepted == null ? List.of() : List.copyOf(accepted);
    }
}
