package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CaptureDisabledEvidence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the grade adjustments. Revisions are unique per attempt and the rows are sealed
 * by the trigger of V59; the service serializes the writers of one attempt before it reads the
 * next revision.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AttemptGradeAdjustmentRepository {

    /** Select prefix for adjustment queries. */
    private static final String SELECT_ADJUSTMENTS = """
            SELECT id, attempt_id, grade_revision, previous_quality, quality, reason, performed_by, confirmed_at,
                correction_id, code_review_id, origin, recalculation_id, minimums_waived,
                required_minimums_met, criteria_revision
            FROM attempt_grade_adjustments
            """;

    /** Select prefix for criterion snapshot queries. */
    private static final String SELECT_CRITERIA = """
            SELECT adjustment_id, criterion_id, label, kind, weight, effective_weight, score, contribution,
                minimum, minimum_met, not_applicable, edited, source, capped
            FROM attempt_grade_adjustment_criteria
            """;

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the repository.
     * @param adjustmentJdbcTemplate datasource JDBC operations
     */
    public AttemptGradeAdjustmentRepository(JdbcTemplate adjustmentJdbcTemplate) {
        this.jdbcTemplate = adjustmentJdbcTemplate;
    }

    /**
     * Takes the transaction-scoped lock of one attempt, so that concurrent adjustments of the same
     * attempt run one after another and each reads the revision the previous one committed.
     * @param attemptId the attempt
     */
    public void lockAttempt(String attemptId) {
        jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", attemptId);
    }

    /**
     * Reads the revision the next adjustment of the attempt creates.
     * @param attemptId the attempt
     * @return two when there is no adjustment yet, otherwise the highest revision plus one
     */
    public int nextRevision(String attemptId) {
        Integer next = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(grade_revision), 1) + 1"
                + " FROM attempt_grade_adjustments WHERE attempt_id = ?", Integer.class, attemptId);
        return next == null ? 2 : next;
    }

    /**
     * Reads the newest adjustment of an attempt, including its criterion or dimension snapshot rows.
     * @param attemptId the attempt
     * @return the adjustment with the highest revision, or empty when there is none
     */
    public Optional<GradeAdjustment> findLatest(String attemptId) {
        return jdbcTemplate.query(SELECT_ADJUSTMENTS
                + " WHERE attempt_id = ? ORDER BY grade_revision DESC LIMIT 1",
                (resultSet, rowNumber) -> toAdjustment(resultSet, List.of()), attemptId).stream()
                .findFirst()
                .map(adjustment -> withCriteria(adjustment, findCriteria(adjustment.adjustmentId())));
    }

    /**
     * Reads the newest criterion-based adjustment of an attempt ({@code criteria_revision = true}),
     * including its criterion or dimension snapshot rows.
     * @param attemptId the attempt
     * @return the newest criterion revision, or empty when none exists
     */
    public Optional<GradeAdjustment> findLatestCriteriaRevision(String attemptId) {
        return jdbcTemplate.query(SELECT_ADJUSTMENTS
                + " WHERE attempt_id = ? AND criteria_revision = true ORDER BY grade_revision DESC LIMIT 1",
                (resultSet, rowNumber) -> toAdjustment(resultSet, List.of()), attemptId).stream()
                .findFirst()
                .map(adjustment -> withCriteria(adjustment, findCriteria(adjustment.adjustmentId())));
    }

    /**
     * Reads how the Motor grades an attempt, as it sent the mode when it opened the attempt.
     * @param attemptId the attempt
     * @return the mode in upper case, or empty when the attempt does not exist or its mode is unknown
     */
    public Optional<String> findGradingMode(String attemptId) {
        return jdbcTemplate.query("SELECT grading_mode FROM attempts WHERE attempt_id = ?",
                (resultSet, rowNumber) -> resultSet.getString(1), attemptId).stream()
                .filter(mode -> mode != null && !mode.isBlank()).findFirst();
    }

    /**
     * Reads the first graded correction of an attempt that was announced to the Motor (V85), the base of
     * revision 2.
     * @param attemptId the attempt
     * @return the announced grade, correction, status and minimum fact, or empty when no graded correction was
     *         announced
     */
    public Optional<PublishedGrade> findPublishedGrade(String attemptId) {
        return jdbcTemplate.query("SELECT quality, correction_id, status, required_minimums_met FROM"
                + " attempt_published_grades WHERE attempt_id = ?", (resultSet, rowNumber) -> new PublishedGrade(
                        resultSet.getBigDecimal("quality"), resultSet.getObject("correction_id", UUID.class),
                        resultSet.getString("status"), resultSet.getObject("required_minimums_met", Boolean.class)),
                attemptId).stream().findFirst();
    }

    /**
     * Tells whether the attempt already has a revision appended by the integrity sanction, whether or not a
     * professor reverted it later.
     * @param attemptId the attempt
     * @return true when an INTEGRITY revision exists
     */
    public boolean hasIntegrityRevision(String attemptId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT EXISTS (SELECT 1 FROM"
                + " attempt_grade_adjustments WHERE attempt_id = ? AND origin = 'INTEGRITY')", Boolean.class, attemptId));
    }

    /**
     * Finds the attempts the integrity sanction applies to: a firm capture-disabled event, a grade announced to
     * the Motor, a mode the platform adjusts and no INTEGRITY revision yet. Each row carries the organization
     * of its attempt; nothing here joins across organizations.
     * @param limit most candidates to return
     * @return the candidates with the first firm event of each
     */
    public List<SanctionCandidate> findSanctionCandidates(int limit) {
        return jdbcTemplate.query("""
                SELECT a.attempt_id AS attempt_id, a.organization_id AS organization_id,
                       ev.reason AS reason, ev.server_ts AS server_ts
                  FROM attempts a
                  JOIN LATERAL (
                        SELECT e.payload ->> 'reason' AS reason, e.server_ts AS server_ts
                          FROM assessment_events e
                          JOIN assessment_sessions s ON s.session_id = e.session_id
                         WHERE s.attempt_id = a.attempt_id
                           AND e.event_type = 'CAPTURE_INTERRUPTED'
                           AND e.payload ->> 'component' = 'ide-capture-extension'
                           AND e.payload ->> 'reason' = 'extension-disabled'
                           AND EXISTS (SELECT 1 FROM assessment_consents c
                                        WHERE c.session_id = e.session_id
                                          AND c.consent_version ~ '^[0-9]+$'
                                          AND CAST(c.consent_version AS integer) >= ?)
                         ORDER BY e.server_ts, e.seq
                         LIMIT 1) ev ON TRUE
                 WHERE COALESCE(UPPER(a.grading_mode), '') NOT IN ('MANUAL', 'MIXED')
                   AND EXISTS (SELECT 1 FROM attempt_published_grades p WHERE p.attempt_id = a.attempt_id)
                   AND NOT EXISTS (SELECT 1 FROM attempt_grade_adjustments g
                                    WHERE g.attempt_id = a.attempt_id AND g.origin = 'INTEGRITY')
                 ORDER BY ev.server_ts
                 LIMIT ?
                """, (resultSet, rowNumber) -> new SanctionCandidate(resultSet.getString("attempt_id"),
                        resultSet.getObject("organization_id", UUID.class), resultSet.getString("reason"),
                        resultSet.getTimestamp("server_ts").toInstant()),
                CaptureDisabledEvidence.SANCTION_CONSENT_VERSION, limit);
    }

    /**
     * An attempt the integrity sanction applies to.
     *
     * @param attemptId the attempt
     * @param organizationId the organization that owns the attempt
     * @param reason the reason of its first firm capture-disabled event
     * @param at when the server stored that event
     */
    public record SanctionCandidate(String attemptId, UUID organizationId, String reason, java.time.Instant at) {
    }

    /**
     * Distinguishes original plan routing from legacy internal correction history.
     * @param attemptId owning attempt
     * @return whether internal correction rows are component evidence only
     */
    public boolean planPinned(String attemptId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM grading_plan_attempt_pins WHERE attempt_id=?)", Boolean.class, attemptId));
    }

    /**
     * Resolves a real published global owner, never an unfinished run or component.
     * @param attemptId owning attempt
     * @return stable academic identity
     */
    public Optional<UUID> findPlanPublication(String attemptId) {
        return jdbcTemplate.query("SELECT p.run_id FROM grading_plan_publications p JOIN llm_grading_feedback f "
                + "ON f.plan_run_id=p.run_id AND f.attempt_id=p.attempt_id WHERE p.attempt_id=?",
                (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class), attemptId).stream().findFirst();
    }

    /**
     * Resolves the correction a plan attempt was closed with when its delivery did not compile. The plan
     * compilation closure produces no run and no publication: it announces the student's NO_COMPILE correction
     * to the Motor as 0.00, and that correction is the base the attempt is adjusted from. Any other NO_COMPILE
     * (an environment failure, an evidence-only row) or an attempt that owns a plan run is not a closure.
     * @param attemptId owning attempt
     * @return the announced NO_COMPILE correction, or empty when the attempt was not closed that way
     */
    public Optional<UUID> findPlanCompilationClosure(String attemptId) {
        return jdbcTemplate.query("""
                SELECT g.correction_id FROM attempt_published_grades g
                  JOIN engine_corrections c ON c.engine_correction_id = g.correction_id AND c.attempt_id = g.attempt_id
                 WHERE g.attempt_id = ? AND g.status = 'NO_COMPILE' AND c.status = 'NO_COMPILE'
                   AND c.reason = 'STUDENT_NO_COMPILE' AND NOT c.evidence_only
                   AND NOT EXISTS (SELECT 1 FROM grading_plan_runs r WHERE r.attempt_id = g.attempt_id)
                """, (resultSet, rowNumber) -> resultSet.getObject(1, UUID.class), attemptId).stream().findFirst();
    }

    /**
     * Reads every adjustment of an attempt, newest first, with its criterion or dimension snapshot rows.
     * @param attemptId the attempt
     * @return the adjustments
     */
    public List<GradeAdjustment> findAll(String attemptId) {
        List<GradeAdjustment> parents = jdbcTemplate.query(SELECT_ADJUSTMENTS
                + " WHERE attempt_id = ? ORDER BY grade_revision DESC",
                (resultSet, rowNumber) -> toAdjustment(resultSet, List.of()), attemptId);
        if (parents.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<GradeAdjustmentCriterion>> criteriaByAdjustment = findCriteriaByAttempt(attemptId);
        return parents.stream()
                .map(parent -> withCriteria(parent, criteriaByAdjustment.getOrDefault(parent.adjustmentId(), List.of())))
                .toList();
    }

    /**
     * Inserts an adjustment and its criterion or dimension snapshot rows in the caller's transaction.
     * @param adjustment the adjustment, already validated
     */
    public void insert(GradeAdjustment adjustment) {
        jdbcTemplate.update("""
                INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality, quality,
                    reason, performed_by, confirmed_at, correction_id, code_review_id, origin, recalculation_id,
                    minimums_waived, required_minimums_met, criteria_revision)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, adjustment.adjustmentId(), adjustment.attemptId(), adjustment.gradeRevision(),
                adjustment.previousQuality(), adjustment.quality(), adjustment.reason(), adjustment.performedBy(),
                Timestamp.from(adjustment.confirmedAt()), adjustment.correctionId(), adjustment.codeReviewId(),
                adjustment.origin().name(), adjustment.recalculationId(), adjustment.minimumsWaived(),
                adjustment.requiredMinimumsMet(), adjustment.criteriaRevision());
        if (!adjustment.criteria().isEmpty()) {
            insertCriteria(adjustment.adjustmentId(), adjustment.criteria());
        }
    }

    /**
     * Tells whether a code review is published and belongs to the attempt.
     * @param attemptId the attempt
     * @param reviewId the review
     * @return true when the review is a published round of the attempt
     */
    public boolean isPublishedReviewOf(String attemptId, UUID reviewId) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM attempt_code_reviews"
                + " WHERE review_id = ? AND attempt_id = ? AND state = 'PUBLISHED'", Integer.class, reviewId, attemptId);
        return count != null && count > 0;
    }

    private List<GradeAdjustmentCriterion> findCriteria(UUID adjustmentId) {
        return jdbcTemplate.query(SELECT_CRITERIA + " WHERE adjustment_id = ? ORDER BY criterion_id ASC",
                (resultSet, rowNumber) -> toCriterion(resultSet), adjustmentId);
    }

    private Map<UUID, List<GradeAdjustmentCriterion>> findCriteriaByAttempt(String attemptId) {
        Map<UUID, List<GradeAdjustmentCriterion>> grouped = new HashMap<>();
        jdbcTemplate.query("""
                SELECT c.adjustment_id, c.criterion_id, c.label, c.kind, c.weight, c.effective_weight, c.score,
                       c.contribution, c.minimum, c.minimum_met, c.not_applicable, c.edited, c.source, c.capped
                  FROM attempt_grade_adjustment_criteria c
                  JOIN attempt_grade_adjustments a ON a.id = c.adjustment_id
                 WHERE a.attempt_id = ?
                 ORDER BY c.adjustment_id ASC, c.criterion_id ASC
                """, resultSet -> {
            UUID adjustmentId = resultSet.getObject("adjustment_id", UUID.class);
            grouped.computeIfAbsent(adjustmentId, ignored -> new ArrayList<>()).add(toCriterion(resultSet));
        }, attemptId);
        return grouped;
    }

    private void insertCriteria(UUID adjustmentId, List<GradeAdjustmentCriterion> criteria) {
        String sql = """
                INSERT INTO attempt_grade_adjustment_criteria (adjustment_id, criterion_id, label, kind, weight,
                    effective_weight, score, contribution, minimum, minimum_met, not_applicable, edited, source,
                    capped)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        jdbcTemplate.batchUpdate(sql, criteria, criteria.size(),
                (ps, criterion) -> bindCriterion(ps, adjustmentId, criterion));
    }

    private static void bindCriterion(PreparedStatement ps, UUID adjustmentId, GradeAdjustmentCriterion criterion)
            throws SQLException {
        int idx = 1;
        ps.setObject(idx++, adjustmentId);
        ps.setString(idx++, criterion.criterionId());
        setNullableString(ps, idx++, criterion.label());
        ps.setString(idx++, criterion.kind().name());
        ps.setBigDecimal(idx++, criterion.weight());
        ps.setBigDecimal(idx++, criterion.effectiveWeight());
        ps.setBigDecimal(idx++, criterion.score());
        ps.setBigDecimal(idx++, criterion.contribution());
        setNullableDecimal(ps, idx++, criterion.minimum());
        setNullableBoolean(ps, idx++, criterion.minimumMet());
        ps.setBoolean(idx++, criterion.notApplicable());
        ps.setBoolean(idx++, criterion.edited());
        setNullableString(ps, idx++, criterion.source());
        setNullableBoolean(ps, idx, criterion.capped());
    }

    private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static void setNullableDecimal(PreparedStatement ps, int index, BigDecimal value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.NUMERIC);
        } else {
            ps.setBigDecimal(index, value);
        }
    }

    private static void setNullableBoolean(PreparedStatement ps, int index, Boolean value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BOOLEAN);
        } else {
            ps.setBoolean(index, value);
        }
    }

    private static GradeAdjustment withCriteria(GradeAdjustment parent, List<GradeAdjustmentCriterion> criteria) {
        return new GradeAdjustment(parent.adjustmentId(), parent.attemptId(), parent.gradeRevision(),
                parent.previousQuality(), parent.quality(), parent.reason(), parent.performedBy(),
                parent.confirmedAt(), parent.correctionId(), parent.codeReviewId(), parent.origin(),
                parent.recalculationId(), parent.minimumsWaived(), parent.requiredMinimumsMet(),
                parent.criteriaRevision(), criteria);
    }

    private static GradeAdjustment toAdjustment(ResultSet resultSet, List<GradeAdjustmentCriterion> criteria)
            throws SQLException {
        return new GradeAdjustment(resultSet.getObject("id", UUID.class), resultSet.getString("attempt_id"),
                resultSet.getInt("grade_revision"), resultSet.getBigDecimal("previous_quality"),
                resultSet.getBigDecimal("quality"), resultSet.getString("reason"),
                resultSet.getString("performed_by"), resultSet.getTimestamp("confirmed_at").toInstant(),
                resultSet.getObject("correction_id", UUID.class), resultSet.getObject("code_review_id", UUID.class),
                GradeAdjustmentOrigin.valueOf(resultSet.getString("origin")),
                resultSet.getObject("recalculation_id", UUID.class), resultSet.getBoolean("minimums_waived"),
                resultSet.getObject("required_minimums_met", Boolean.class),
                resultSet.getBoolean("criteria_revision"), criteria);
    }

    private static GradeAdjustmentCriterion toCriterion(ResultSet resultSet) throws SQLException {
        return new GradeAdjustmentCriterion(
                GradeAdjustmentKind.valueOf(resultSet.getString("kind")),
                resultSet.getString("criterion_id"),
                resultSet.getString("label"),
                resultSet.getBigDecimal("weight"),
                resultSet.getBigDecimal("effective_weight"),
                resultSet.getBigDecimal("score"),
                resultSet.getBigDecimal("contribution"),
                resultSet.getBigDecimal("minimum"),
                resultSet.getObject("minimum_met", Boolean.class),
                resultSet.getBoolean("not_applicable"),
                resultSet.getBoolean("edited"),
                resultSet.getString("source"),
                resultSet.getObject("capped", Boolean.class));
    }

    /**
     * The first graded correction of an attempt announced to the Motor.
     *
     * @param quality the announced grade, 0.00 for {@code NO_COMPILE}
     * @param correctionId the announced correction, or null when the grade has no correction row
     * @param status the announced status, {@code COMPLETED} or {@code NO_COMPILE}
     * @param requiredMinimumsMet the announced global plan fact, or null when no fact was announced
     */
    public record PublishedGrade(BigDecimal quality, UUID correctionId, String status, Boolean requiredMinimumsMet) {
    }
}
