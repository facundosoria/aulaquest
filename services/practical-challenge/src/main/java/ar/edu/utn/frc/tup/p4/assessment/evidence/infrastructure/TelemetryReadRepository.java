package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Freshness;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Reference;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.ClockEpisode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Bounded PostgreSQL facts, no raw payload reads and no confidence/flag reimplementation. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class TelemetryReadRepository {
    /** Maximum buckets per numeric series. */
    private static final int MAX_BUCKETS = 500;
    /** PostgreSQL statement timeout uses milliseconds. */
    private static final long MILLIS_PER_SECOND = 1000L;
    /** Shared result column names. */
    private static final String SESSION_ID = "session_id";
    /** Shared result column name. */
    private static final String EVENT_ID = "event_id";
    /** Shared result column name. */
    private static final String EVENT_TYPE = "event_type";
    /** Shared result column name. */
    private static final String SERVER_TS = "server_ts";
    /** Shared result column name. */
    private static final String STREAM = "stream";
    /** Shared result column name. */
    private static final String SOURCE = "source";
    /** Dedicated template: never changes global JDBC timeouts. */
    private final JdbcTemplate jdbc;
    /** Short local snapshot, never includes authorization calls or audit writes. */
    private final TransactionTemplate snapshot;
    /** Result budgets. */
    private final TelemetryProperties properties;

    /** Creates isolated JDBC settings over the shared datasource.
     * @param source application JDBC template
     * @param limits bounded read settings
     */
    public TelemetryReadRepository(JdbcTemplate source, TelemetryProperties limits) {
        this.properties = limits;
        var dataSource = Objects.requireNonNull(source.getDataSource());
        this.jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(limits.queryTimeoutSeconds());
        this.snapshot = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setTimeout(limits.endpointTimeoutSeconds());
    }

    /** Runs only local reads in a short repeatable snapshot.
     * @param reader bounded local reads
     * @param <T> result type
     * @return one consistent database snapshot
     */
    public <T> T inSnapshot(Supplier<T> reader) {
        return snapshot.execute(status -> {
            // PostgreSQL cancels the executing statement; a Java deadline alone cannot cancel DB work.
            jdbc.execute("SET LOCAL statement_timeout = " + properties.queryTimeoutSeconds() * MILLIS_PER_SECOND);
            return reader.get();
        });
    }

    /** Reads the transaction observation time.
     * @return transaction snapshot observation time, not response construction time
     */
    public Instant snapshotAt() {
        return jdbc.queryForObject("SELECT transaction_timestamp()", (row, index) -> instant(row, 1));
    }

    /** Reads owned attempt period metadata. The period of an attempt that accepts a late delivery ends at its
     * late close, so the evidence covers the work done after the academic deadline.
     * @param attempt attempt id
     * @return owned attempt period metadata
     */
    public Period period(String attempt) {
        return jdbc.queryForObject("""
                SELECT creation_datetime, submission_datetime, COALESCE(late_close_at, deadline) AS deadline
                FROM attempts WHERE attempt_id = ?
                """, (row, index) -> new Period(instant(row, "creation_datetime"), instant(row, "submission_datetime"),
                instant(row, "deadline")), attempt);
    }

    /** Reads bounded session metadata.
     * @param attempt attempt id
     * @return bounded lane metadata, including sessions outside visible range
     */
    public List<Session> sessions(String attempt) {
        return bounded(jdbc.query("""
                SELECT session_id, created_at, ended_at, state, liveness FROM assessment_sessions
                 WHERE attempt_id = ? ORDER BY created_at, session_id LIMIT ?
                """, (row, index) -> new Session(row.getObject(SESSION_ID, UUID.class), instant(row, "created_at"),
                instant(row, "ended_at"), row.getString("state"), row.getString("liveness")), attempt,
                properties.maxLanes() + 1), properties.maxLanes());
    }

    /** Aggregates visible envelopes in PostgreSQL.
     * @param attempt attempt id
     * @param range applied interval
     * @param seconds bucket width
     * @return bounded groups
     */
    public List<Aggregate> events(String attempt, Range range, int seconds) {
        int limit = properties.maxSeries() * MAX_BUCKETS;
        return bounded(jdbc.query("""
                SELECT floor(extract(epoch FROM e.server_ts) / ?)::bigint * ? AS bucket,
                       e.event_type, e.stream, e.source, count(*) AS total
                  FROM assessment_events e JOIN assessment_sessions s USING (session_id)
                 WHERE s.attempt_id = ? AND e.server_ts >= ? AND e.server_ts < ?
                 GROUP BY bucket, e.event_type, e.stream, e.source
                 ORDER BY bucket, e.event_type, e.stream, e.source LIMIT ?
                """, (row, index) -> new Aggregate(Instant.ofEpochSecond(row.getLong("bucket")), row.getString(EVENT_TYPE),
                row.getString(STREAM), row.getString(SOURCE), null, row.getDouble("total")), seconds, seconds, attempt,
                Timestamp.from(range.fromTs()), Timestamp.from(range.toTs()), limit + 1), limit);
    }

    /** Counts every local outcome once at original created_at, including mutable PENDING rows.
     * @param attempt authorized attempt
     * @param range applied interval
     * @param seconds grid resolution
     * @return bounded interaction outcome counts
     */
    public List<Aggregate> tutor(String attempt, Range range, int seconds) {
        int limit = properties.maxSeries() * MAX_BUCKETS;
        return bounded(jdbc.query("""
                SELECT floor(extract(epoch FROM created_at) / ?)::bigint * ? AS bucket, outcome, count(*) AS total
                  FROM tutor_interactions WHERE attempt_id = ? AND created_at >= ? AND created_at < ?
                 GROUP BY bucket, outcome ORDER BY bucket, outcome LIMIT ?
                """, (row, index) -> new Aggregate(Instant.ofEpochSecond(row.getLong("bucket")), "TUTOR_INTERACTION",
                "STORE", "TUTOR", row.getString("outcome"), row.getDouble("total")), seconds, seconds, attempt,
                Timestamp.from(range.fromTs()), Timestamp.from(range.toTs()), limit + 1), limit);
    }

    /** Reads full but hard-bounded batch history, independent of zoom and visual buckets.
     * @param attempt authorized attempt
     * @return accepted batches or an explicit source-history overflow
     */
    public List<Batch> batches(String attempt) {
        return bounded(jdbc.query("""
                SELECT b.session_id, b.batch_id, b.accepted_at, b.skew_ms, b.first_seq, b.last_seq
                  FROM assessment_batches b JOIN assessment_sessions s USING (session_id)
                 WHERE s.attempt_id = ? ORDER BY b.session_id, b.accepted_at, b.batch_id LIMIT ?
                """, (row, index) -> new Batch(row.getObject(SESSION_ID, UUID.class), row.getObject("batch_id", UUID.class),
                instant(row, "accepted_at"), row.getLong("skew_ms"), row.getLong("first_seq"), row.getLong("last_seq")), attempt,
                properties.maxHistoryBatches() + 1), properties.maxHistoryBatches());
    }

    /** Reads minimal allowlisted state/capture/run facts; never selects payload text.
     * @param attempt authorized attempt
     * @return complete bounded transition history
     */
    public List<Transition> transitions(String attempt) {
        return bounded(jdbc.query("""
                SELECT e.session_id, e.event_id, e.server_ts, e.seq, e.event_type, e.stream, e.source,
                       CASE WHEN e.stream = 'SERVER' AND e.event_type = 'SESSION_STATE_CHANGED'
                            AND e.payload ->> 'to' IN ('ONLINE','OFFLINE') THEN e.payload ->> 'to' END AS observed_liveness,
                       CASE WHEN e.event_type IN ('CAPTURE_INTERRUPTED','CAPTURE_RESUMED')
                            AND e.payload ->> 'component' IN
                            ('FILE_WATCHER','PTY','EDITOR','RUNNER','BUFFER','file_watcher','pty','editor',
                             'runner','buffer','filesystem','terminal','FS','fs')
                            THEN upper(e.payload ->> 'component') END AS capture_component,
                       assessment_erasure_audit(e) IS NOT NULL AS payload_erased,
                       CASE WHEN e.event_type IN ('CAPTURE_INTERRUPTED','CAPTURE_RESUMED','BUFFER_RESUMED')
                            AND upper(coalesce(e.payload ->> 'reason', e.payload ->> 'cause')) IN
                            ('DISK_FULL','BUFFER_OVERFLOW','PERMISSION_DENIED','PROCESS_EXITED',
                             'NETWORK_UNAVAILABLE','IO_ERROR','BACKPRESSURE')
                            THEN upper(coalesce(e.payload ->> 'reason', e.payload ->> 'cause'))
                            ELSE 'UNDETERMINED' END AS reason_code,
                       CASE WHEN e.event_type = 'BUFFER_RESUMED'
                            AND jsonb_typeof(e.payload -> 'bufferedCount') = 'number'
                            AND e.payload ->> 'bufferedCount' ~ '^[0-9]{1,9}$'
                            THEN (e.payload ->> 'bufferedCount')::bigint END AS reported_pending_count,
                       e.confidence
                  FROM assessment_events e JOIN assessment_sessions s USING (session_id)
                 WHERE s.attempt_id = ? AND
                       ((e.stream = 'SERVER' AND e.event_type IN ('SESSION_STARTED','SESSION_ENDED',
                         'SESSION_REVOKED','SESSION_SUPERSEDED','SESSION_STATE_CHANGED','ATTEMPT_FROZEN',
                         'GIT_PUSH_ACCEPTED','RUN_STARTED','RUN_FINISHED','RUN_OBSERVED'))
                        OR (e.stream = 'CLIENT' AND e.event_type IN ('CAPTURE_INTERRUPTED',
                         'CAPTURE_RESUMED','BUFFER_RESUMED','RUN_STARTED','RUN_FINISHED')))
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id LIMIT ?
                """, (row, index) -> new Transition(row.getObject(SESSION_ID, UUID.class), row.getObject(EVENT_ID, UUID.class),
                instant(row, SERVER_TS), row.getLong("seq"), row.getString(EVENT_TYPE), row.getString(STREAM), row.getString(SOURCE),
                row.getString("observed_liveness"), row.getString("capture_component"), row.getBoolean("payload_erased"),
                row.getString("reason_code"), row.getObject("reported_pending_count", Long.class), row.getString("confidence")), attempt,
                properties.maxHistoryTransitions() + 1), properties.maxHistoryTransitions());
    }

    /** Reads gap facts and neighboring envelopes in one query; no per-gap application queries.
     * @param attempt authorized attempt
     * @return bounded contextualized gap facts
     */
    public List<Gap> gaps(String attempt) {
        return bounded(jdbc.query("""
                SELECT g.*, CASE
                       WHEN EXISTS (SELECT 1 FROM assessment_gap_reconciliations r
                                     WHERE r.gap_id = g.gap_id AND r.outcome = 'RECOVERED') THEN 'RECOVERED'
                       WHEN EXISTS (SELECT 1 FROM assessment_gap_reconciliations r
                                     WHERE r.gap_id = g.gap_id AND r.outcome = 'PARTIAL') THEN 'PARTIAL'
                       ELSE 'UNEXPLAINED' END AS recovery,
                       before_event.event_id AS before_id, before_event.server_ts AS before_ts,
                       before_event.event_type AS before_type, before_event.source AS before_source,
                       before_event.confidence AS before_confidence,
                       after_event.event_id AS after_id, after_event.server_ts AS after_ts,
                       after_event.event_type AS after_type, after_event.source AS after_source,
                       after_event.confidence AS after_confidence
                  FROM assessment_gaps g JOIN assessment_sessions s USING (session_id)
                  LEFT JOIN LATERAL (SELECT e.event_id, e.server_ts, e.event_type, e.source, e.confidence
                    FROM assessment_events e WHERE e.session_id = g.session_id AND e.stream = 'CLIENT'
                     AND ((g.kind = 'SEQ_GAP' AND e.seq < g.from_seq)
                       OR (g.kind = 'HEARTBEAT_GAP' AND e.server_ts <= g.from_at))
                    ORDER BY CASE WHEN g.kind = 'SEQ_GAP' THEN e.seq END DESC,
                             e.server_ts DESC, e.seq DESC, e.event_id DESC LIMIT 1) before_event ON true
                  LEFT JOIN LATERAL (SELECT e.event_id, e.server_ts, e.event_type, e.source, e.confidence
                    FROM assessment_events e WHERE e.session_id = g.session_id AND e.stream = 'CLIENT'
                     AND ((g.kind = 'SEQ_GAP' AND e.seq > g.to_seq)
                       OR (g.kind = 'HEARTBEAT_GAP' AND e.server_ts >= g.to_at))
                    ORDER BY CASE WHEN g.kind = 'SEQ_GAP' THEN e.seq END,
                             e.server_ts, e.seq, e.event_id LIMIT 1) after_event ON true
                 WHERE s.attempt_id = ? ORDER BY g.detected_at, g.gap_id LIMIT ?
                """, (row, index) -> new Gap(row.getObject(SESSION_ID, UUID.class),
                row.getObject("gap_id", UUID.class), row.getString("kind"), instant(row, "from_at"),
                instant(row, "to_at"), instant(row, "detected_at"), row.getObject("from_seq", Long.class),
                row.getObject("to_seq", Long.class), row.getString("recovery"), reference(row, "before"),
                reference(row, "after")), attempt, properties.maxMarkers() + 1), properties.maxMarkers());
    }

    /** Reads source observations without claiming event-time finality.
     * @param attempt attempt id
     * @param observed snapshot time
     * @return source freshness within this snapshot
     */
    public List<Freshness> freshness(String attempt, Instant observed) {
        return jdbc.query("""
                SELECT 'EVENTS' AS source, max(e.server_ts) AS latest, true AS mutable
                  FROM assessment_events e JOIN assessment_sessions s USING (session_id) WHERE s.attempt_id = ?
                UNION ALL SELECT 'BATCHES', max(b.accepted_at), false
                  FROM assessment_batches b JOIN assessment_sessions s USING (session_id) WHERE s.attempt_id = ?
                UNION ALL SELECT 'TUTOR', max(coalesce(finished_at, created_at)), true
                  FROM tutor_interactions WHERE attempt_id = ?
                UNION ALL SELECT 'GAPS', max(g.detected_at), false
                  FROM assessment_gaps g JOIN assessment_sessions s USING (session_id) WHERE s.attempt_id = ?
                UNION ALL SELECT 'GAP_RECONCILIATIONS', max(r.recorded_at), false
                  FROM assessment_gap_reconciliations r JOIN assessment_gaps g USING (gap_id)
                  JOIN assessment_sessions s ON s.session_id = g.session_id WHERE s.attempt_id = ?
                UNION ALL SELECT 'SESSIONS', max(greatest(created_at, ended_at, last_signal_at)), true
                  FROM assessment_sessions WHERE attempt_id = ?
                """, (row, index) -> new Freshness(row.getString(SOURCE), instant(row, "latest"), observed, row.getBoolean("mutable")),
                attempt, attempt, attempt, attempt, attempt, attempt);
    }

    private Reference reference(
            ResultSet row, String prefix) throws SQLException {
        UUID id = row.getObject(prefix + "_id", UUID.class);
        return id == null ? null : new Reference("EVENTS", id, instant(row, prefix + "_ts"),
                row.getString(prefix + "_type"), "CLIENT", row.getString(prefix + "_source"),
                row.getString(prefix + "_confidence"));
    }

    private static Instant instant(ResultSet row, int column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private <T> List<T> bounded(List<T> rows, int maximum) {
        if (rows.size() > maximum) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.BUDGET_EXCEEDED);
        }
        return rows;
    }

    /** Owned attempt period facts.
     * @param createdAt creation instant
     * @param submittedAt immutable submission instant, nullable
     * @param deadline admission deadline, nullable
     */
    public record Period(Instant createdAt, Instant submittedAt, Instant deadline) { }
    /** Current session metadata, never used to invent historical online time.
     * @param id session identity
     * @param createdAt creation instant
     * @param endedAt explicit closure instant, nullable
     * @param state current lifecycle
     * @param liveness current liveness
     */
    public record Session(UUID id, Instant createdAt, Instant endedAt, String state, String liveness) { }
    /** Raw grouped envelope facts.
     * @param bucket UTC bucket start
     * @param type fact type
     * @param stream original stream
     * @param origin original source
     * @param outcome tutor outcome, nullable
     * @param value envelope count
     */
    public record Aggregate(Instant bucket, String type, String stream, String origin, String outcome, double value) { }
    /** Accepted batch (a durable primary key, not an HTTP retry).
     * @param sessionId session identity
     * @param id batch identity within session
     * @param acceptedAt server acceptance instant
     * @param skewMs signed difference milliseconds
     * @param firstSeq first client sequence
     * @param lastSeq last client sequence
     */
    public record Batch(UUID sessionId, UUID id, Instant acceptedAt, long skewMs, long firstSeq, long lastSeq) { }
    /** Minimal state/capture/marker projection, sensitive values excluded at query time.
     * @param sessionId affected session
     * @param id original event identity
     * @param at receipt time
     * @param seq deterministic sequence tie-break
     * @param type original fact type
     * @param stream original stream
     * @param origin original source
     * @param liveness allowlisted state, nullable
     * @param component allowlisted capture component, nullable
     * @param erased authenticated erasure status
     * @param reasonCode sanitized reason
     * @param pendingCount reported buffer count, nullable
     * @param storedConfidence original persisted confidence, not projected corroboration
     */
    public record Transition(UUID sessionId, UUID id, Instant at, long seq, String type, String stream,
            String origin, String liveness, String component, boolean erased, String reasonCode, Long pendingCount,
            String storedConfidence) { }
    /** Gap time is nullable for sequence-only gaps.
     * @param sessionId affected session
     * @param id original gap identity
     * @param kind gap classification
     * @param from known signal interval start, nullable
     * @param to known signal interval end, nullable
     * @param detectedAt detection instant, not assumed interval start
     * @param fromSeq missing sequence start, nullable
     * @param toSeq missing sequence end, nullable
     * @param recovery recorded reconciliation state
     * @param before last available preceding envelope, nullable
     * @param after first available subsequent envelope, nullable
     */
    public record Gap(UUID sessionId, UUID id, String kind, Instant from, Instant to, Instant detectedAt,
            Long fromSeq, Long toSeq, String recovery,
                Reference before, Reference after) { }

    /** Reads four envelope-only boundary references per lane, without per-span queries.
     * @param attempt authorized attempt
     * @param range applied interval
     * @return at most four independent envelopes per bounded lane
     */
    public List<ContextEvent> boundaryContext(String attempt, Range range) {
        return jdbc.query("""
                SELECT s.session_id, edge.event_id, edge.server_ts, edge.event_type, edge.stream, edge.source, edge.confidence
                  FROM (SELECT session_id FROM assessment_sessions WHERE attempt_id = ?
                        ORDER BY session_id LIMIT ?) s
                  CROSS JOIN LATERAL (
                    (SELECT event_id, server_ts, event_type, stream, source, confidence FROM assessment_events e
                      WHERE e.session_id = s.session_id AND server_ts < ?
                      ORDER BY server_ts DESC, seq DESC, stream DESC, event_id DESC LIMIT 1)
                    UNION
                    (SELECT event_id, server_ts, event_type, stream, source, confidence FROM assessment_events e
                      WHERE e.session_id = s.session_id AND server_ts >= ?
                      ORDER BY server_ts, seq, stream, event_id LIMIT 1)
                    UNION
                    (SELECT event_id, server_ts, event_type, stream, source, confidence FROM assessment_events e
                      WHERE e.session_id = s.session_id AND server_ts < ?
                      ORDER BY server_ts DESC, seq DESC, stream DESC, event_id DESC LIMIT 1)
                    UNION
                    (SELECT event_id, server_ts, event_type, stream, source, confidence FROM assessment_events e
                      WHERE e.session_id = s.session_id AND server_ts >= ?
                      ORDER BY server_ts, seq, stream, event_id LIMIT 1)
                  ) edge ORDER BY s.session_id, edge.server_ts, edge.event_id
                """, (row, index) -> new ContextEvent(row.getObject(SESSION_ID, UUID.class), new Reference("EVENTS",
                row.getObject(EVENT_ID, UUID.class), instant(row, SERVER_TS), row.getString(EVENT_TYPE), row.getString(STREAM),
                row.getString(SOURCE), row.getString("confidence"))),
                attempt, properties.maxLanes(), Timestamp.from(range.fromTs()), Timestamp.from(range.fromTs()),
                Timestamp.from(range.toTs()), Timestamp.from(range.toTs()));
    }

    /** Independent surrounding envelope, never a reconstruction of the missing state.
     * @param sessionId affected session
     * @param reference original event envelope reference
     */
    public record ContextEvent(UUID sessionId, Reference reference) { }

    /** Queries only first/last affected batches, in one bounded round trip under the same attempt scope.
     * @param attempt authorized attempt
     * @param episodes already budget-checked episodes
     * @return at most two envelope references per episode
     */
    public Map<BatchKey, Reference> episodeReferences(String attempt, List<ClockEpisode> episodes) {
        if (episodes.isEmpty()) {
            return Map.of();
        }
        var keys = episodes.stream().flatMap(value -> List.of(new BatchKey(value.sessionId(), value.firstBatchId()),
                new BatchKey(value.sessionId(), value.lastBatchId())).stream()).distinct().toList();
        List<Object> arguments = new ArrayList<>();
        arguments.add(attempt);
        keys.forEach(key -> {
            arguments.add(key.sessionId());
            arguments.add(key.batchId());
        });
        String pairs = String.join(",", Collections.nCopies(keys.size(), "(?,?)"));
        var rows = jdbc.query("""
                SELECT DISTINCT ON (e.session_id, e.batch_id) e.session_id, e.batch_id,
                       e.event_id, e.server_ts, e.event_type, e.stream, e.source, e.confidence
                  FROM assessment_events e JOIN assessment_sessions s USING (session_id)
                 WHERE s.attempt_id = ? AND e.stream = 'CLIENT' AND (e.session_id,e.batch_id) IN (
                """ + pairs + ") ORDER BY e.session_id, e.batch_id, e.seq, e.event_id",
                (row, index) -> new BatchReference(new BatchKey(row.getObject(SESSION_ID, UUID.class),
                        row.getObject("batch_id", UUID.class)), new Reference("EVENTS", row.getObject(EVENT_ID, UUID.class),
                        instant(row, SERVER_TS), row.getString(EVENT_TYPE), row.getString(STREAM), row.getString(SOURCE),
                        row.getString("confidence"))),
                arguments.toArray());
        Map<BatchKey, Reference> references = new LinkedHashMap<>();
        rows.forEach(row -> references.put(row.key(), row.reference()));
        return Map.copyOf(references);
    }

    /** Composite accepted-batch identity.
     * @param sessionId batch session
     * @param batchId batch identifier within the session
     */
    public record BatchKey(UUID sessionId, UUID batchId) { }

    /** Minimal join result.
     * @param key accepted batch identity
     * @param reference original first client event
     */
    private record BatchReference(BatchKey key, Reference reference) { }
}
