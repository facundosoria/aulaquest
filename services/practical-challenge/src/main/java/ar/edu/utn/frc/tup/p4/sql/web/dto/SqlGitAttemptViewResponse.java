package ar.edu.utn.frc.tup.p4.sql.web.dto;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * What the desktop needs to solve an SQL attempt whose answer is a file of the student repository. It is the public
 * view of the exercise: it carries neither the reference, nor the verification query, nor the hidden datasets, and
 * neither the script nor a revision, because the answer is not stored by Practical until the attempt is submitted.
 * @param attemptId the attempt
 * @param challengeId the challenge
 * @param title the title of the challenge
 * @param statement the statement of the challenge
 * @param kind the kind of exercise
 * @param schema the schema script of the exercise
 * @param visibleDataset the dataset the student sees
 * @param visibleTables the tables of the exercise with the rows of the visible dataset
 * @param starter the text the editor starts with when the file is empty
 * @param answerPath the repository path of the file with the answer, fixed by the version of the challenge
 * @param answerSource where the official answer lives, always {@code GIT} here
 * @param status the status of the attempt
 * @param deadline the deadline of the attempt, if any
 * @param submittedAt the moment the attempt was submitted, if it was
 * @param limits the limits of the trial runs
 * @param engineVersion the pinned engine and policy identity the official grading runs with
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record SqlGitAttemptViewResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("title") String title,
        @JsonProperty("statement") String statement,
        @JsonProperty("kind") SqlKind kind,
        @JsonProperty("schema") String schema,
        @JsonProperty("visible_dataset") SqlAttemptViewResponse.VisibleDataset visibleDataset,
        @JsonProperty("visible_tables") List<SqlTableView> visibleTables,
        @JsonProperty("starter") String starter,
        @JsonProperty("answer_path") String answerPath,
        @JsonProperty("answer_source") String answerSource,
        @JsonProperty("status") String status,
        @JsonProperty("deadline") Instant deadline,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("limits") SqlAttemptViewResponse.Limits limits,
        @JsonProperty("engine_version") String engineVersion) {
}
