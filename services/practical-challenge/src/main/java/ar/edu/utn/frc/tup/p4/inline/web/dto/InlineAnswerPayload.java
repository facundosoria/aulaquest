package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The answer of an inline attempt, as stored and as sent back to the student.
 * @param bugRanges the ranges marked as bugs, for bug hunting
 * @param blanks the answer of each blank, by blank id, for code completion
 * @param sql the script of the student, for SQL challenges; null for the other types
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize"})
public record InlineAnswerPayload(
        @JsonProperty("bug_ranges") List<LineRange> bugRanges,
        @JsonProperty("blanks") Map<String, String> blanks,
        @JsonProperty("sql") String sql) {

    /**
     * Creates the answer with immutable copies of its parts.
     * @param bugRanges the marked ranges, null for none
     * @param blanks the blank answers, null for none
     * @param sql the SQL script, null for none
     */
    public InlineAnswerPayload {
        bugRanges = bugRanges == null ? List.of() : List.copyOf(bugRanges);
        blanks = blanks == null ? Map.of() : blanks.entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Creates an answer that has no SQL script.
     * @param initialRanges the marked ranges
     * @param initialBlanks the blank answers
     */
    public InlineAnswerPayload(List<LineRange> initialRanges, Map<String, String> initialBlanks) {
        this(initialRanges, initialBlanks, null);
    }

    /**
     * The answer of an attempt nobody saved yet.
     * @return an empty answer
     */
    public static InlineAnswerPayload empty() {
        return new InlineAnswerPayload(List.of(), Map.of(), null);
    }
}
