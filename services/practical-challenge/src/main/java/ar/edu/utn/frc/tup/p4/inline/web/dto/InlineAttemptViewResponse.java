package ar.edu.utn.frc.tup.p4.inline.web.dto;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * What the student needs to solve an inline attempt in the browser. It never
 * carries the answer key.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class InlineAttemptViewResponse {

    /**
     * The attempt id.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * The challenge id.
     */
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * The challenge type.
     */
    @JsonProperty("challenge_type")
    private ChallengeType challengeType;

    /**
     * The challenge title.
     */
    @JsonProperty("title")
    private String title;

    /**
     * The challenge statement.
     */
    @JsonProperty("statement")
    private String statement;

    /**
     * The code, with numbered placeholders for the blanks.
     */
    @JsonProperty("source")
    private String source;

    /**
     * The number of lines of the code.
     */
    @JsonProperty("line_count")
    private int lineCount;

    /**
     * The blanks to answer, for code completion; empty otherwise.
     */
    @JsonProperty("blanks")
    private List<InlineBlankView> blanks;

    /**
     * The stored answer.
     */
    @JsonProperty("answer")
    private InlineAnswerPayload answer;

    /**
     * The revision of the stored answer.
     */
    @JsonProperty("revision")
    private int revision;

    /**
     * The instant of the last save, null before the first one.
     */
    @JsonProperty("saved_at")
    private Instant savedAt;

    /**
     * {@code IN_PROGRESS} or {@code SUBMITTED}.
     */
    @JsonProperty("status")
    private String status;

    /**
     * The deadline, null when there is none.
     */
    @JsonProperty("deadline")
    private Instant deadline;

    /**
     * The instant the attempt was frozen, null before.
     */
    @JsonProperty("submitted_at")
    private Instant submittedAt;
}
