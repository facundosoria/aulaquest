package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapCause;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

/**
 * PostgreSQL adapter of the V16 gap tables. It only inserts and reads: the database triggers reject
 * any update or delete, and duplicate detections are absorbed by the unique indexes
 * ({@code ON CONFLICT DO NOTHING}), so repeated sweeps stay idempotent.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class JdbcGapRepositoryAdapter implements GapRepositoryPort {

    /** Selection of the columns of a gap row. */
    private static final String SELECT_GAP =
            "SELECT g.gap_id, g.session_id, g.kind, g.from_seq, g.to_seq, g.from_at, g.to_at, g.cause, g.detected_at";

    /** Selection of the reconciliation rows. */
    private static final String SELECT_RECONCILIATIONS = "SELECT reconciliation_id, gap_id, batch_id, outcome, "
            + "recovered_from_seq, recovered_to_seq, recorded_at FROM assessment_gap_reconciliations";

    /** Maps a gap row. */
    private static final RowMapper<AssessmentGap> GAP_MAPPER = (row, rowNumber) -> mapGap(row);

    /** Maps a gap row plus its {@code recovered} flag. */
    private static final RowMapper<TrackedGap> TRACKED_MAPPER = (row, rowNumber) -> new TrackedGap(mapGap(row),
            GapStatus.derive(row.getBoolean("recovered") ? Set.of(ReconciliationOutcome.RECOVERED) : Set.of()));

    /** Maps a reconciliation row. */
    private static final RowMapper<GapReconciliation> RECONCILIATION_MAPPER = (row, rowNumber) ->
            new GapReconciliation(
                    row.getObject("reconciliation_id", UUID.class),
                    row.getObject("gap_id", UUID.class),
                    row.getObject("batch_id", UUID.class),
                    ReconciliationOutcome.valueOf(row.getString("outcome")),
                    seqRange(row, "recovered_from_seq", "recovered_to_seq"),
                    row.getTimestamp("recorded_at").toInstant());

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the adapter.
     *
     * @param gapJdbcTemplate shared datasource JDBC operations
     */
    public JdbcGapRepositoryAdapter(JdbcTemplate gapJdbcTemplate) {
        this.jdbcTemplate = gapJdbcTemplate;
    }

    /** {@inheritDoc} */
    @Override
    public boolean recordIfAbsent(AssessmentGap gap) {
        SeqRange range = gap.seqRange();
        SilenceInterval silence = gap.silence();
        int inserted = jdbcTemplate.update("""
                INSERT INTO assessment_gaps (gap_id, session_id, kind, from_seq, to_seq, from_at, to_at,
                    cause, detected_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, gap.id(), gap.sessionId(), gap.kind().name(),
                range == null ? null : range.from(), range == null ? null : range.to(),
                silence == null ? null : Timestamp.from(silence.from()),
                silence == null ? null : Timestamp.from(silence.to()),
                gap.cause().name(), Timestamp.from(gap.detectedAt()));
        return inserted == 1;
    }

    /** {@inheritDoc} */
    @Override
    public Optional<AssessmentGap> findById(UUID gapId) {
        return jdbcTemplate.query(SELECT_GAP + " FROM assessment_gaps g WHERE g.gap_id = ?",
                GAP_MAPPER, gapId).stream().findFirst();
    }

    /** {@inheritDoc} */
    @Override
    public List<TrackedGap> findBySession(UUID sessionId) {
        return jdbcTemplate.query(SELECT_GAP + """
                , EXISTS (SELECT 1 FROM assessment_gap_reconciliations r
                          WHERE r.gap_id = g.gap_id AND r.outcome = 'RECOVERED') AS recovered
                FROM assessment_gaps g
                WHERE g.session_id = ?
                ORDER BY g.detected_at, g.gap_id
                """, TRACKED_MAPPER, sessionId);
    }

    /** {@inheritDoc} */
    @Override
    public GapReconciliation appendReconciliation(GapReconciliation reconciliation) {
        SeqRange recovered = reconciliation.recovered();
        jdbcTemplate.update("""
                INSERT INTO assessment_gap_reconciliations (reconciliation_id, gap_id, batch_id, outcome,
                    recovered_from_seq, recovered_to_seq, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (gap_id, batch_id) DO NOTHING
                """, reconciliation.id(), reconciliation.gapId(), reconciliation.batchId(),
                reconciliation.outcome().name(), recovered == null ? null : recovered.from(),
                recovered == null ? null : recovered.to(), Timestamp.from(reconciliation.recordedAt()));
        return jdbcTemplate.queryForObject(SELECT_RECONCILIATIONS + " WHERE gap_id = ? AND batch_id = ?",
                RECONCILIATION_MAPPER, reconciliation.gapId(), reconciliation.batchId());
    }

    /** {@inheritDoc} */
    @Override
    public List<GapReconciliation> findReconciliations(UUID gapId) {
        return jdbcTemplate.query(
                SELECT_RECONCILIATIONS + " WHERE gap_id = ? ORDER BY recorded_at, reconciliation_id",
                RECONCILIATION_MAPPER, gapId);
    }

    private static AssessmentGap mapGap(ResultSet row) throws SQLException {
        Instant fromAt = instant(row, "from_at");
        return new AssessmentGap(
                row.getObject("gap_id", UUID.class),
                row.getObject("session_id", UUID.class),
                GapKind.valueOf(row.getString("kind")),
                seqRange(row, "from_seq", "to_seq"),
                fromAt == null ? null : new SilenceInterval(fromAt, instant(row, "to_at")),
                GapCause.valueOf(row.getString("cause")),
                row.getTimestamp("detected_at").toInstant());
    }

    private static SeqRange seqRange(ResultSet row, String fromColumn, String toColumn) throws SQLException {
        Long from = row.getObject(fromColumn, Long.class);
        return from == null ? null : new SeqRange(from, row.getLong(toColumn));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
