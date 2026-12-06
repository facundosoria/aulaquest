package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.SequenceGapIngestion;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;

/** PostgreSQL adapter for transactionally appending a batch and its events. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class JdbcAssessmentBatchAppendAdapter implements AssessmentBatchAppendPort {

    /** Receipt cadence selected by the assessment-session contract defaults. */
    private static final int DEFAULT_HEARTBEAT_INTERVAL_SEC = 20;
    /** Accepted SESSION lifecycle value. */
    private static final String ACTIVE = "ACTIVE";
    /** Grace-period SESSION lifecycle value. */
    private static final String ENDED = "ENDED";
    /** Provisioning phase of an attempt whose student workspace exists. */
    private static final String READY = "READY";
    /** Maps a locked PostgreSQL session row into its current append state. */
    private static final RowMapper<LockedSession> SESSION_MAPPER = (row, rowNumber) -> new LockedSession(
            UUID.fromString(row.getString("session_id")),
            row.getString("device_key_id"),
            row.getString("device_public_key"),
            row.getString("state"),
            row.getTimestamp("token_expires_at").toInstant(),
            row.getTimestamp("ended_at") == null ? null : row.getTimestamp("ended_at").toInstant(),
            row.getLong("last_client_seq"),
            row.getString("last_client_hash").trim(),
            row.getString("last_server_hash").trim());

    /** JDBC access through the existing application datasource. */
    private final JdbcTemplate jdbcTemplate;
    /** Transaction boundary over the existing application datasource. */
    private final TransactionTemplate transactionTemplate;
    /** Configured post-submit flush interval. */
    private final Duration flushGrace;
    /** Gap module entry point, or null when sequence gaps are never accepted. */
    private final SequenceGapIngestion sequenceGaps;

    /**
     * Creates the PostgreSQL append adapter without the gap module: a forward jump stays a
     * {@code CHAIN_BREAK} and an old seq stays a {@code REPLAY}.
     *
     * @param assessmentJdbcTemplate shared datasource JDBC operations
     * @param assessmentTransactionTemplate shared datasource transaction boundary
     * @param configuredFlushGrace post-submit ingestion window
     */
    public JdbcAssessmentBatchAppendAdapter(JdbcTemplate assessmentJdbcTemplate,
            TransactionTemplate assessmentTransactionTemplate, Duration configuredFlushGrace) {
        this(assessmentJdbcTemplate, assessmentTransactionTemplate, configuredFlushGrace, null);
    }

    /**
     * Creates the PostgreSQL append adapter.
     *
     * @param assessmentJdbcTemplate shared datasource JDBC operations
     * @param assessmentTransactionTemplate shared datasource transaction boundary
     * @param configuredFlushGrace post-submit ingestion window
     * @param gapIngestion gap module entry point; it also carries the
     *        {@code app.assessment.gap.accept-sequence-gaps} flag
     */
    @Autowired
    public JdbcAssessmentBatchAppendAdapter(JdbcTemplate assessmentJdbcTemplate,
            TransactionTemplate assessmentTransactionTemplate,
            @Value("${app.assessment.session.flush-grace:PT10M}") Duration configuredFlushGrace,
            SequenceGapIngestion gapIngestion) {
        this.jdbcTemplate = assessmentJdbcTemplate;
        this.transactionTemplate = assessmentTransactionTemplate;
        this.flushGrace = configuredFlushGrace;
        this.sequenceGaps = gapIngestion;
    }

    /**
     * Appends all batch evidence and receipt data atomically.
     *
     * @param authenticatedSession authenticated token/session identity
     * @param batch cryptographically verified client batch
     * @return persisted server receipt
     */
    @Override
    public AssessmentAppendResult appendWithDisposition(AuthenticatedAssessmentSession authenticatedSession,
            AssessmentBatch batch) {
        AssessmentAppendResult receipt = transactionTemplate.execute(status -> appendWithinTransaction(
                authenticatedSession, batch));
        if (receipt == null) {
            throw new IllegalStateException("Assessment batch transaction returned no receipt");
        }
        return receipt;
    }

    private AssessmentAppendResult appendWithinTransaction(AuthenticatedAssessmentSession authenticatedSession,
            AssessmentBatch batch) {
        LockedSession session = lockSession(batch.sessionId());
        if (!session.sessionId().equals(authenticatedSession.sessionId())) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.SESSION_MISMATCH);
        }
        if (!session.deviceKeyId().equals(authenticatedSession.deviceKeyId())
                || !session.devicePublicKeyBase64().equals(authenticatedSession.devicePublicKeyBase64())) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.DEVICE_KEY_MISMATCH);
        }
        AssessmentBatchReceipt previousReceipt = findPreviousReceipt(batch, session);
        if (previousReceipt != null) {
            return new AssessmentAppendResult(previousReceipt, false, null);
        }
        ensureSessionAcceptsIngestion(session, Instant.now());
        ensureWorkspaceReady(session.sessionId());
        Placement placement = place(session, batch);
        if (!batch.prevReceiptHash().equals(session.lastServerHash())) {
            throw chainPositionFailure(AssessmentIngestionFailure.CHAIN_BREAK, session);
        }

        Instant serverTs = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        long skewMs = serverTs.toEpochMilli() - Instant.parse(batch.clientSentAt()).toEpochMilli();
        String serverHash = hashReceipt(session.lastServerHash(), batch.batchHash(), serverTs);
        insertBatch(batch, serverTs, serverHash, skewMs, session.state());
        for (ClientEventEnvelope event : batch.events()) {
            try {
                insertEvent(event, serverTs, batch.batchId());
            } catch (DuplicateKeyException duplicateEventId) {
                throw new AssessmentIngestionException(AssessmentIngestionFailure.EVENT_ID_CONFLICT,
                        duplicateEventId);
            }
        }
        if (placement.filledGap() != null) {
            reconcileLateFill(placement.filledGap(), batch);
            updateReceiptHead(batch.sessionId(), serverHash);
        } else {
            if (placement.forwardJump()) {
                sequenceGaps.recordForwardJump(batch.sessionId(), session.lastClientSeq(), batch.firstSeq());
            }
            updateSessionHead(batch, serverHash);
        }
        long nextExpectedSeq = placement.filledGap() == null ? batch.lastSeq() + 1 : session.lastClientSeq() + 1;
        return new AssessmentAppendResult(
                receipt(batch, nextExpectedSeq, serverTs, serverHash, skewMs, session.state(), List.of()),
                true, placement.disposition());
    }

    /**
     * Decides where the batch sits against the stored client chain. Rejects what cannot be stored:
     * an old seq that fills no open gap is a REPLAY, and a jump or a broken link with the flag off,
     * or a broken link on a contiguous batch, is a CHAIN_BREAK. Across an accepted jump the first
     * prevHash points at an event the server never stored, so it is not compared with the head; a
     * late fill is judged by the gap reconciliation instead.
     *
     * @param session the locked session
     * @param batch the verified batch
     * @return where the batch sits
     */
    private Placement place(LockedSession session, AssessmentBatch batch) {
        if (batch.firstSeq() <= session.lastClientSeq()) {
            return Placement.lateFill(openGapFilledBy(batch).orElseThrow(
                    () -> chainPositionFailure(AssessmentIngestionFailure.REPLAY, session)));
        }
        if (batch.firstSeq() != session.lastClientSeq() + 1) {
            if (!acceptsSequenceGaps()) {
                throw chainPositionFailure(AssessmentIngestionFailure.CHAIN_BREAK, session);
            }
            return Placement.FORWARD_JUMP;
        }
        if (!batch.events().get(0).prevHash().equals(session.lastClientHash())) {
            throw chainPositionFailure(AssessmentIngestionFailure.CHAIN_BREAK, session);
        }
        return Placement.CONTIGUOUS;
    }

    private Optional<AssessmentGap> openGapFilledBy(AssessmentBatch batch) {
        if (!acceptsSequenceGaps()) {
            return Optional.empty();
        }
        return sequenceGaps.openGapFilledBy(batch.sessionId(), batch.firstSeq(), batch.lastSeq());
    }

    private boolean acceptsSequenceGaps() {
        return sequenceGaps != null && sequenceGaps.enabled();
    }

    private LockedSession lockSession(UUID sessionId) {
        try {
            return jdbcTemplate.queryForObject("""
                    SELECT session_id, device_key_id, device_public_key, state, token_expires_at, ended_at,
                           last_client_seq, last_client_hash, last_server_hash
                    FROM assessment_sessions
                    WHERE session_id = ?
                    FOR UPDATE
                    """, SESSION_MAPPER, sessionId);
        } catch (EmptyResultDataAccessException exception) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.SESSION_MISMATCH, exception);
        }
    }

    private AssessmentIngestionException chainPositionFailure(AssessmentIngestionFailure failure, LockedSession session) {
        return new AssessmentIngestionException(failure, session.lastClientSeq(), session.lastClientHash(),
                session.lastServerHash());
    }

    private void ensureSessionAcceptsIngestion(LockedSession session, Instant now) {
        if (ACTIVE.equals(session.state()) && now.isBefore(session.expiresAt())) {
            return;
        }
        if (ENDED.equals(session.state()) && session.endedAt() != null
                && now.isBefore(session.endedAt().plus(flushGrace))) {
            return;
        }
        throw new AssessmentIngestionException(AssessmentIngestionFailure.SESSION_NOT_ACTIVE);
    }

    /**
     * Refuses evidence while the student workspace of the attempt is still being
     * prepared in the background (or its provisioning failed): nothing may be
     * recorded against a repository that does not exist. A session without an
     * attempt row is left to the gates that own that error.
     * @param sessionId the locked session
     */
    void ensureWorkspaceReady(UUID sessionId) {
        String status = jdbcTemplate.query("""
                SELECT a.provisioning_status
                FROM assessment_sessions s
                JOIN attempts a ON a.attempt_id = s.attempt_id
                WHERE s.session_id = ?
                """, (ResultSetExtractor<String>) resultSet -> {
            if (!resultSet.next()) {
                return READY;
            }
            return resultSet.getString(1);
        }, sessionId);
        if (!acceptsEvidence(status)) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.WORKSPACE_NOT_READY);
        }
    }

    /**
     * Tells whether a provisioning phase accepts evidence: a legacy or flag-off
     * attempt (no phase, or READY) accepts it; a workspace being prepared or
     * failed does not.
     * @param provisioningStatus the stored phase, null for a legacy row
     * @return {@code true} when evidence may be recorded
     */
    static boolean acceptsEvidence(String provisioningStatus) {
        return provisioningStatus == null || READY.equals(provisioningStatus);
    }

    /**
     * Finds the receipt of an already accepted batch. The next expected seq of a late fill is the
     * session head + 1 at the time of the call (no column keeps the one of the first delivery), so
     * a retry after more batches can differ from the original receipt, by design; it never goes
     * below {@code last_seq + 1}. Other batches keep {@code last_seq + 1}.
     *
     * @param batch the retried batch
     * @param session the locked session
     * @return the stored receipt, or null when the batch is new
     */
    private AssessmentBatchReceipt findPreviousReceipt(AssessmentBatch batch, LockedSession session) {
        List<AssessmentBatchReceipt> receipts = jdbcTemplate.query("""
                SELECT batch_id, session_id, first_seq, last_seq, last_seq + 1 AS next_expected_seq,
                       EXISTS (SELECT 1 FROM assessment_gaps g
                               WHERE g.session_id = assessment_batches.session_id AND g.kind = 'SEQ_GAP'
                                 AND g.from_seq <= first_seq AND g.to_seq >= last_seq) AS late_fill,
                       accepted_at, server_hash, receipt_verdicts::text AS receipt_verdicts,
                       receipt_session_state, heartbeat_interval_sec, skew_ms, batch_hash
                FROM assessment_batches
                WHERE session_id = ? AND batch_id = ?
                """, (row, rowNumber) -> {
                    String storedHash = row.getString("batch_hash").trim();
                    if (!storedHash.equals(batch.batchHash())) {
                        throw new AssessmentIngestionException(AssessmentIngestionFailure.IDEMPOTENCY_CONFLICT);
                    }
                    return new AssessmentBatchReceipt(UUID.fromString(row.getString("batch_id")),
                            UUID.fromString(row.getString("session_id")), row.getLong("first_seq"),
                            row.getLong("last_seq"),
                            row.getBoolean("late_fill")
                                    ? Math.max(row.getLong("next_expected_seq"), session.lastClientSeq() + 1)
                                    : row.getLong("next_expected_seq"),
                            row.getTimestamp("accepted_at").toInstant(), row.getString("server_hash").trim(),
                            List.of(), row.getString("receipt_session_state"),
                            row.getInt("heartbeat_interval_sec"), row.getLong("skew_ms"));
                }, batch.sessionId(), batch.batchId());
        return receipts.isEmpty() ? null : receipts.get(0);
    }

    private void insertBatch(AssessmentBatch batch, Instant acceptedAt, String serverHash, long skewMs,
            String sessionState) {
        jdbcTemplate.update("""
                INSERT INTO assessment_batches (
                    session_id, batch_id, batch_hash, first_seq, last_seq, tree_hash,
                    prev_receipt_hash, accepted_at, server_hash, skew_ms,
                    receipt_verdicts, receipt_session_state, heartbeat_interval_sec)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST('[]' AS jsonb), ?, ?)
                """, batch.sessionId(), batch.batchId(), batch.batchHash(), batch.firstSeq(), batch.lastSeq(),
                batch.treeHash(), batch.prevReceiptHash(), Timestamp.from(acceptedAt), serverHash, skewMs,
                sessionState, DEFAULT_HEARTBEAT_INTERVAL_SEC);
    }

    private void insertEvent(ClientEventEnvelope event, Instant serverTs, UUID batchId) {
        String payloadJson = new String(JcsCanonicalizer.canonicalize(event.payload()), StandardCharsets.UTF_8);
        jdbcTemplate.update("""
                INSERT INTO assessment_events (
                    event_id, session_id, stream, seq, client_ts, server_ts, event_type,
                    type_version, payload, payload_canonical, payload_hash, prev_hash, event_hash,
                    source, confidence, batch_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, 'CLIENT_REPORTED', ?)
                """, event.eventId(), event.sessionId(), event.stream().name(), event.seq(),
                Timestamp.from(Instant.parse(event.clientTs())), Timestamp.from(serverTs), event.type(),
                event.typeVersion(), payloadJson, payloadJson,
                event.payloadHash(), event.prevHash(), event.hash(), event.source().name(), batchId);
    }

    private void reconcileLateFill(AssessmentGap gap, AssessmentBatch batch) {
        try {
            sequenceGaps.reconcileLateFill(gap, batch.batchId(), batch.events());
        } catch (IllegalArgumentException invalidFill) {
            throw new AssessmentIngestionException(AssessmentIngestionFailure.MALFORMED, invalidFill);
        }
    }

    /**
     * A late fill adds a receipt but never moves the client head: last_client_seq must not regress.
     *
     * @param sessionId the session whose receipt head advances
     * @param serverHash receipt hash of the late fill batch
     */
    private void updateReceiptHead(UUID sessionId, String serverHash) {
        jdbcTemplate.update("UPDATE assessment_sessions SET last_server_hash = ? WHERE session_id = ?",
                serverHash, sessionId);
    }

    private void updateSessionHead(AssessmentBatch batch, String serverHash) {
        ClientEventEnvelope lastEvent = batch.events().get(batch.events().size() - 1);
        jdbcTemplate.update("""
                UPDATE assessment_sessions
                SET last_client_seq = ?, last_client_hash = ?, last_server_hash = ?
                WHERE session_id = ?
                """, lastEvent.seq(), lastEvent.hash(), serverHash, batch.sessionId());
    }

    private AssessmentBatchReceipt receipt(AssessmentBatch batch, long nextExpectedSeq, Instant serverTs,
            String serverHash, long skewMs, String sessionState, List<AssessmentReceiptVerdict> verdicts) {
        return new AssessmentBatchReceipt(batch.batchId(), batch.sessionId(), batch.firstSeq(), batch.lastSeq(),
                nextExpectedSeq, serverTs, serverHash, verdicts, sessionState,
                DEFAULT_HEARTBEAT_INTERVAL_SEC, skewMs);
    }

    private String hashReceipt(String previousServerHash, String batchHash, Instant serverTs) {
        return AssessmentReceiptHash.calculate(previousServerHash, batchHash,
                AssessmentBatchReceiptResponse.formatServerTimestamp(serverTs));
    }

    /**
     * Position of a batch against the stored chain.
     *
     * @param forwardJump true when the batch starts beyond the expected seq
     * @param filledGap the open gap a late fill covers, or null when the batch is not a late fill
     */
    private record Placement(boolean forwardJump, AssessmentGap filledGap) {
        /** Next seq of the stored chain. */
        private static final Placement CONTIGUOUS = new Placement(false, null);
        /** Starts beyond the expected seq. */
        private static final Placement FORWARD_JUMP = new Placement(true, null);

        private static Placement lateFill(AssessmentGap gap) {
            return new Placement(false, gap);
        }

        /** Maps the stored chain placement to its bounded ingestion label.
         * @return disposition corresponding to the stored placement
         */
        private AssessmentAppendResult.Placement disposition() {
            if (filledGap != null) {
                return AssessmentAppendResult.Placement.LATE_FILL;
            }
            return forwardJump ? AssessmentAppendResult.Placement.FORWARD_JUMP
                    : AssessmentAppendResult.Placement.CONTIGUOUS;
        }
    }

    private record LockedSession(UUID sessionId, String deviceKeyId, String devicePublicKeyBase64, String state,
            Instant expiresAt, Instant endedAt, long lastClientSeq, String lastClientHash,
            String lastServerHash) {
    }
}
