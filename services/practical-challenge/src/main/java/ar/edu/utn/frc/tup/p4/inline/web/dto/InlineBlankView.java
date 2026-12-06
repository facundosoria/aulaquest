package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.inline.domain.BlankKind;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * A blank as the student sees it, without its correct answer.
 * @param blankId the id of the blank, the key of its answer
 * @param number the number shown in the code placeholder, from 1
 * @param kind whether the student picks an option or writes the answer
 * @param options the options to pick from, empty for a written answer
 */
@SuppressWarnings("PMD.UnusedAssignment")
public record InlineBlankView(
        @JsonProperty("blank_id") String blankId,
        @JsonProperty("number") int number,
        @JsonProperty("kind") BlankKind kind,
        @JsonProperty("options") List<String> options) {

    /**
     * Creates the view with an immutable copy of its options.
     * @param blankId the id of the blank
     * @param number the number shown in the code
     * @param kind how the student answers it
     * @param options the options
     */
    public InlineBlankView {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
