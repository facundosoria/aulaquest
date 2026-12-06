package ar.edu.utn.frc.tup.p4.sql.web.dto;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * What the student needs to solve an SQL attempt. It never carries the
 * reference, the verification query or the hidden datasets.
 * @param attemptId the attempt id
 * @param challengeId the challenge id
 * @param title the challenge title
 * @param statement the statement
 * @param kind whether the student writes a query, changes data or defines structures
 * @param schema the DDL of the tables the exercise starts with
 * @param visibleDataset the data the trial runs use, as the INSERT statements the professor wrote
 * @param visibleTables the tables with their columns and the rows of the visible dataset, read from a database
 *        built with the schema and that dataset only
 * @param starter the text the editor starts with when there is no saved answer
 * @param sql the last saved script, null before the first save
 * @param revision the revision of the saved answer
 * @param savedAt the instant of the last save, null before the first one
 * @param status {@code IN_PROGRESS} or {@code SUBMITTED}
 * @param deadline the deadline, null when there is none
 * @param submittedAt the instant the attempt was frozen, null before
 * @param limits the limits that apply to the scripts
 */
@SuppressWarnings({"PMD.UnusedAssignment", "PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record SqlAttemptViewResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("title") String title,
        @JsonProperty("statement") String statement,
        @JsonProperty("kind") SqlKind kind,
        @JsonProperty("schema") String schema,
        @JsonProperty("visible_dataset") VisibleDataset visibleDataset,
        @JsonProperty("visible_tables") List<SqlTableView> visibleTables,
        @JsonProperty("starter") String starter,
        @JsonProperty("sql") String sql,
        @JsonProperty("revision") int revision,
        @JsonProperty("saved_at") Instant savedAt,
        @JsonProperty("status") String status,
        @JsonProperty("deadline") Instant deadline,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("limits") Limits limits) {

    /**
     * The dataset shown to the student.
     * @param id the dataset id
     * @param seed the INSERT statements that fill the tables
     */
    public record VisibleDataset(
            @JsonProperty("id") String id,
            @JsonProperty("seed") String seed) {
    }

    /**
     * Limits that apply to the scripts of the student.
     * @param maxScriptChars longest script
     * @param maxRunRows most rows a trial run returns
     * @param runTimeoutMs longest time a run may take
     * @param runsPerMinute trial runs allowed each minute
     */
    public record Limits(
            @JsonProperty("max_script_chars") int maxScriptChars,
            @JsonProperty("max_run_rows") int maxRunRows,
            @JsonProperty("run_timeout_ms") long runTimeoutMs,
            @JsonProperty("runs_per_minute") int runsPerMinute) {
    }
}
