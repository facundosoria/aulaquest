package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankKind;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * What a teacher reads to review an inline attempt: the answer of the student
 * next to the answer key, with the verdict of every marked range and blank.
 * It carries the answer key, so it is never served to the student.
 * @param attemptId the attempt id
 * @param challengeType the challenge type
 * @param status {@code IN_PROGRESS} or {@code SUBMITTED}
 * @param submittedAt the instant the attempt was frozen, null before
 * @param quality the quality from 0 to 100, null before the grade
 * @param scoringMode how the items add up to the grade; bug hunting is always all or nothing
 * @param source the code, with numbered placeholders for the blanks
 * @param lineCount the number of lines of the code
 * @param markedRanges the ranges the student marked as bugs, for bug hunting
 * @param bugs the bugs of the answer key, for bug hunting
 * @param blanks the blanks with the answer and the expected text, for code completion
 * @param sql the script of the student, for SQL challenges; null for the other types
 */
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record InlineReviewResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_type") ChallengeType challengeType,
        @JsonProperty("status") String status,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("scoring_mode") ScoringMode scoringMode,
        @JsonProperty("source") String source,
        @JsonProperty("line_count") int lineCount,
        @JsonProperty("marked_ranges") List<MarkedRange> markedRanges,
        @JsonProperty("bugs") List<Bug> bugs,
        @JsonProperty("blanks") List<Blank> blanks,
        @JsonProperty("sql") String sql) {

    /**
     * Creates the review with immutable copies of its lists.
     * @param attemptId the attempt id
     * @param challengeType the challenge type
     * @param status the status
     * @param submittedAt the freeze instant
     * @param quality the quality
     * @param scoringMode how the items add up
     * @param source the code
     * @param lineCount the number of lines
     * @param markedRanges the marked ranges
     * @param bugs the bugs of the key
     * @param blanks the blanks
     * @param sql the SQL script
     */
    public InlineReviewResponse {
        markedRanges = markedRanges == null ? List.of() : List.copyOf(markedRanges);
        bugs = bugs == null ? List.of() : List.copyOf(bugs);
        blanks = blanks == null ? List.of() : List.copyOf(blanks);
    }

    /**
     * A range the student marked as a bug.
     * @param from the first line
     * @param to the last line
     * @param correct whether the range is exactly one of the bugs of the key
     */
    public record MarkedRange(
            @JsonProperty("from") int from,
            @JsonProperty("to") int to,
            @JsonProperty("correct") boolean correct) {
    }

    /**
     * A bug of the answer key.
     * @param id the id of the bug inside the key
     * @param lines the lines the bug spans
     * @param description what the bug is, may be null
     */
    public record Bug(
            @JsonProperty("id") String id,
            @JsonProperty("lines") LineRange lines,
            @JsonProperty("description") String description) {
    }

    /**
     * A blank with the answer of the student and the expected one.
     * @param blankId the id of the blank
     * @param number the number shown in the code placeholder, from 1
     * @param kind whether the student picked an option or wrote the answer
     * @param answer what the student answered, null when the blank was left empty
     * @param correct whether the answer is right
     * @param expected the right answer: an option, or the expected text
     * @param accepted other texts accepted, for a written answer
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public record Blank(
            @JsonProperty("blank_id") String blankId,
            @JsonProperty("number") int number,
            @JsonProperty("kind") BlankKind kind,
            @JsonProperty("answer") String answer,
            @JsonProperty("correct") boolean correct,
            @JsonProperty("expected") String expected,
            @JsonProperty("accepted") List<String> accepted) {

        /**
         * Creates the blank with an immutable copy of the accepted texts.
         * @param blankId the id of the blank
         * @param number the number shown in the code
         * @param kind how the student answers it
         * @param answer the answer of the student
         * @param correct whether it is right
         * @param expected the right answer
         * @param accepted the other accepted texts
         */
        public Blank {
            accepted = accepted == null ? List.of() : List.copyOf(accepted);
        }
    }
}
