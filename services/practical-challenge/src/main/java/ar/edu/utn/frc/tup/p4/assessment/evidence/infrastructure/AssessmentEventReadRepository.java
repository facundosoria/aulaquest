package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CorroborationPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CursorPosition;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CaptureDisabledEvidence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only access to the stored evidence of an attempt. Every read is ordered by
 * the total order of CON-502 (serverTs, seq, stream, eventId); the cursor never
 * uses OFFSET, so a 20.000-event attempt keeps a stable first page (TML-025).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AssessmentEventReadRepository {

    /** Capacity for the bounded selection query, including its maximum type placeholders. */
    private static final int FILTERED_QUERY_CAPACITY = 1024;

    /** Columns of the timeline read. */
    private static final String COLUMNS = "e.event_id, e.session_id, e.stream, e.seq, e.event_type, "
            + "e.server_ts, e.client_ts, e.source, e.confidence, e.payload";

    /** Column with the client clock of an event. */
    private static final String CLIENT_TS_COLUMN = "client_ts";

    /** Column that carries the event identifier. */
    private static final String EVENT_ID_COLUMN = "event_id";

    /** Column that carries the session identifier. */
    private static final String SESSION_ID_COLUMN = "session_id";

    /** Column that carries the event type. */
    private static final String EVENT_TYPE_COLUMN = "event_type";

    /** Column that carries the server observation time. */
    private static final String SERVER_TS_COLUMN = "server_ts";

    /** Column that carries the raw payload JSON. */
    private static final String PAYLOAD_COLUMN = "payload";

    /** Maps a row of {@code assessment_events} to the read model. */
    private static final RowMapper<StoredEvent> MAPPER = (row, rowNumber) -> new StoredEvent(
            row.getObject(EVENT_ID_COLUMN, UUID.class),
            row.getObject(SESSION_ID_COLUMN, UUID.class),
            row.getString("stream"),
            row.getLong("seq"),
            row.getString(EVENT_TYPE_COLUMN),
            row.getTimestamp(SERVER_TS_COLUMN).toInstant(),
            row.getTimestamp(CLIENT_TS_COLUMN).toInstant(),
            row.getString("source"),
            row.getString("confidence"),
            row.getString(PAYLOAD_COLUMN));

    /** Maps the columns of the AI evidence queries. */
    private static final RowMapper<AttemptEvent> ATTEMPT_EVENT_MAPPER =
            (row, rowNumber) -> new AttemptEvent(row.getObject(EVENT_ID_COLUMN, UUID.class),
                    row.getObject(SESSION_ID_COLUMN, UUID.class), row.getLong("seq"),
                    row.getString(EVENT_TYPE_COLUMN), row.getTimestamp(SERVER_TS_COLUMN).toInstant(),
                    row.getTimestamp(CLIENT_TS_COLUMN).toInstant(), row.getString(PAYLOAD_COLUMN));

    /** JDBC access through the application datasource. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the read repository.
     * @param evidenceJdbcTemplate shared datasource JDBC operations
     */
    public AssessmentEventReadRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbcTemplate = evidenceJdbcTemplate;
    }

    /**
     * Reads the first page of an attempt, without a cursor.
     * @param attemptId the attempt
     * @param type the event type filter, or null
     * @param fetch how many rows to scan
     * @return the rows, in timeline order
     */
    public List<StoredEvent> findFirstPage(String attemptId, String type, int fetch) {
        return jdbcTemplate.query("""
                SELECT %s
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND (CAST(? AS varchar) IS NULL OR e.event_type = ?)
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                 LIMIT ?
                """.formatted(COLUMNS), MAPPER, attemptId, type, type, fetch);
    }

    /**
     * Reads the page that follows a cursor, using row-wise tuple comparison so the
     * timeline index is used (no OFFSET).
     * @param attemptId the attempt
     * @param type the event type filter, or null
     * @param cursor the last scanned position
     * @param fetch how many rows to scan
     * @return the rows, in timeline order
     */
    public List<StoredEvent> findNextPage(String attemptId, String type, CursorPosition cursor, int fetch) {
        return jdbcTemplate.query("""
                SELECT %s
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND (CAST(? AS varchar) IS NULL OR e.event_type = ?)
                   AND (e.server_ts, e.seq, e.stream, e.event_id) > (?, ?, ?, ?)
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                 LIMIT ?
                """.formatted(COLUMNS), MAPPER, attemptId, type, type,
                Timestamp.from(cursor.serverTs()), cursor.seq(), cursor.stream(), cursor.eventId(), fetch);
    }

    /** Reads an exact chart selection before keyset pagination, never filtering an already limited page.
     * @param attemptId authorized attempt
     * @param type exact event type or comma-separated union of event types
     * @param cursor previous scan position, or null
     * @param fetch bounded scan size
     * @param filter exact chart predicates
     * @return matching envelopes in stable total order
     */
    public List<StoredEvent> findFilteredPage(String attemptId, String type, CursorPosition cursor,
            int fetch, EvidenceReadFilter filter) {
        StringBuilder sql = new StringBuilder(FILTERED_QUERY_CAPACITY);
        sql.append("SELECT ").append(COLUMNS)
                .append(" FROM assessment_events e JOIN assessment_sessions s USING (session_id) WHERE s.attempt_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(attemptId);
        typePredicate(sql, args, type);
        predicate(sql, args, "e.server_ts >= ?", filter.fromTs() == null ? null : Timestamp.from(filter.fromTs()));
        predicate(sql, args, "e.server_ts < ?", filter.toTs() == null ? null : Timestamp.from(filter.toTs()));
        predicate(sql, args, "e.stream = ?", filter.stream());
        predicate(sql, args, "e.source = ?", filter.origin());
        predicate(sql, args, "e.session_id = ?", filter.sessionId());
        predicate(sql, args, "e.event_id = ?", filter.eventId());
        if (cursor != null) {
            sql.append(" AND (e.server_ts, e.seq, e.stream, e.event_id) > (?, ?, ?, ?)");
            args.addAll(List.of(Timestamp.from(cursor.serverTs()), cursor.seq(), cursor.stream(), cursor.eventId()));
        }
        sql.append(" ORDER BY e.server_ts, e.seq, e.stream, e.event_id LIMIT ?");
        args.add(fetch);
        return jdbcTemplate.query(sql.toString(), MAPPER, args.toArray());
    }

    private static void predicate(StringBuilder sql, List<Object> args, String clause, Object value) {
        if (value != null) {
            sql.append(" AND ").append(clause);
            args.add(value);
        }
    }

    private static void typePredicate(StringBuilder sql, List<Object> args, String type) {
        String selection = EvidenceReadFilter.normalizeTypes(type);
        if (selection == null) {
            return;
        }
        List<String> types = List.of(selection.split(","));
        sql.append(" AND e.event_type IN (").append(String.join(",", Collections.nCopies(types.size(), "?")))
                .append(')');
        args.addAll(types);
    }

    /**
     * Reads the stored facts of an attempt for the read-time confidence projection (CON-500).
     * Minimal columns on purpose: the projection never needs a payload, so a rule that does
     * need one reads it by event id instead of making every summary page load them all.
     * @param attemptId the attempt
     * @return the facts of the attempt, in no particular order
     */
    public List<CorroborationPort.EvidenceFact> findProjectionFacts(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.server_ts, e.stream, e.event_type, e.source, e.confidence
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                """, (row, rowNumber) -> new CorroborationPort.EvidenceFact(
                        row.getObject(EVENT_ID_COLUMN, UUID.class), attemptId,
                        row.getObject(SESSION_ID_COLUMN, UUID.class), row.getTimestamp(SERVER_TS_COLUMN).toInstant(),
                        row.getString("stream"), row.getString(EVENT_TYPE_COLUMN), row.getString("source"),
                        row.getString("confidence")), attemptId);
    }

    /**
     * Reads the recorded skew of each batch of an attempt. No flag is raised from it anymore
     * (TML-014 is deprecated); it backs checks of the stored batch skew.
     * @param attemptId the attempt
     * @return the skew of each accepted batch
     */
    public List<BatchSkew> findBatchSkews(String attemptId) {
        return jdbcTemplate.query("""
                SELECT b.batch_id AS batch_id, b.session_id AS session_id, b.skew_ms AS skew_ms
                  FROM assessment_batches b
                  JOIN assessment_sessions s ON s.session_id = b.session_id
                 WHERE s.attempt_id = ?
                """, (row, rowNumber) -> new BatchSkew(row.getObject("batch_id", UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class), row.getLong("skew_ms")), attemptId);
    }

    /**
     * Finds the broken links of the stored client chain of an attempt (TML-010, TML-024):
     * a contiguous link whose prevHash does not match the previous event hash, or a first
     * event that does not start at the genesis hash. A missing seq range is a gap, never
     * a break (CON-108), so a jump in seq is not reported here.
     * @param attemptId the attempt
     * @return one row per broken link, by session and seq
     */
    public List<BrokenChainLink> findBrokenChainLinks(String attemptId) {
        return jdbcTemplate.query("""
                SELECT l.session_id AS session_id, l.event_id AS event_id, l.seq AS seq
                  FROM (
                      SELECT e.session_id, e.event_id, e.seq, e.prev_hash,
                             lag(e.seq) OVER (PARTITION BY e.session_id ORDER BY e.seq) AS previous_seq,
                             lag(e.event_hash) OVER (PARTITION BY e.session_id ORDER BY e.seq) AS previous_hash
                        FROM assessment_events e
                        JOIN assessment_sessions s ON s.session_id = e.session_id
                       WHERE s.attempt_id = ? AND e.stream = 'CLIENT'
                  ) l
                 WHERE (l.previous_seq IS NULL AND l.prev_hash <> repeat('0', 64))
                    OR (l.previous_seq IS NOT NULL AND l.seq = l.previous_seq + 1
                        AND l.prev_hash <> l.previous_hash)
                 ORDER BY l.session_id, l.seq
                """, (row, rowNumber) -> new BrokenChainLink(row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getObject(EVENT_ID_COLUMN, UUID.class), row.getLong("seq")), attemptId);
    }

    /**
     * Reads the capture health events of an attempt (CAPTURE_INTERRUPTED/CAPTURE_RESUMED),
     * oldest first, for the per-capturer summary (6570).
     * @param attemptId the attempt
     * @return the health events
     */
    public List<CaptureHealthEvent> findCaptureHealthEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_type AS event_type,
                       e.payload ->> 'component' AS component,
                       e.payload ->> 'reason' AS reason,
                       e.server_ts AS server_ts
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.event_type IN ('CAPTURE_INTERRUPTED', 'CAPTURE_RESUMED')
                 ORDER BY e.server_ts, e.seq
                """, (row, rowNumber) -> new CaptureHealthEvent(row.getString(EVENT_TYPE_COLUMN),
                        row.getString("component"), row.getString("reason"),
                        row.getTimestamp(SERVER_TS_COLUMN).toInstant()), attemptId);
    }

    /**
     * Reads the interruptions of the capture extension that are firm proof of a disabled capture, oldest first.
     * @param attemptId the attempt
     * @return the events with their reason and server time
     */
    public List<CaptureDisabledEvent> findCaptureDisabledEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id AS event_id,
                       e.payload ->> 'reason' AS reason,
                       e.server_ts AS server_ts
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.event_type = 'CAPTURE_INTERRUPTED'
                   AND e.payload ->> 'component' = ?
                   AND e.payload ->> 'reason' IN (?, ?)
                 ORDER BY e.server_ts, e.seq
                """, (row, rowNumber) -> new CaptureDisabledEvent(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getString("reason"), row.getTimestamp(SERVER_TS_COLUMN).toInstant()), attemptId,
                CaptureDisabledEvidence.COMPONENT, CaptureDisabledEvidence.REASON_EXTENSION_DISABLED,
                CaptureDisabledEvidence.REASON_HEARTBEAT_LOST_WHILE_EDITING);
    }

    /**
     * Reads the stored payload of one event of an attempt (TML-022). An event of another
     * attempt is not found, never served.
     * @param attemptId the attempt
     * @param eventId the event
     * @return the stored payload JSON, or empty when the event is not part of the attempt
     */
    public Optional<String> findPayloadByEvent(String attemptId, UUID eventId) {
        return jdbcTemplate.query("""
                SELECT e.payload AS payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.event_id = ?
                """, (row, rowNumber) -> row.getString(PAYLOAD_COLUMN), attemptId, eventId)
                .stream().findFirst();
    }

    /**
     * Resolves only an exact CON-008 marker backed by its matching SERVER audit.
     * @param attemptId owning attempt
     * @param eventId original event
     * @return trusted audit identifier, or empty for ordinary or malformed content
     */
    public Optional<UUID> findErasureAuditByEvent(String attemptId, UUID eventId) {
        return jdbcTemplate.query("""
                SELECT assessment_erasure_audit(e) AS audit_id
                FROM assessment_events e JOIN assessment_sessions s USING (session_id)
                WHERE s.attempt_id = ? AND e.event_id = ?
                """, (row, rowNumber) -> row.getObject("audit_id", UUID.class), attemptId, eventId)
                .stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Reads the destination hosts of the EGRESS_BLOCKED events of an attempt, for
     * the aggregated flag (TML-018).
     * @param attemptId the attempt
     * @return the host and the event ids that name it
     */
    public List<EgressEvent> findEgressBlockedEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id AS event_id, e.payload ->> 'destinationHost' AS host
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.event_type = 'EGRESS_BLOCKED'
                """, (row, rowNumber) -> new EgressEvent(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getString("host")), attemptId);
    }

    /**
     * Reads the toolchain image digests reported by the ENV_REPORTED events of an attempt
     * (CON-400, TML-016), one row per reported digest. A missing or non-array field
     * contributes no rows instead of failing the read.
     * @param attemptId the attempt
     * @return the reported digests with the event and session that declared them
     */
    public List<EnvReportedDigest> findEnvReportedDigests(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id AS event_id, e.session_id AS session_id, d.digest AS digest
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                  CROSS JOIN LATERAL jsonb_array_elements_text(e.payload -> 'toolchainImageDigests')
                       AS d(digest)
                 WHERE s.attempt_id = ? AND e.event_type = 'ENV_REPORTED'
                   AND jsonb_typeof(e.payload -> 'toolchainImageDigests') = 'array'
                """, (row, rowNumber) -> new EnvReportedDigest(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class), row.getString("digest")), attemptId);
    }

    /**
     * Reads the run events of both streams of an attempt, with the run identity they
     * declare, in deterministic timeline order (TML-003). An event without a run id
     * contributes no row instead of failing the read.
     * @param attemptId the attempt
     * @return the run declarations of the client and the server observations
     */
    public List<RunEvent> findRunEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id AS event_id, e.session_id AS session_id, e.stream AS stream,
                       e.event_type AS event_type, e.payload ->> 'runId' AS run_id
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.event_type IN ('RUN_STARTED', 'RUN_FINISHED')
                   AND e.payload ->> 'runId' IS NOT NULL
                   AND btrim(e.payload ->> 'runId') <> ''
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                """, (row, rowNumber) -> new RunEvent(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class), row.getString("stream"),
                        row.getString(EVENT_TYPE_COLUMN), row.getString("run_id")), attemptId);
    }

    /**
     * Reads the runs a client declared finished, on the client clock, with the exit code when it is a number.
     * @param attemptId the attempt
     * @return the finished runs in client-clock order
     */
    public List<FinishedRun> findFinishedRuns(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.client_ts,
                       CASE WHEN jsonb_typeof(e.payload -> 'exitCode') = 'number'
                            THEN (e.payload ->> 'exitCode')::int END AS exit_code
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.stream = 'CLIENT' AND e.event_type = 'RUN_FINISHED'
                 ORDER BY e.client_ts, e.seq, e.event_id
                """, (row, rowNumber) -> new FinishedRun(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getTimestamp(CLIENT_TS_COLUMN).toInstant(),
                        row.getObject("exit_code") == null ? null : row.getInt("exit_code")), attemptId);
    }

    /**
     * A run the client declared finished.
     *
     * @param eventId the event
     * @param clientTs when the client recorded it
     * @param exitCode the exit code, or null when the payload carries none
     */
    public record FinishedRun(UUID eventId, Instant clientTs, Integer exitCode) {
    }

    /**
     * Reads when the server first observed a run of a session (TML-003), for the
     * idempotent registration of the run observation route.
     * @param sessionId the session
     * @param runId the run identity
     * @return when the observation was stored, or empty when the run is not observed
     */
    public Optional<Instant> findObservedRunAt(UUID sessionId, String runId) {
        List<Instant> observed = jdbcTemplate.query("""
                SELECT MIN(e.server_ts) AS observed_at
                  FROM assessment_events e
                 WHERE e.session_id = ? AND e.stream = 'SERVER' AND e.event_type = 'RUN_FINISHED'
                   AND e.payload ->> 'runId' = ?
                """, (row, rowNumber) -> {
                    Timestamp at = row.getTimestamp("observed_at");
                    return at == null ? null : at.toInstant();
                }, sessionId, runId);
        return observed.stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Reads the toolchain image digests declared by the RUN_STARTED and RUN_FINISHED
     * events of an attempt (CON-104, TML-016), one row per declaring event, in
     * deterministic timeline order. A missing or blank field contributes no row
     * instead of failing the read.
     * @param attemptId the attempt
     * @return the declared digests with the event, session and run that declared them
     */
    public List<RunReportedDigest> findRunReportedDigests(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id AS event_id, e.session_id AS session_id,
                       e.event_type AS event_type, e.payload ->> 'runId' AS run_id,
                       e.payload ->> 'imageDigest' AS digest
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.event_type IN ('RUN_STARTED', 'RUN_FINISHED')
                   AND e.payload ->> 'imageDigest' IS NOT NULL
                   AND btrim(e.payload ->> 'imageDigest') <> ''
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                """, (row, rowNumber) -> new RunReportedDigest(row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class), row.getString(EVENT_TYPE_COLUMN),
                        row.getString("run_id"), row.getString("digest")), attemptId);
    }

    /**
     * Reads the client activity and accepted pushes needed by the Git correlation rules
     * (TML-003, TML-012, TML-015). This is one bounded projection query per evaluation,
     * never one payload lookup per timeline item.
     * @param attemptId the attempt
     * @return relevant events in deterministic timeline order
     */
    public List<GitEvidenceEvent> findGitEvidenceEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.server_ts, e.event_type, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND ((e.stream = 'CLIENT'
                         AND e.event_type IN ('FILE_CHANGED', 'PTY_COMMAND', 'PTY_OUTPUT'))
                     OR (e.stream = 'SERVER' AND e.event_type = 'GIT_PUSH_ACCEPTED'))
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                """, (row, rowNumber) -> new GitEvidenceEvent(
                        row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getTimestamp(SERVER_TS_COLUMN).toInstant(),
                row.getString(EVENT_TYPE_COLUMN), row.getString(PAYLOAD_COLUMN)), attemptId);
    }

    /**
     * Finds changed consecutive workspace tree hashes whose batch contains no file event
     * (TML-015). One event from the later batch anchors each flag in the timeline.
     * @param attemptId the attempt
     * @return unexplained tree changes in accepted batch order
     */
    public List<TreeHashChange> findTreeHashChangesWithoutFileEvents(String attemptId) {
        return jdbcTemplate.query("""
                WITH ordered_batches AS (
                    SELECT b.session_id, b.batch_id, b.tree_hash, b.accepted_at,
                           lag(b.tree_hash) OVER (
                               PARTITION BY b.session_id ORDER BY b.accepted_at, b.batch_id
                           ) AS previous_tree_hash
                      FROM assessment_batches b
                      JOIN assessment_sessions s ON s.session_id = b.session_id
                     WHERE s.attempt_id = ? AND b.tree_hash IS NOT NULL
                )
                SELECT b.batch_id,
                       (SELECT e.event_id FROM assessment_events e
                         WHERE e.session_id = b.session_id AND e.batch_id = b.batch_id
                         ORDER BY e.seq, e.stream, e.event_id LIMIT 1) AS event_id
                  FROM ordered_batches b
                 WHERE b.previous_tree_hash IS NOT NULL
                   AND b.tree_hash <> b.previous_tree_hash
                   AND NOT EXISTS (
                       SELECT 1 FROM assessment_events e
                        WHERE e.session_id = b.session_id AND e.batch_id = b.batch_id
                          AND e.event_type = 'FILE_CHANGED'
                   )
                   AND EXISTS (
                       SELECT 1 FROM assessment_events e
                        WHERE e.session_id = b.session_id AND e.batch_id = b.batch_id
                   )
                 ORDER BY b.accepted_at, b.batch_id
                """, (row, rowNumber) -> new TreeHashChange(
                        row.getObject("batch_id", UUID.class),
                        row.getObject(EVENT_ID_COLUMN, UUID.class)), attemptId);
    }

    /**
     * Reads the pastes and AI responses needed by the paste-vs-AI correlation
     * (TML-013). This is one bounded projection query per evaluation.
     * @param attemptId the attempt
     * @return relevant events in deterministic timeline order
     */
    public List<PasteAiEvent> findPasteAiEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.server_ts, e.event_type, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND ((e.stream = 'CLIENT' AND e.event_type = 'EDITOR_PASTE')
                     OR (e.stream = 'SERVER' AND e.event_type = 'AI_RESPONSE'))
                 ORDER BY e.server_ts, e.seq, e.stream, e.event_id
                """, (row, rowNumber) -> new PasteAiEvent(
                        row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getTimestamp(SERVER_TS_COLUMN).toInstant(),
                        row.getString(EVENT_TYPE_COLUMN), row.getString(PAYLOAD_COLUMN)), attemptId);
    }

    /**
     * Reads the editor copies, pastes and insertions and the focus changes of an attempt, the input of
     * the outside-paste signals, stamped with the client clock because every event comes from
     * the same client and the server stamps a whole batch at once. This is one bounded
     * projection query per evaluation.
     * @param attemptId the attempt
     * @return relevant events in client-clock order
     */
    public List<EditActivityEvent> findClipboardEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.client_ts, e.event_type, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'CLIENT'
                   AND e.event_type IN ('EDITOR_COPY', 'EDITOR_PASTE', 'EDITOR_INSERTION', 'APP_FOCUS_GAINED')
                 ORDER BY e.client_ts, e.seq, e.event_id
                """, (row, rowNumber) -> new EditActivityEvent(
                        row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getTimestamp(CLIENT_TS_COLUMN).toInstant(),
                        row.getString(EVENT_TYPE_COLUMN), row.getString(PAYLOAD_COLUMN)), attemptId);
    }

    /**
     * Finds when each session of an attempt first spoke, on the client clock. It anchors the
     * start of a session without comparing the client clock with the server one.
     * @param attemptId the attempt
     * @return the first client event time of every session that has client events
     */
    public List<SessionClientStart> findFirstClientTsBySession(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.session_id, MIN(e.client_ts) AS first_client_ts
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'CLIENT'
                 GROUP BY e.session_id
                """, (row, rowNumber) -> new SessionClientStart(
                        row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getTimestamp("first_client_ts").toInstant()), attemptId);
    }

    /**
     * The first client event of a session.
     *
     * @param sessionId the session
     * @param firstClientTs the client time of its first event
     */
    public record SessionClientStart(UUID sessionId, Instant firstClientTs) {
    }

    /**
     * Reads the edits and pastes of an attempt, the input of the edit-pace signals, stamped
     * with the client clock because the server stamps a whole batch at once.
     * @param attemptId the attempt
     * @return relevant events in deterministic timeline order
     */
    public List<EditActivityEvent> findEditActivityEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.client_ts, e.event_type, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'CLIENT'
                   AND e.event_type IN ('FILE_CHANGED', 'EDITOR_PASTE')
                 ORDER BY e.client_ts, e.seq, e.event_id
                """, (row, rowNumber) -> new EditActivityEvent(
                        row.getObject(EVENT_ID_COLUMN, UUID.class),
                        row.getObject(SESSION_ID_COLUMN, UUID.class),
                        row.getTimestamp(CLIENT_TS_COLUMN).toInstant(),
                        row.getString(EVENT_TYPE_COLUMN), row.getString(PAYLOAD_COLUMN)), attemptId);
    }

    /**
     * A file edit or paste used by the edit-pace signals.
     *
     * @param eventId the event
     * @param sessionId the session active for the event
     * @param clientTs when the client recorded it
     * @param type FILE_CHANGED or EDITOR_PASTE
     * @param payload the raw payload JSON
     */
    public record EditActivityEvent(UUID eventId, UUID sessionId, Instant clientTs, String type,
            String payload) {
    }

    /**
     * Reads the server-authored AI events of an attempt (requests, responses, denials, tool calls, turn ends and the
     * derived agent edits), in the order the server stored them.
     * @param attemptId the attempt
     * @return the events, oldest first
     */
    public List<AttemptEvent> findAiServerEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.seq, e.event_type, e.server_ts, e.client_ts, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'SERVER'
                   AND e.event_type IN ('AI_REQUEST', 'AI_RESPONSE', 'AI_POLICY_DENIED', 'AI_TOOL_CALL',
                                        'AI_TURN_FINISHED', 'AGENT_EDIT_APPLIED')
                 ORDER BY e.server_ts, e.seq, e.event_id
                """, ATTEMPT_EVENT_MAPPER, attemptId);
    }

    /**
     * Reads the client events that show what happened to the files and to the runs of an attempt: edits, pastes,
     * insertions, reverted agent edits and runs. They are stamped with the server time of their batch, which is the
     * only clock shared with the tool calls the server recorded.
     * @param attemptId the attempt
     * @return the events, oldest first
     */
    public List<AttemptEvent> findAgentClientEvents(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.seq, e.event_type, e.server_ts, e.client_ts, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'CLIENT'
                   AND e.event_type IN ('FILE_CHANGED', 'EDITOR_PASTE', 'EDITOR_INSERTION', 'AGENT_EDIT_REVERTED',
                                        'AGENT_EDIT_PROPOSED', 'AGENT_EDIT_RESOLVED',
                                        'RUN_STARTED', 'RUN_FINISHED')
                 ORDER BY e.server_ts, e.seq, e.event_id
                """, ATTEMPT_EVENT_MAPPER, attemptId);
    }

    /**
     * Reads the commands typed in the terminal of an attempt, which include the ones the agent launched and name the
     * tool call they came from.
     * @param attemptId the attempt
     * @return the commands, oldest first
     */
    public List<AttemptEvent> findTerminalCommands(String attemptId) {
        return jdbcTemplate.query("""
                SELECT e.event_id, e.session_id, e.seq, e.event_type, e.server_ts, e.client_ts, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND e.stream = 'CLIENT'
                   AND e.event_type = 'PTY_COMMAND'
                 ORDER BY e.server_ts, e.seq, e.event_id
                """, ATTEMPT_EVENT_MAPPER, attemptId);
    }

    /**
     * Reads the moment the attempt was frozen, when the server recorded it.
     * @param attemptId the attempt
     * @return when the freeze event was stored, or empty when the attempt is still open
     */
    public Optional<Instant> findFrozenAt(String attemptId) {
        List<Instant> frozen = jdbcTemplate.query("""
                SELECT MIN(e.server_ts) AS frozen_at
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ? AND e.stream = 'SERVER' AND e.event_type = 'ATTEMPT_FROZEN'
                """, (row, rowNumber) -> row.getTimestamp("frozen_at") == null ? null
                        : row.getTimestamp("frozen_at").toInstant(), attemptId);
        return frozen.stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * An event of an attempt with the times and the payload the AI evidence needs.
     *
     * @param eventId the event
     * @param sessionId the session active for the event
     * @param seq the sequence in its stream
     * @param type the event type
     * @param serverTs when the server stored it
     * @param clientTs the client clock, or the server time for a server event
     * @param payload the raw payload JSON
     */
    public record AttemptEvent(UUID eventId, UUID sessionId, long seq, String type, Instant serverTs,
            Instant clientTs, String payload) {
    }

    /**
     * A stored event, as read for the timeline.
     *
     * @param eventId the event
     * @param sessionId the session
     * @param stream the stream
     * @param seq the sequence
     * @param type the event type
     * @param serverTs the server timestamp
     * @param clientTs the client timestamp
     * @param source the source
     * @param confidence the stored confidence label
     * @param payload the raw payload JSON
     */
    public record StoredEvent(UUID eventId, UUID sessionId, String stream, long seq, String type,
            Instant serverTs, Instant clientTs, String source, String confidence, String payload) {
    }

    /**
     * The skew of an accepted batch.
     *
     * @param batchId the batch
     * @param sessionId the session
     * @param skewMs the recorded skew
     */
    public record BatchSkew(UUID batchId, UUID sessionId, long skewMs) {
    }

    /**
     * An EGRESS_BLOCKED event with its destination host.
     *
     * @param eventId the event
     * @param host the destination host
     */
    public record EgressEvent(UUID eventId, String host) {
    }

    /**
     * A toolchain image digest reported by an ENV_REPORTED event.
     *
     * @param eventId the event that reported it
     * @param sessionId the session it belongs to
     * @param digest the reported digest value, as declared
     */
    public record EnvReportedDigest(UUID eventId, UUID sessionId, String digest) {
    }

    /**
     * A run event of either stream, with the run identity it declares.
     *
     * @param eventId the event
     * @param sessionId the session it belongs to
     * @param stream CLIENT or SERVER
     * @param type RUN_STARTED or RUN_FINISHED
     * @param runId the run identity it declares
     */
    public record RunEvent(UUID eventId, UUID sessionId, String stream, String type, String runId) {
    }

    /**
     * A toolchain image digest declared by a RUN_STARTED or RUN_FINISHED event.
     *
     * @param eventId the event that declared it
     * @param sessionId the session it belongs to
     * @param type RUN_STARTED or RUN_FINISHED
     * @param runId the run it belongs to, as declared, may be null
     * @param digest the declared digest value, as declared
     */
    public record RunReportedDigest(UUID eventId, UUID sessionId, String type, String runId, String digest) {
    }

    /**
     * A client activity or accepted push used by Git evidence correlation.
     *
     * @param eventId the event
     * @param sessionId the session active for the event
     * @param serverTs when the server stored it
     * @param type FILE_CHANGED, PTY_COMMAND, PTY_OUTPUT or GIT_PUSH_ACCEPTED
     * @param payload the raw payload JSON
     */
    public record GitEvidenceEvent(UUID eventId, UUID sessionId, Instant serverTs,
            String type, String payload) {
    }

    /**
     * A changed batch tree hash without a corresponding file event.
     * @param batchId the later batch that reports the changed tree
     * @param evidenceEventId one event from that batch, used as the flag anchor
     */
    public record TreeHashChange(UUID batchId, UUID evidenceEventId) {
    }

    /**
     * A paste or AI response used by the paste-vs-AI correlation.
     *
     * @param eventId the event
     * @param sessionId the session active for the event
     * @param serverTs when the server stored it
     * @param type EDITOR_PASTE, EDITOR_COPY, APP_FOCUS_GAINED or AI_RESPONSE
     * @param payload the raw payload JSON
     */
    public record PasteAiEvent(UUID eventId, UUID sessionId, Instant serverTs, String type, String payload) {
    }

    /**
     * A capture interruption that is firm proof of a disabled capture.
     *
     * @param eventId the event
     * @param reason the reported reason
     * @param serverTs when the server stored it
     */
    public record CaptureDisabledEvent(UUID eventId, String reason, Instant serverTs) {
    }

    /**
     * A capture health event of the agent.
     *
     * @param type CAPTURE_INTERRUPTED or CAPTURE_RESUMED
     * @param component the capturer component
     * @param reason the reported reason, or null
     * @param serverTs when the server stored it
     */
    public record CaptureHealthEvent(String type, String component, String reason, Instant serverTs) {
    }

    /**
     * A broken link of the stored client chain.
     *
     * @param sessionId the session of the broken link
     * @param eventId the event whose link is broken
     * @param seq the sequence of that event
     */
    public record BrokenChainLink(UUID sessionId, UUID eventId, long seq) {
    }
}
