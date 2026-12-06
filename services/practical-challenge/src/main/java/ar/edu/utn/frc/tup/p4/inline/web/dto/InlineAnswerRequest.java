package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Autosave of the answer of an inline attempt. The whole answer travels on
 * every save, with the revision it was edited from.
 * @param revision the revision the answer was edited from
 * @param bugRanges the ranges marked as bugs, for bug hunting
 * @param blanks the answer of each blank, by blank id, for code completion
 * @param sql the script of the student, for SQL challenges
 */
@SuppressWarnings("PMD.CommentSize")
public record InlineAnswerRequest(
        @NotNull @Min(0) @JsonProperty("revision") Integer revision,
        @JsonProperty("bug_ranges") List<LineRange> bugRanges,
        @JsonProperty("blanks") Map<String, String> blanks,
        @JsonProperty("sql") String sql) {

    /**
     * Creates a request that carries no SQL script.
     * @param initialRevision the revision the answer was edited from
     * @param initialRanges the marked ranges
     * @param initialBlanks the blank answers
     */
    public InlineAnswerRequest(Integer initialRevision, List<LineRange> initialRanges,
            Map<String, String> initialBlanks) {
        this(initialRevision, initialRanges, initialBlanks, null);
    }

    /**
     * The answer the request carries.
     * @return the answer
     */
    public InlineAnswerPayload answer() {
        return new InlineAnswerPayload(bugRanges, blanks, sql);
    }
}
