package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persistence of the teacher re-corrections in {@code attempt_regrades}. It never reads or writes
 * {@code engine_corrections}: a re-correction lives in its own table.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AttemptRegradeRepository {

    /** Columns of a re-correction, read by {@link #toRegrade}. */
    private static final String COLUMNS = """
            regrade_id, attempt_id, code_review_id, base_correction_id, submitted_sha, applied_comment_ids,
            snapshot_repo, snapshot_sha, status, quality, verdict, feedback, error_reason, requested_by,
            requested_at, completed_at
            """;

    /** Prefix of the reads, selecting the columns read by {@link #toRegrade}. */
    private static final String SELECT_COLUMNS = "SELECT " + COLUMNS;

    /** Separator of the applied comment identifiers. */
    private static final String ID_SEPARATOR = ",";

    /** Statement that records an outcome; the snapshot and the execution id are kept once known. */
    private static final String RECORD_OUTCOME = """
            SET status = ?, quality = ?, verdict = ?, feedback = ?, sandbox_execution_id = COALESCE(?, sandbox_execution_id),
                snapshot_repo = COALESCE(?, snapshot_repo), snapshot_sha = COALESCE(?, snapshot_sha),
                error_reason = ?, completed_at = ?
            """;

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /** JSON of the feedback items. */
    private final ObjectMapper mapper;

    /**
     * Creates the repository.
     * @param regradeJdbcTemplate shared datasource JDBC operations
     * @param objectMapper the JSON mapper of the feedback
     */
    public AttemptRegradeRepository(JdbcTemplate regradeJdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = regradeJdbcTemplate;
        this.mapper = objectMapper;
    }

    /**
     * Stores a new re-correction, normally in PENDING.
     * @param regrade the re-correction
     */
    public void insert(AttemptRegrade regrade) {
        jdbcTemplate.update("""
                INSERT INTO attempt_regrades (regrade_id, attempt_id, code_review_id, base_correction_id,
                    submitted_sha, applied_comment_ids, snapshot_repo, snapshot_sha, status, requested_by,
                    requested_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, regrade.regradeId(), regrade.attemptId(), regrade.codeReviewId(), regrade.baseCorrectionId(),
                regrade.submittedSha(), joinIds(regrade.appliedCommentIds()), repositoryOf(regrade.snapshot()),
                regrade.snapshotSha(), regrade.status().name(), regrade.requestedBy(),
                Timestamp.from(regrade.requestedAt()));
    }

    /**
     * Records the outcome of a re-correction: its state, grade, verdict, feedback, reason and, once
     * known, the snapshot and the sandbox execution. The execution id of a finished copy is kept.
     * Only a row that is still pending changes, so a result that arrived while the dispatch was
     * returning is never reopened.
     * @param regradeId the re-correction
     * @param outcome the outcome of the runner
     * @param at when it was recorded
     */
    public void record(UUID regradeId, RegradeOutcome outcome, Instant at) {
        jdbcTemplate.update("UPDATE attempt_regrades " + RECORD_OUTCOME
                + " WHERE regrade_id = ? AND status = 'PENDING'",
                outcome.status().name(), outcome.quality(), verdictName(outcome.verdict()),
                writeFeedback(outcome.feedback()), outcome.sandboxExecutionId(), repositoryOf(outcome.snapshot()),
                shaOf(outcome.snapshot()), outcome.errorReason(),
                outcome.isPending() ? null : Timestamp.from(at), regradeId);
    }

    /**
     * Durably records the snapshot a re-correction is about to run, before the sandbox is dispatched.
     * Only a pending row without a snapshot changes: a missing row, a row that already finished or a
     * row that already holds another snapshot is left untouched, and the caller must not dispatch.
     * @param regradeId the re-correction
     * @param snapshot the platform repository and commit the copy was committed to
     * @return true if this call registered the snapshot
     */
    public boolean recordSnapshot(UUID regradeId, RegradeSnapshot snapshot) {
        return jdbcTemplate.update("""
                UPDATE attempt_regrades
                SET snapshot_repo = ?, snapshot_sha = ?
                WHERE regrade_id = ? AND status = 'PENDING'
                  AND (snapshot_repo IS NULL OR snapshot_repo = '')
                  AND (snapshot_sha IS NULL OR snapshot_sha = '')
                """, snapshot.repository(), snapshot.sha(), regradeId) == 1;
    }

    /**
     * Binds a sandbox execution to a still-pending re-correction, so a result that arrives before the
     * dispatch returns is still found. A row that already bound another execution, or that is no
     * longer pending, is left untouched.
     * @param regradeId the re-correction
     * @param sandboxExecutionId the execution announced by the sandbox
     * @return true if the execution now belongs to this pending re-correction
     */
    public boolean bindSandboxExecution(UUID regradeId, String sandboxExecutionId) {
        return jdbcTemplate.update("""
                UPDATE attempt_regrades
                SET sandbox_execution_id = ?
                WHERE regrade_id = ? AND status = 'PENDING'
                  AND (sandbox_execution_id IS NULL OR sandbox_execution_id = '')
                """, sandboxExecutionId, regradeId) == 1;
    }

    /**
     * Records the final outcome of a re-correction only while it is still pending, so a repeated
     * sandbox event changes nothing.
     * @param regradeId the re-correction
     * @param outcome the final outcome
     * @param at when it finished
     * @return true if this call closed the re-correction
     */
    public boolean completeIfPending(UUID regradeId, RegradeOutcome outcome, Instant at) {
        return jdbcTemplate.update("UPDATE attempt_regrades " + RECORD_OUTCOME
                + " WHERE regrade_id = ? AND status = 'PENDING'",
                outcome.status().name(), outcome.quality(), verdictName(outcome.verdict()),
                writeFeedback(outcome.feedback()), outcome.sandboxExecutionId(), repositoryOf(outcome.snapshot()),
                shaOf(outcome.snapshot()), outcome.errorReason(), Timestamp.from(at), regradeId) == 1;
    }

    /**
     * Declares a pending re-correction lost, when its result did not arrive in time. Only a row
     * that is still pending changes.
     * @param regradeId the re-correction
     * @param at when it is declared lost
     * @return true if the row was lost by this call
     */
    public boolean markLost(UUID regradeId, Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_regrades
                SET status = 'ERROR', error_reason = ?, completed_at = ?
                WHERE regrade_id = ? AND status = 'PENDING'
                """, AttemptRegrade.RESULT_LOST, Timestamp.from(at), regradeId) == 1;
    }

    /**
     * Lists the re-corrections of an attempt, the newest first.
     * @param attemptId the attempt
     * @return the re-corrections
     */
    public List<AttemptRegrade> findByAttempt(String attemptId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " FROM attempt_regrades WHERE attempt_id = ?"
                + " ORDER BY requested_at DESC, regrade_id", (resultSet, rowNumber) -> toRegrade(resultSet),
                attemptId);
    }

    /**
     * Reads one re-correction of an attempt.
     * @param attemptId the attempt
     * @param regradeId the re-correction
     * @return the re-correction, or empty when it is not in this attempt
     */
    public Optional<AttemptRegrade> find(String attemptId, UUID regradeId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " FROM attempt_regrades WHERE attempt_id = ?"
                + " AND regrade_id = ?", (resultSet, rowNumber) -> toRegrade(resultSet), attemptId, regradeId)
                .stream().findFirst();
    }

    /**
     * Finds the re-correction that owns a sandbox execution, if any. Ordinary corrections never match.
     * @param sandboxExecutionId the execution announced by the sandbox
     * @return the re-correction, or empty when the execution belongs to a correction
     */
    public Optional<AttemptRegrade> findBySandboxExecution(String sandboxExecutionId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " FROM attempt_regrades WHERE sandbox_execution_id = ?",
                (resultSet, rowNumber) -> toRegrade(resultSet), sandboxExecutionId).stream().findFirst();
    }

    /**
     * Reads one re-correction by its own id. A result notice that arrives before the sandbox execution
     * id is bound is recognized through the correlation key, which carries this id.
     * @param regradeId the re-correction
     * @return the re-correction, or empty when it does not exist
     */
    public Optional<AttemptRegrade> findByRegradeId(UUID regradeId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " FROM attempt_regrades WHERE regrade_id = ?",
                (resultSet, rowNumber) -> toRegrade(resultSet), regradeId).stream().findFirst();
    }

    /**
     * Lists the distinct attempt cohorts that reference one platform snapshot
     * repository. The snapshot is stored as {@code owner/name}, so the match is
     * exact except for case. Rows without a persisted snapshot commit are
     * excluded, and rows whose attempt is not READY are excluded: a placeholder
     * or failed attempt must never authorize a read token. The caller decides
     * whether every returned cohort agrees on the same trusted host,
     * organization and installation.
     * @param repository the persisted {@code owner/name} of the snapshot repository
     * @return the distinct cohort ids, possibly containing {@code null} for a legacy attempt
     */
    public List<String> findCohortIdsBySnapshotRepository(String repository) {
        return jdbcTemplate.query("""
                SELECT DISTINCT a.course_cohort_id
                FROM attempt_regrades r
                JOIN attempts a ON a.attempt_id = r.attempt_id
                WHERE lower(r.snapshot_repo) = lower(?)
                  AND r.snapshot_sha IS NOT NULL
                  AND r.snapshot_sha <> ''
                  AND a.provisioning_status = 'READY'
                """, (resultSet, rowNumber) -> resultSet.getString(1), repository);
    }

    private AttemptRegrade toRegrade(ResultSet resultSet) throws SQLException {
        String verdict = resultSet.getString("verdict");
        return new AttemptRegrade(
                resultSet.getObject("regrade_id", UUID.class),
                resultSet.getString("attempt_id"),
                resultSet.getObject("code_review_id", UUID.class),
                resultSet.getObject("base_correction_id", UUID.class),
                resultSet.getString("submitted_sha"),
                splitIds(resultSet.getString("applied_comment_ids")),
                snapshotOf(resultSet.getString("snapshot_repo"), resultSet.getString("snapshot_sha")),
                RegradeStatus.valueOf(resultSet.getString("status")),
                resultSet.getBigDecimal("quality"),
                verdict == null ? null : Verdict.valueOf(verdict),
                readFeedback(resultSet.getString("feedback")),
                resultSet.getString("error_reason"),
                resultSet.getString("requested_by"),
                instant(resultSet, "requested_at"),
                instant(resultSet, "completed_at"));
    }

    private String writeFeedback(List<FeedbackItem> items) {
        return mapper.writeValueAsString(items);
    }

    private List<FeedbackItem> readFeedback(String json) {
        if (json == null) {
            return List.of();
        }
        return List.of(mapper.readValue(json, FeedbackItem[].class));
    }

    private static String verdictName(Verdict verdict) {
        return verdict == null ? null : verdict.name();
    }

    private static String repositoryOf(RegradeSnapshot snapshot) {
        return snapshot == null ? null : snapshot.repository();
    }

    private static String shaOf(RegradeSnapshot snapshot) {
        return snapshot == null ? null : snapshot.sha();
    }

    private static RegradeSnapshot snapshotOf(String repository, String sha) {
        return repository == null && sha == null ? null : new RegradeSnapshot(repository, sha);
    }

    private static String joinIds(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(ID_SEPARATOR));
    }

    private static List<UUID> splitIds(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(value.split(ID_SEPARATOR)).map(UUID::fromString).toList();
    }

    private static Instant instant(ResultSet resultSet, String column) throws SQLException {
        Timestamp value = resultSet.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
