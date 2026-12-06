package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import java.util.Set;
import java.util.HashSet;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestAiAuthorizationBackoff;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the retest batches in {@code challenge_retest_batches} and {@code challenge_retest_items}.
 * It reads {@code attempt_regrades} only to show the outcome of each item and never writes it, and it never
 * reads or writes {@code engine_corrections}.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class RetestRepository {

    /** Columns of a batch, read by {@link #toBatch}. */
    private static final String BATCH_COLUMNS = """
            batch_id, organization_id, challenge_id, tests_sha, reason, requested_by, requested_at,
            idempotency_key, request_hash, llm_policy, rubric_mode, confirmed_by, confirmed_at
            """;

    /** Read of the batches, before the condition. */
    private static final String SELECT_BATCH = "SELECT " + BATCH_COLUMNS + " FROM challenge_retest_batches";

    /** Columns of an item, read by {@link #toItem}. */
    private static final String ITEM_COLUMNS = """
            i.item_id, i.batch_id, i.organization_id, i.attempt_id, i.grading_kind, i.status, i.reason_code, i.previous_quality,
            i.previous_revision, i.regrade_id, i.correction_id, i.adjustment_id, i.plan_run_id, i.ai_authorized_at,
            i.failure_detail
            """;

    /** Statement that moves an item only from the state a caller expects, so a repeat changes nothing. */
    private static final String MOVE_ITEM = """
            UPDATE challenge_retest_items
            SET status = ?, reason_code = ?, adjustment_id = COALESCE(?, adjustment_id)
            WHERE item_id = ? AND status = ?
            """;

    /** Read of an item, before the condition. */
    private static final String SELECT_ITEM = "SELECT " + ITEM_COLUMNS + " FROM challenge_retest_items i";

    /** The same move, keeping the bounded explanation of why the item ended there. */
    private static final String MOVE_ITEM_WITH_DETAIL = """
            UPDATE challenge_retest_items
            SET status = ?, reason_code = ?, adjustment_id = COALESCE(?, adjustment_id), failure_detail = ?
            WHERE item_id = ? AND status = ?
            """;

    /** Length of the failure explanation, as V174 declares it. */
    private static final int FAILURE_DETAIL_LENGTH = 500;

    /** Kind of the references of a bug-fixing run. */
    private static final String BUG_FIX = "BUG_FIX";

    /** Kind of the references of a refactoring run. */
    private static final String REFACTORING = "REFACTORING";

    /** Read of the references stored for a run, by kind. */
    private static final String REFERENCES_OF_KIND = "SELECT template_sha, tests_sha, baseline_id"
            + " FROM attempt_regrade_references WHERE regrade_id = ? AND kind = ?";

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * The condition, on an item aliased {@code i}, of a reinference the worker may try to authorize now. It takes two
     * parameters: the ceiling of tries and the current instant.
     */
    private static final String AI_AUTHORIZATION_DUE = "i.status = 'DISPATCHED' AND i.grading_kind = 'PLAN'"
            + " AND i.ai_authorized_at IS NULL AND i.ai_authorization_attempts < ?"
            + " AND (i.ai_authorization_next_at IS NULL OR i.ai_authorization_next_at <= ?)";

    /**
     * Creates the repository.
     * @param retestJdbcTemplate shared datasource JDBC operations
     */
    public RetestRepository(JdbcTemplate retestJdbcTemplate) {
        this.jdbcTemplate = retestJdbcTemplate;
    }

    /**
     * Stores a new batch.
     * @param batch the batch
     */
    public void insertBatch(RetestBatch batch) {
        jdbcTemplate.update("""
                INSERT INTO challenge_retest_batches (batch_id, organization_id, challenge_id, tests_sha, reason,
                    requested_by, requested_at, idempotency_key, request_hash, llm_policy, rubric_mode)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, batch.batchId(), batch.organizationId(), batch.challengeId(), batch.testsSha(), batch.reason(),
                batch.requestedBy(), Timestamp.from(batch.requestedAt()), batch.idempotencyKey(),
                batch.requestHash(), batch.llmPolicy().name(), batch.rubricMode().name());
    }

    /**
     * Stores the items of a batch.
     * @param items the items, all of the same batch
     */
    public void insertItems(List<RetestItem> items) {
        for (RetestItem item : items) {
            jdbcTemplate.update("""
                    INSERT INTO challenge_retest_items (item_id, batch_id, organization_id, attempt_id, grading_kind,
                        status, reason_code, previous_quality, previous_revision)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, item.itemId(), item.batchId(), item.organizationId(), item.attemptId(),
                    item.gradingKind().name(), item.status().name(), item.reasonCode() == null ? null : item.reasonCode().name(),
                    item.previousQuality(), item.previousRevision());
        }
    }

    /**
     * Reads a batch of a challenge.
     * @param challengeId the challenge
     * @param batchId the batch
     * @return the batch, or empty when it is not one of the challenge
     */
    public Optional<RetestBatch> findBatch(String challengeId, UUID batchId) {
        return jdbcTemplate.query(SELECT_BATCH
                + " WHERE challenge_id = ? AND batch_id = ?", (resultSet, row) -> toBatch(resultSet), challengeId,
                batchId).stream().findFirst();
    }

    /**
     * Reads a batch by its own id, for the worker that has only the item.
     * @param batchId the batch
     * @return the batch, or empty when it does not exist
     */
    public Optional<RetestBatch> findBatchById(UUID batchId) {
        return jdbcTemplate.query(SELECT_BATCH + " WHERE batch_id = ?",
                (resultSet, row) -> toBatch(resultSet), batchId).stream().findFirst();
    }

    /**
     * Reads the batch a request key already created.
     * @param challengeId the challenge
     * @param idempotencyKey the key of the request
     * @return the batch, or empty when the key was never used
     */
    public Optional<RetestBatch> findBatchByKey(String challengeId, String idempotencyKey) {
        return jdbcTemplate.query(SELECT_BATCH
                + " WHERE challenge_id = ? AND idempotency_key = ?", (resultSet, row) -> toBatch(resultSet),
                challengeId, idempotencyKey).stream().findFirst();
    }

    /**
     * Lists the batches of a challenge, the newest first.
     * @param challengeId the challenge
     * @return the batches
     */
    public List<RetestBatch> findBatches(String challengeId) {
        return jdbcTemplate.query(SELECT_BATCH
                + " WHERE challenge_id = ? ORDER BY requested_at DESC, batch_id", (resultSet, row) ->
                toBatch(resultSet), challengeId);
    }

    /**
     * Lists the open batches that score the AI criteria again and still have an attempt graded by a plan whose
     * reinference was not started and is due now (not backing off from a failed try, not past the ceiling of tries):
     * the ones the worker authorizes on behalf of who asked for them.
     * @param now the current instant
     * @return the batches, the oldest first
     */
    public List<RetestBatch> findBatchesAwaitingAi(Instant now) {
        return jdbcTemplate.query(SELECT_BATCH
                + " WHERE confirmed_at IS NULL AND llm_policy = 'REINFER_CHANGED' AND EXISTS (SELECT 1"
                + " FROM challenge_retest_items i WHERE i.batch_id = challenge_retest_batches.batch_id"
                + " AND " + AI_AUTHORIZATION_DUE + ")"
                + " ORDER BY requested_at, batch_id", (resultSet, row) -> toBatch(resultSet),
                RetestAiAuthorizationBackoff.MAX_ATTEMPTS, Timestamp.from(now));
    }

    /**
     * Lists the items of a batch the worker may try to authorize now: they wait for the AI reinference and are not
     * backing off from a failed try nor past the ceiling of tries.
     * @param batchId the batch
     * @param now the current instant
     * @return the item ids
     */
    public Set<UUID> findItemsDueForAiAuthorization(UUID batchId, Instant now) {
        return new HashSet<>(jdbcTemplate.query("SELECT i.item_id FROM challenge_retest_items i WHERE i.batch_id = ?"
                + " AND " + AI_AUTHORIZATION_DUE, (resultSet, row) -> resultSet.getObject(1, UUID.class), batchId,
                RetestAiAuthorizationBackoff.MAX_ATTEMPTS, Timestamp.from(now)));
    }

    /**
     * Records that the worker could not authorize the reinference of an item and tells it when to try again.
     * @param itemId the item
     * @param failedAt when the try failed
     * @return how many tries have failed, this one included
     */
    public int recordAiAuthorizationFailure(UUID itemId, Instant failedAt) {
        jdbcTemplate.update("UPDATE challenge_retest_items SET ai_authorization_attempts = ai_authorization_attempts + 1"
                + " WHERE item_id = ? AND ai_authorized_at IS NULL", itemId);
        Integer attempts = jdbcTemplate.queryForObject(
                "SELECT ai_authorization_attempts FROM challenge_retest_items WHERE item_id = ?", Integer.class, itemId);
        int failed = attempts == null ? 0 : attempts;
        jdbcTemplate.update("UPDATE challenge_retest_items SET ai_authorization_next_at = ? WHERE item_id = ?",
                Timestamp.from(RetestAiAuthorizationBackoff.nextTryAfter(failedAt, Math.max(1, failed))), itemId);
        return failed;
    }

    /**
     * Lists the open batches whose end was not announced yet, the oldest first: the candidates the worker checks.
     * @return the batches
     */
    public List<RetestBatch> findBatchesToAnnounce() {
        return jdbcTemplate.query(SELECT_BATCH
                + " WHERE confirmed_at IS NULL AND finished_notified_at IS NULL"
                + " AND NOT EXISTS (SELECT 1 FROM challenge_retest_items i"
                + "   WHERE i.batch_id = challenge_retest_batches.batch_id AND i.status IN ('QUEUED', 'CLAIMED'))"
                + " AND NOT EXISTS (SELECT 1 FROM challenge_retest_items i"
                + "   JOIN attempt_regrades r ON r.regrade_id = i.regrade_id"
                + "   WHERE i.batch_id = challenge_retest_batches.batch_id AND i.status = 'DISPATCHED'"
                + "   AND r.status = 'PENDING')"
                + " ORDER BY requested_at, batch_id", (resultSet, row) -> toBatch(resultSet));
    }

    /**
     * Marks the end of an open batch as announced. Only a batch not announced yet changes, so of two instances that
     * see the same batch finished exactly one gets {@code true} and queues the event.
     * @param batchId the batch
     * @param at when
     * @return true if this call was the one that marked it
     */
    public boolean markFinishedNotified(UUID batchId, Instant at) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_batches SET finished_notified_at = ?
                WHERE batch_id = ? AND confirmed_at IS NULL AND finished_notified_at IS NULL
                """, Timestamp.from(at), batchId) == 1;
    }

    /**
     * Reads the items of a batch with the outcome of their re-correction rows, in a stable order.
     * @param batchId the batch
     * @return the items
     */
    public List<RetestItemView> findItems(UUID batchId) {
        return jdbcTemplate.query("SELECT " + ITEM_COLUMNS + ", r.status AS regrade_status,"
                + " r.quality AS regrade_quality, r.error_reason AS regrade_error,"
                + " c.status AS correction_status, c.quality AS correction_quality,"
                + " a.attempt_ordinal AS attempt_ordinal, a.submission_datetime AS submitted_at,"
                + " (SELECT p.automatic_grade FROM grading_plan_publications p"
                + "   WHERE p.attempt_id = i.attempt_id) AS plan_publication_quality"
                + " FROM challenge_retest_items i LEFT JOIN attempt_regrades r ON r.regrade_id = i.regrade_id"
                + " LEFT JOIN engine_corrections c ON c.engine_correction_id = i.correction_id"
                + " LEFT JOIN attempts a ON a.attempt_id = i.attempt_id"
                + " WHERE i.batch_id = ? ORDER BY i.attempt_id", (resultSet, row) -> toView(resultSet), batchId);
    }

    /**
     * Takes queued items for a worker, oldest batch first. An item is taken by exactly one caller: the
     * move from QUEUED is a single conditional update, so two workers never dispatch the same attempt.
     * @param limit the most items to take
     * @param at when they are taken
     * @return the items this caller took
     */
    public List<RetestItem> claimQueued(int limit, Instant at) {
        List<UUID> candidates = jdbcTemplate.query("""
                SELECT i.item_id FROM challenge_retest_items i
                JOIN challenge_retest_batches b ON b.batch_id = i.batch_id
                WHERE i.status = 'QUEUED' ORDER BY b.requested_at, i.item_id LIMIT ?
                """, (resultSet, row) -> resultSet.getObject("item_id", UUID.class), limit);
        return candidates.stream().filter(itemId -> jdbcTemplate.update("""
                UPDATE challenge_retest_items SET status = 'CLAIMED', claimed_at = ?
                WHERE item_id = ? AND status = 'QUEUED'
                """, Timestamp.from(at), itemId) == 1).map(this::findItem).flatMap(Optional::stream).toList();
    }

    /**
     * Gives back the items a worker took and never finished, so another run dispatches them.
     * @param claimedBefore claims older than this instant are released
     * @return how many items were released
     */
    public int releaseStaleClaims(Instant claimedBefore) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_items SET status = 'QUEUED', claimed_at = NULL
                WHERE status = 'CLAIMED' AND regrade_id IS NULL AND claimed_at < ?
                """, Timestamp.from(claimedBefore));
    }

    /**
     * Declares lost the runs of the batches that stayed pending past their wait, so a result that never arrives
     * does not keep a batch from finishing. The teacher re-correction does the same when someone lists it, but
     * nobody lists the rows of a batch.
     * @param requestedBefore runs asked before this instant and still pending are lost
     * @param at when they are declared lost
     * @return how many runs were declared lost
     */
    public int markLostRuns(Instant requestedBefore, Instant at) {
        return jdbcTemplate.update("""
                UPDATE attempt_regrades SET status = 'ERROR', error_reason = 'RESULT_LOST', completed_at = ?
                WHERE status = 'PENDING' AND requested_at < ?
                  AND regrade_id IN (SELECT regrade_id FROM challenge_retest_items WHERE regrade_id IS NOT NULL)
                """, Timestamp.from(at), Timestamp.from(requestedBefore));
    }

    /**
     * Links a claimed item to the re-correction row that runs it.
     * @param itemId the item
     * @param regradeId the re-correction
     * @return true if the item was claimed and is now dispatched
     */
    public boolean markDispatched(UUID itemId, UUID regradeId) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_items SET status = 'DISPATCHED', regrade_id = ?
                WHERE item_id = ? AND status = 'CLAIMED'
                """, regradeId, itemId) == 1;
    }

    /**
     * Links a claimed item to the partial correction that will give the attempt its first grade.
     * @param itemId the item
     * @param correctionId the correction
     * @return true if the item was claimed and is now dispatched
     */
    public boolean markDispatchedFirst(UUID itemId, UUID correctionId) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_items SET status = 'DISPATCHED', correction_id = ?
                WHERE item_id = ? AND status = 'CLAIMED'
                """, correctionId, itemId) == 1;
    }

    /**
     * Moves an item out of the state it is in.
     * @param itemId the item
     * @param from the state the caller saw
     * @param to the new state
     * @param reason why, or null
     * @param adjustmentId the grade adjustment that applied the grade, or null
     * @return true if the item was in {@code from} and moved
     */
    public boolean move(UUID itemId, RetestItemStatus from, RetestItemStatus to, RetestReasonCode reason,
            UUID adjustmentId) {
        return jdbcTemplate.update(MOVE_ITEM, to.name(), reason == null ? null : reason.name(), adjustmentId,
                itemId, from.name()) == 1;
    }

    /**
     * Moves an item out of the state it is in and stores why it ended there.
     * @param itemId the item
     * @param from the state the caller saw
     * @param to the new state
     * @param reason why, or null
     * @param adjustmentId the grade adjustment that applied the grade, or null
     * @param failureDetail the bounded explanation, or null
     * @return true if the item was in {@code from} and moved
     */
    public boolean moveWithDetail(UUID itemId, RetestItemStatus from, RetestItemStatus to, RetestReasonCode reason,
            UUID adjustmentId, String failureDetail) {
        return jdbcTemplate.update(MOVE_ITEM_WITH_DETAIL, to.name(), reason == null ? null : reason.name(),
                adjustmentId, bounded(failureDetail), itemId, from.name()) == 1;
    }

    private static String bounded(String failureDetail) {
        return failureDetail == null || failureDetail.length() <= FAILURE_DETAIL_LENGTH ? failureDetail
                : failureDetail.substring(0, FAILURE_DETAIL_LENGTH);
    }

    /**
     * Puts a failed item back in the queue so the worker runs it again. Only a failed item changes, so a repeat
     * is a no-op; the run state of the previous attempt is cleared because the new run gets its own identity.
     * @param itemId the item
     * @return true if the item was failed and is queued now
     */
    public boolean requeue(UUID itemId) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_items
                SET status = 'QUEUED', reason_code = NULL, failure_detail = NULL, claimed_at = NULL,
                    regrade_id = NULL, correction_id = NULL, adjustment_id = NULL,
                    plan_run_id = NULL, ai_authorized_by = NULL, ai_authorized_at = NULL
                WHERE item_id = ? AND status = 'FAILED'
                """, itemId) == 1;
    }

    /**
     * Records who confirmed the grades of a batch. Only an open batch changes, so a repeat is a no-op.
     * @param batchId the batch
     * @param confirmedBy the professor
     * @param at when
     * @return true if this call confirmed the batch
     */
    public boolean confirm(UUID batchId, String confirmedBy, Instant at) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_batches SET confirmed_by = ?, confirmed_at = ?
                WHERE batch_id = ? AND confirmed_at IS NULL
                """, confirmedBy, Timestamp.from(at), batchId) == 1;
    }

    /**
     * Lists the submitted attempts of a challenge with the facts that decide whether each can be run again.
     * @param challengeId the challenge
     * @param organizationId the organization of the challenge, so another organization never matches
     * @param targetTestsSha the tests a retest would run against, the ones the baselines are checked for
     * @return one row per submitted attempt, oldest first
     */
    public List<CandidateRow> findCandidateRows(String challengeId, UUID organizationId, String targetTestsSha) {
        return jdbcTemplate.query("""
                SELECT a.attempt_id, a.student_id, a.course_cohort_id, a.submitted_sha, a.grading_evaluator,
                       a.plan_owned, a.answer_source, a.attempt_ordinal, a.submission_datetime,
                       COALESCE((SELECT b3.tests_sha FROM challenge_retest_items i3
                                  JOIN challenge_retest_batches b3 ON b3.batch_id = i3.batch_id
                                 WHERE i3.attempt_id = a.attempt_id
                                   AND i3.status IN ('APPLIED', 'UNCHANGED')
                                   AND b3.confirmed_at IS NOT NULL
                                 ORDER BY b3.confirmed_at DESC, i3.item_id
                                 LIMIT 1), p.tests_sha) AS tests_sha_used,
                       g.quality AS published_quality,
                       (SELECT MAX(j.grade_revision) FROM attempt_grade_adjustments j
                         WHERE j.attempt_id = a.attempt_id) AS adjusted_revision,
                       (SELECT j2.quality FROM attempt_grade_adjustments j2 WHERE j2.attempt_id = a.attempt_id
                         ORDER BY j2.grade_revision DESC LIMIT 1) AS adjusted_quality,
                       EXISTS (SELECT 1 FROM challenge_retest_items ri
                                WHERE ri.adjustment_id = (SELECT j4.id FROM attempt_grade_adjustments j4
                                  WHERE j4.attempt_id = a.attempt_id ORDER BY j4.grade_revision DESC LIMIT 1))
                         AS retest_adjusted,
                       EXISTS (SELECT 1 FROM grading_plan_attempt_pins pp WHERE pp.attempt_id = a.attempt_id)
                         AS plan_pinned,
                       (SELECT c.status FROM engine_corrections c WHERE c.attempt_id = a.attempt_id
                         ORDER BY c.creation_datetime DESC LIMIT 1) AS latest_correction_status,
                       EXISTS (SELECT 1 FROM bug_fix_baselines bb JOIN practical_challenges pc
                                 ON pc.practical_challenge_id = a.practical_challenge_id
                               JOIN attempt_template_bindings tb ON tb.attempt_id = a.attempt_id
                               WHERE bb.challenge_id = a.practical_challenge_id AND bb.status = 'READY'
                                 AND bb.template_commit_sha = tb.template_commit_sha
                                 AND bb.tests_commit_sha = ?) AS bug_fix_baseline_ready,
                       EXISTS (SELECT 1 FROM refactoring_baselines rb JOIN practical_challenges pc2
                                 ON pc2.practical_challenge_id = a.practical_challenge_id
                               JOIN attempt_template_bindings tb2 ON tb2.attempt_id = a.attempt_id
                               WHERE rb.challenge_id = a.practical_challenge_id AND rb.status = 'READY'
                                 AND rb.tests_commit_sha = ?
                                 AND ((rb.source_hash IS NULL AND rb.template_commit_sha = tb2.template_commit_sha)
                                   OR (rb.source_hash IS NOT NULL AND rb.source_hash = tb2.refactoring_source_hash)))
                         AS refactoring_baseline_ready,
                       (a.evaluation_profile_id IS NOT NULL AND pcx.evaluation_profile_id IS NOT NULL
                         AND a.evaluation_profile_id <> pcx.evaluation_profile_id) AS profile_changed
                FROM attempts a
                JOIN practical_challenges pcx ON pcx.practical_challenge_id = a.practical_challenge_id
                LEFT JOIN sandbox_dispatch_pins p ON p.attempt_id = a.attempt_id
                LEFT JOIN attempt_published_grades g ON g.attempt_id = a.attempt_id
                WHERE a.practical_challenge_id = ? AND a.organization_id = ? AND a.submitted_sha IS NOT NULL
                ORDER BY a.creation_datetime, a.attempt_id
                """, (resultSet, row) -> toCandidateRow(resultSet), targetTestsSha, targetTestsSha,
                challengeId, organizationId);
    }

    /**
     * Reads the cohort an attempt retained, to know whether its course is closed.
     * @param attemptId the attempt
     * @return the cohort, or empty when the attempt has none
     */
    public Optional<String> findCohort(String attemptId) {
        return jdbcTemplate.query("SELECT course_cohort_id FROM attempts WHERE attempt_id = ?",
                (resultSet, row) -> resultSet.getString("course_cohort_id"), attemptId).stream()
                .filter(cohort -> cohort != null && !cohort.isBlank()).findFirst();
    }

    /**
     * Records the measurements of the deterministic criteria of a plan taken from a retest run. Only the first
     * record of a run counts, so a repeated sandbox notice changes nothing.
     * @param regradeId the re-correction the measurements belong to
     * @param itemResults the measurements as JSON, states and scores only
     * @param at when they were taken
     * @return true if this call stored them
     */
    public boolean insertPlanEvidence(UUID regradeId, String itemResults, Instant at) {
        return insertPlanEvidence(regradeId, itemResults, null, at);
    }

    /**
     * Stores the measurements of a retest run together with the aggregate facts the sandbox reported, once.
     * @param regradeId the re-correction
     * @param itemResults the measurements as JSON
     * @param facts the aggregate sandbox facts, or null when they are not known
     * @param at the instant of the record
     * @return true if this call stored them
     */
    public boolean insertPlanEvidence(UUID regradeId, String itemResults, SandboxFacts facts, Instant at) {
        return jdbcTemplate.update("""
                INSERT INTO attempt_regrade_plan_evidence (regrade_id, item_results, recorded_at,
                       sandbox_execution_id, tests_total, tests_passed, tests_timed_out)
                SELECT ?, ?, ?, COALESCE((SELECT r.sandbox_execution_id FROM attempt_regrades r
                                           WHERE r.regrade_id = ?), ?), ?, ?, ?
                WHERE NOT EXISTS (SELECT 1 FROM attempt_regrade_plan_evidence WHERE regrade_id = ?)
                """, regradeId, itemResults, Timestamp.from(at), regradeId, "retest-" + regradeId,
                facts == null ? null : facts.total(), facts == null ? null : facts.passed(),
                facts == null ? null : facts.timedOut(), regradeId) == 1;
    }

    /**
     * Reads the aggregate sandbox facts recorded for a retest run.
     * @param regradeId the re-correction
     * @return the facts, or empty when none were recorded
     */
    public Optional<RecordedFacts> findSandboxFacts(UUID regradeId) {
        return jdbcTemplate.query("""
                SELECT sandbox_execution_id, tests_total, tests_passed, tests_timed_out
                FROM attempt_regrade_plan_evidence WHERE regrade_id = ? AND tests_total IS NOT NULL
                """, (resultSet, row) -> new RecordedFacts(resultSet.getString("sandbox_execution_id"),
                new SandboxFacts(resultSet.getInt("tests_total"), resultSet.getInt("tests_passed"),
                        resultSet.getInt("tests_timed_out"))), regradeId).stream().findFirst();
    }

    /**
     * Records the run that scores the AI criteria of an item again and who authorized the spend. Only the first
     * record of an item counts.
     * @param itemId the item
     * @param planRunId the retest run
     * @param authorizedBy the professor who authorized the spend
     * @param at the instant of the authorization
     * @return true if this call stored it
     */
    public boolean markAiAuthorized(UUID itemId, UUID planRunId, String authorizedBy, Instant at) {
        return jdbcTemplate.update("""
                UPDATE challenge_retest_items SET plan_run_id = ?, ai_authorized_by = ?, ai_authorized_at = ?
                WHERE item_id = ? AND plan_run_id IS NULL
                """, planRunId, authorizedBy, Timestamp.from(at), itemId) == 1;
    }

    /**
     * Reads the measurements recorded for a retest run.
     * @param regradeId the re-correction
     * @return the measurements as JSON, or empty when none were recorded
     */
    public Optional<String> findPlanEvidence(UUID regradeId) {
        return jdbcTemplate.query("SELECT item_results FROM attempt_regrade_plan_evidence WHERE regrade_id = ?",
                (resultSet, row) -> resultSet.getString("item_results"), regradeId).stream().findFirst();
    }

    /**
     * Stores whether the mandatory condition of the challenge type held for a retest run, once. A value already
     * recorded is never replaced, so a repeated notice changes nothing.
     * @param regradeId the re-correction
     * @param met whether the condition held
     * @return true if this call stored it
     */
    public boolean recordPlanEvidenceTypeGate(UUID regradeId, boolean met) {
        return jdbcTemplate.update("UPDATE attempt_regrade_plan_evidence SET type_gate_met = ?"
                + " WHERE regrade_id = ? AND type_gate_met IS NULL", met, regradeId) == 1;
    }

    /**
     * Reads whether the mandatory condition of the challenge type held for a retest run.
     * @param regradeId the re-correction
     * @return the outcome, or empty when none was recorded
     */
    public Optional<Boolean> findPlanEvidenceTypeGate(UUID regradeId) {
        return jdbcTemplate.query("SELECT type_gate_met FROM attempt_regrade_plan_evidence"
                + " WHERE regrade_id = ? AND type_gate_met IS NOT NULL",
                (resultSet, row) -> resultSet.getBoolean("type_gate_met"), regradeId).stream().findFirst();
    }

    /**
     * Reads the original plan of an attempt graded by a global plan: its document and the run that published it.
     * @param attemptId the attempt
     * @return the plan facts, or empty when the attempt has no published plan grade
     */
    public Optional<PlanFacts> findPlanFacts(String attemptId) {
        return jdbcTemplate.query("""
                SELECT v.document_content, p.run_id
                FROM grading_plan_attempt_pins pin
                JOIN grading_plan_versions v ON v.plan_version_id = pin.plan_version_id
                JOIN grading_plan_publications p ON p.attempt_id = pin.attempt_id
                WHERE pin.attempt_id = ?
                """, (resultSet, row) -> new PlanFacts(resultSet.getString("document_content"),
                resultSet.getObject("run_id", UUID.class)), attemptId).stream().findFirst();
    }

    /**
     * Reads the pinned plan of an attempt, published or not, to know its language.
     * @param attemptId the attempt
     * @return the plan document, or empty when the attempt is not pinned to a plan
     */
    public Optional<String> findPlanDocument(String attemptId) {
        return jdbcTemplate.query("""
                SELECT v.document_content FROM grading_plan_attempt_pins pin
                JOIN grading_plan_versions v ON v.plan_version_id = pin.plan_version_id
                WHERE pin.attempt_id = ?
                """, (resultSet, row) -> resultSet.getString("document_content"), attemptId).stream().findFirst();
    }

    /**
     * Reads the accepted state of every criterion of a run.
     * @param runId the run of the original plan
     * @return one entry per criterion
     */
    public List<PlanRunItem> findPlanRunItems(UUID runId) {
        return jdbcTemplate.query("SELECT item_id, state, score FROM grading_plan_run_items WHERE run_id = ?",
                (resultSet, row) -> new PlanRunItem(resultSet.getString("item_id"), resultSet.getString("state"),
                        resultSet.getBigDecimal("score")), runId);
    }

    /**
     * Counts the retests that changed the grade of an attempt and tells when the latest one was confirmed.
     * An item counts as soon as its new grade was appended, whether or not the rest of its batch is settled: the
     * grade is already revised for the student, so a confirmation that stopped half way must not hide it.
     * @param attemptId the attempt
     * @return when the newest applied retest was confirmed and how many were applied, empty when none was
     */
    public Optional<AppliedReviews> findAppliedReviews(String attemptId) {
        return jdbcTemplate.query("""
                SELECT MAX(j.confirmed_at) AS latest, COUNT(*) AS total,
                       (SELECT b3.rubric_mode FROM challenge_retest_items i3
                          JOIN challenge_retest_batches b3 ON b3.batch_id = i3.batch_id
                          JOIN attempt_grade_adjustments j3 ON j3.id = i3.adjustment_id
                         WHERE i3.attempt_id = ? AND i3.status = 'APPLIED'
                         ORDER BY j3.confirmed_at DESC LIMIT 1) AS latest_rubric_mode
                FROM challenge_retest_items i JOIN attempt_grade_adjustments j ON j.id = i.adjustment_id
                WHERE i.attempt_id = ? AND i.status = 'APPLIED'
                """, (resultSet, row) -> resultSet.getInt("total") == 0 ? null
                : new AppliedReviews(resultSet.getTimestamp("latest").toInstant(), resultSet.getInt("total"),
                        RetestRubricMode.CURRENT.name().equals(resultSet.getString("latest_rubric_mode"))),
                attemptId, attemptId).stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Stores the references a retest run of a bug-fixing attempt is graded with. Only the first record of a run
     * counts.
     * @param regradeId the re-correction
     * @param references the template, tests and baseline of the run
     */
    public void insertBugFixReferences(UUID regradeId, BugFixEvaluationReferences references) {
        insertReferences(regradeId, BUG_FIX, references.templateSha(), references.testsSha(), references.baselineId());
    }

    /**
     * Stores the references a retest run of a refactoring attempt is graded with. Only the first record of a run
     * counts.
     * @param regradeId the re-correction
     * @param references the template, tests and baseline of the run
     */
    public void insertRefactoringReferences(UUID regradeId, RefactoringEvaluationReferences references) {
        insertReferences(regradeId, REFACTORING, references.templateSha(), references.testsSha(),
                references.baselineId());
    }

    private void insertReferences(UUID regradeId, String kind, String templateSha, String testsSha,
            String baselineId) {
        jdbcTemplate.update("""
                INSERT INTO attempt_regrade_references (regrade_id, kind, template_sha, tests_sha, baseline_id)
                SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM attempt_regrade_references WHERE regrade_id = ?)
                """, regradeId, kind, templateSha, testsSha, UUID.fromString(baselineId), regradeId);
    }

    /**
     * Reads the references stored for a retest run.
     * @param regradeId the re-correction
     * @return the references, or empty when the run uses the ones pinned to the attempt
     */
    public Optional<BugFixEvaluationReferences> findBugFixReferences(UUID regradeId) {
        return jdbcTemplate.query(REFERENCES_OF_KIND, (resultSet, row) -> new BugFixEvaluationReferences(
                resultSet.getString("template_sha"), resultSet.getString("tests_sha"),
                resultSet.getObject("baseline_id", UUID.class).toString()), regradeId, BUG_FIX).stream().findFirst();
    }

    /**
     * Reads the refactoring references stored for a retest run.
     * @param regradeId the re-correction
     * @return the references, or empty when the run uses the ones pinned to the attempt
     */
    public Optional<RefactoringEvaluationReferences> findRefactoringReferences(UUID regradeId) {
        return jdbcTemplate.query(REFERENCES_OF_KIND, (resultSet, row) -> new RefactoringEvaluationReferences(
                resultSet.getString("template_sha"), resultSet.getString("tests_sha"),
                resultSet.getObject("baseline_id", UUID.class).toString()), regradeId, REFACTORING).stream()
                .findFirst();
    }

    /**
     * Stores the rubric a retest run is graded with when it is not the one pinned to the attempt. Only the first
     * record of a run counts.
     * @param regradeId the re-correction
     * @param evaluationProfileId the rubric of the run
     */
    public void insertProfile(UUID regradeId, UUID evaluationProfileId) {
        jdbcTemplate.update("""
                INSERT INTO attempt_regrade_profiles (regrade_id, evaluation_profile_id)
                SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM attempt_regrade_profiles WHERE regrade_id = ?)
                """, regradeId, evaluationProfileId, regradeId);
    }

    /**
     * Reads the rubric stored for a retest run.
     * @param regradeId the re-correction
     * @return the rubric, or empty when the run uses the one pinned to the attempt
     */
    public Optional<UUID> findProfile(UUID regradeId) {
        return jdbcTemplate.query("SELECT evaluation_profile_id FROM attempt_regrade_profiles WHERE regrade_id = ?",
                (resultSet, row) -> resultSet.getObject("evaluation_profile_id", UUID.class), regradeId).stream()
                .findFirst();
    }

    private Optional<RetestItem> findItem(UUID itemId) {
        return jdbcTemplate.query(SELECT_ITEM + " WHERE i.item_id = ?",
                (resultSet, row) -> toItem(resultSet), itemId).stream().findFirst();
    }

    /**
     * Reads the retest item a re-correction belongs to, for the consumer that follows a run to its end.
     * @param regradeId the re-correction
     * @return the item, or empty when the run is not a retest
     */
    public Optional<RetestItem> findItemByRegrade(UUID regradeId) {
        return jdbcTemplate.query(SELECT_ITEM + " WHERE i.regrade_id = ?",
                (resultSet, row) -> toItem(resultSet), regradeId).stream().findFirst();
    }

    private static RetestBatch toBatch(ResultSet resultSet) throws SQLException {
        Timestamp confirmedAt = resultSet.getTimestamp("confirmed_at");
        return new RetestBatch(resultSet.getObject("batch_id", UUID.class),
                resultSet.getObject("organization_id", UUID.class), resultSet.getString("challenge_id"),
                resultSet.getString("tests_sha"), resultSet.getString("reason"),
                resultSet.getString("requested_by"), resultSet.getTimestamp("requested_at").toInstant(),
                resultSet.getString("idempotency_key"), resultSet.getString("request_hash"),
                RetestLlmPolicy.valueOf(resultSet.getString("llm_policy")),
                RetestRubricMode.valueOf(resultSet.getString("rubric_mode")), resultSet.getString("confirmed_by"),
                confirmedAt == null ? null : confirmedAt.toInstant());
    }

    private static RetestItem toItem(ResultSet resultSet) throws SQLException {
        String reason = resultSet.getString("reason_code");
        int revision = resultSet.getInt("previous_revision");
        Integer previousRevision = resultSet.wasNull() ? null : revision;
        return new RetestItem(resultSet.getObject("item_id", UUID.class),
                resultSet.getObject("batch_id", UUID.class), resultSet.getObject("organization_id", UUID.class),
                resultSet.getString("attempt_id"), RetestGradingKind.valueOf(resultSet.getString("grading_kind")),
                RetestItemStatus.valueOf(resultSet.getString("status")), reason == null ? null : RetestReasonCode.valueOf(reason),
                resultSet.getBigDecimal("previous_quality"), previousRevision,
                resultSet.getObject("regrade_id", UUID.class), resultSet.getObject("correction_id", UUID.class),
                resultSet.getObject("adjustment_id", UUID.class), resultSet.getObject("plan_run_id", UUID.class),
                resultSet.getTimestamp("ai_authorized_at") != null);
    }

    private static RetestItemView toView(ResultSet resultSet) throws SQLException {
        String regradeStatus = resultSet.getString("regrade_status");
        int ordinal = resultSet.getInt("attempt_ordinal");
        Integer attemptOrdinal = resultSet.wasNull() ? null : ordinal;
        Timestamp submittedAt = resultSet.getTimestamp("submitted_at");
        return new RetestItemView(toItem(resultSet), regradeStatus == null ? null
                : RegradeStatus.valueOf(regradeStatus), resultSet.getBigDecimal("regrade_quality"),
                resultSet.getString("regrade_error"), resultSet.getBigDecimal("plan_publication_quality"),
                resultSet.getString("correction_status"), resultSet.getBigDecimal("correction_quality"), null,
                resultSet.getString("failure_detail"), attemptOrdinal,
                submittedAt == null ? null : submittedAt.toInstant());
    }

    private static CandidateRow toCandidateRow(ResultSet resultSet) throws SQLException {
        int revision = resultSet.getInt("adjusted_revision");
        Integer adjustedRevision = resultSet.wasNull() ? null : revision;
        int ordinal = resultSet.getInt("attempt_ordinal");
        Integer attemptOrdinal = resultSet.wasNull() ? null : ordinal;
        Timestamp submittedAt = resultSet.getTimestamp("submission_datetime");
        return new CandidateRow(resultSet.getString("attempt_id"), resultSet.getString("student_id"),
                resultSet.getString("course_cohort_id"), resultSet.getString("submitted_sha"),
                resultSet.getString("grading_evaluator"), resultSet.getBoolean("plan_owned"),
                resultSet.getString("answer_source"), resultSet.getString("tests_sha_used"),
                resultSet.getBigDecimal("published_quality"), adjustedRevision,
                resultSet.getBigDecimal("adjusted_quality"), resultSet.getBoolean("plan_pinned"),
                resultSet.getString("latest_correction_status"), resultSet.getBoolean("bug_fix_baseline_ready"),
                resultSet.getBoolean("refactoring_baseline_ready"), resultSet.getBoolean("profile_changed"),
                resultSet.getBoolean("retest_adjusted"), attemptOrdinal,
                submittedAt == null ? null : submittedAt.toInstant());
    }

    /**
     * The facts of one submitted attempt, as the database holds them.
     *
     * @param attemptId the attempt
     * @param studentId the student, or null
     * @param courseCohortId the cohort, or null
     * @param submittedSha the frozen submission
     * @param gradingEvaluator who owns the grade, as stored
     * @param planOwned whether a global plan owns the criteria
     * @param answerSource where the answer lives, as stored
     * @param testsShaUsed the tests commit the attempt was last graded against: the one of its newest confirmed
     *        retest, or the one the first dispatch was pinned to when no retest was confirmed
     * @param publishedQuality the first graded correction announced to the Motor, or null
     * @param adjustedRevision the newest grade revision, or null when none
     * @param adjustedQuality the grade of that revision, or null
     * @param planPinned whether the attempt is pinned to a global grading plan
     * @param latestCorrectionStatus the state of its newest correction, or null when it has none
     * @param bugFixBaselineReady whether a ready bug-fixing baseline exists for the template the attempt started
     *        from and the tests the challenge has now
     * @param refactoringBaselineReady whether a ready refactoring baseline exists for the starter of the attempt and
     *        the tests the challenge has now
     * @param profileChanged whether the challenge has another rubric than the one pinned to the attempt
     * @param retestAdjusted whether the newest grade revision was appended by a retest, not by a professor
     * @param attemptOrdinal the ordinal of the attempt among the attempts of its student in the challenge, or null
     * @param submittedAt when the attempt was submitted, or null when it has no submission instant
     */
    public record CandidateRow(String attemptId, String studentId, String courseCohortId, String submittedSha,
            String gradingEvaluator, boolean planOwned, String answerSource, String testsShaUsed,
            BigDecimal publishedQuality, Integer adjustedRevision, BigDecimal adjustedQuality, boolean planPinned,
            String latestCorrectionStatus, boolean bugFixBaselineReady,
            boolean refactoringBaselineReady, boolean profileChanged, boolean retestAdjusted,
            Integer attemptOrdinal, Instant submittedAt) {

        /**
         * Tells whether a professor, not a retest, set the newest grade revision.
         *
         * @return true when the attempt has a revision and the newest one is not from a retest
         */
        public boolean professorAdjusted() {
            return adjustedRevision != null && !retestAdjusted;
        }
    }

    /**
     * What a sandbox run reported, in aggregate.
     *
     * @param total how many test cases the run reported
     * @param passed how many passed
     * @param timedOut how many timed out
     */
    public record SandboxFacts(int total, int passed, int timedOut) {
    }

    /**
     * The aggregate facts of a re-correction together with the run that produced them.
     *
     * @param sandboxExecutionId the sandbox execution, or a stand-in for a local run
     * @param facts the aggregate facts
     */
    public record RecordedFacts(String sandboxExecutionId, SandboxFacts facts) {
    }

    /**
     * The retests that changed the grade of an attempt.
     *
     * @param latest when the newest one was confirmed
     * @param total how many were applied
     * @param rubricChanged whether the newest one graded with the current rubric of the challenge
     */
    public record AppliedReviews(Instant latest, int total, boolean rubricChanged) {
    }

    /**
     * The original plan of an attempt.
     *
     * @param documentContent the plan document as JSON
     * @param runId the run that published the original grade
     */
    public record PlanFacts(String documentContent, UUID runId) {
    }

    /**
     * The accepted state of one criterion of a run.
     *
     * @param itemId the criterion
     * @param state its state, as stored
     * @param score its accepted score, or null when it has none
     */
    public record PlanRunItem(String itemId, String state, BigDecimal score) {
    }
}
