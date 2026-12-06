package ar.edu.utn.frc.tup.p4.assessment.gap.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.Ed25519PublicKeyEncoding;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.EventChainFixture;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetectionService;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetector;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapReconciliationService;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapSweeper;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.SequenceGapIngestion;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapCause;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure.JdbcGapRepositoryAdapter;
import ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure.JdbcGapSourceAdapter;
import ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure.JdbcGapVerdictProjector;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentBatchReceipt;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionException;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AssessmentIngestionFailure;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.AuthenticatedAssessmentSession;
import ar.edu.utn.frc.tup.p4.assessment.ingestion.JdbcAssessmentBatchAppendAdapter;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * US #6325 (Taiga #6326, #6327, #6328) end to end over PostgreSQL: real batches go through the
 * append adapter and feed the gap module. The behavior is behind
 * {@code app.assessment.gap.accept-sequence-gaps}.
 */
@Testcontainers(disabledWithoutDocker = true)
class SequenceGapIngestionPostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(SequenceGapIngestionPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;
    private static TransactionTemplate transactionTemplate;

    private final DeviceKeyFixture device = new DeviceKeyFixture();
    private JdbcGapRepositoryAdapter gaps;
    private UUID sessionId;
    private SignedBatchFixture batches;
    private AuthenticatedAssessmentSession session;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @BeforeEach
    void insertPairedSession() {
        gaps = new JdbcGapRepositoryAdapter(jdbcTemplate);
        sessionId = UUID.randomUUID();
        String spki = Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(device.publicKeyBase64());
        jdbcTemplate.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, 'student-1', ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, sessionId.toString(), device.keyId(), spki, UUID.randomUUID(),
                Timestamp.from(Instant.now().plusSeconds(3600)),
                GENESIS_HASH, GENESIS_HASH);
        session = new AuthenticatedAssessmentSession(sessionId, device.keyId(), spki);
        batches = new SignedBatchFixture(device, sessionId);
    }

    @AfterEach
    void resetEvidence() {
        jdbcTemplate.execute("TRUNCATE TABLE assessment_events, assessment_batches, assessment_sessions CASCADE");
    }

    @Test
    @DisplayName("Given the flag is on, when a batch jumps forward, then it is accepted and one unexplained gap is recorded")
    void aForwardJumpRecordsOneUnexplainedSequenceGap() {
        JdbcAssessmentBatchAppendAdapter adapter = adapter(true);
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 9, GENESIS_HASH);
        AssessmentBatchReceipt first = adapter.appendVerified(session, batches.batch(chain.subList(0, 3), GENESIS_HASH));

        AssessmentBatchReceipt jump = adapter.appendVerified(session,
                batches.batch(chain.subList(6, 9), first.serverHash()));

        assertThat(jump.nextExpectedSeq()).isEqualTo(10);
        assertThat(gaps.findBySession(sessionId)).singleElement().satisfies(tracked -> {
            assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED);
            assertThat(tracked.gap().kind()).isEqualTo(GapKind.SEQ_GAP);
            assertThat(tracked.gap().cause()).isEqualTo(GapCause.MISSING_SEQ_RANGE);
            assertThat(tracked.gap().seqRange()).isEqualTo(new SeqRange(4, 6));
        });
        assertThat(sessionHead()).isEqualTo(9L);
        assertThat(storedSeqs()).containsExactly(1L, 2L, 3L, 7L, 8L, 9L);
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED");
    }

    @Test
    @DisplayName("Given a first batch that starts beyond seq 1, then the gap starts at seq 1")
    void aFirstBatchBeyondSeqOneRecordsTheGapFromTheStart() {
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 5, GENESIS_HASH);

        adapter(true).appendVerified(session, batches.batch(chain.subList(3, 5), GENESIS_HASH));

        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.gap().seqRange()).isEqualTo(new SeqRange(1, 3)));
    }

    @Test
    @DisplayName("Given a forward jump, the receipt hash echoed by the client is still checked")
    void aForwardJumpStillChecksThePrevReceiptHash() {
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 9, GENESIS_HASH);
        JdbcAssessmentBatchAppendAdapter adapter = adapter(true);
        adapter.appendVerified(session, batches.batch(chain.subList(0, 3), GENESIS_HASH));
        AssessmentBatch wrongReceipt = batches.batch(chain.subList(6, 9), "a".repeat(64));

        assertThatThrownBy(() -> adapter.appendVerified(session, wrongReceipt))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.CHAIN_BREAK));
        assertThat(gaps.findBySession(sessionId)).isEmpty();
        assertThat(sessionHead()).isEqualTo(3L);
    }

    @Test
    @DisplayName("Given the flag is off, a forward jump is still a CHAIN_BREAK and no gap is recorded")
    void withTheFlagOffAForwardJumpIsStillAChainBreak() {
        JdbcAssessmentBatchAppendAdapter adapter = adapter(false);
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 9, GENESIS_HASH);
        AssessmentBatchReceipt first = adapter.appendVerified(session, batches.batch(chain.subList(0, 3), GENESIS_HASH));
        AssessmentBatch jump = batches.batch(chain.subList(6, 9), first.serverHash());

        assertThatThrownBy(() -> adapter.appendVerified(session, jump))
                .isInstanceOfSatisfying(AssessmentIngestionException.class, failure -> {
                    assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.CHAIN_BREAK);
                    assertThat(failure.lastAcceptedSeq()).isEqualTo(3L);
                });
        assertThat(gaps.findBySession(sessionId)).isEmpty();
        assertThat(storedSeqs()).containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("Given contiguous batches with the flag on, no gap is recorded and a broken link is a CHAIN_BREAK")
    void contiguousBatchesKeepTheirBehaviorWithTheFlagOn() {
        JdbcAssessmentBatchAppendAdapter adapter = adapter(true);
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 6, GENESIS_HASH);
        AssessmentBatchReceipt first = adapter.appendVerified(session, batches.batch(chain.subList(0, 3), GENESIS_HASH));
        AssessmentBatch brokenLink = batches.batch(
                EventChainFixture.chain(sessionId, 4, 6, "b".repeat(64)), first.serverHash());

        assertThatThrownBy(() -> adapter.appendVerified(session, brokenLink))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.CHAIN_BREAK));
        adapter.appendVerified(session, batches.batch(chain.subList(3, 6), first.serverHash()));

        assertThat(gaps.findBySession(sessionId)).isEmpty();
        assertThat(sessionHead()).isEqualTo(6L);
    }

    @Test
    @DisplayName("Given an open gap, when the complete intact fill arrives, then it is recovered and linked to the gap")
    void aCompleteIntactLateFillIsRecovered() {
        Scenario scenario = scenarioWithGap(true);
        Map<String, Object> gapRowBefore = gapRow(scenario.gapId());

        AssessmentBatchReceipt receipt = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(3, 6), scenario.jumpReceipt()));

        // The next expected seq is the session head + 1, not the end of the fill + 1.
        assertThat(receipt.nextExpectedSeq()).isEqualTo(10L);
        assertThat(reconciliations(scenario.gapId())).singleElement().satisfies(reconciliation -> {
            assertThat(reconciliation.outcome()).isEqualTo(ReconciliationOutcome.RECOVERED);
            assertThat(reconciliation.batchId()).isEqualTo(receipt.batchId());
            assertThat(reconciliation.recovered()).isEqualTo(new SeqRange(4, 6));
        });
        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.RECONCILED));
        assertThat(gapRow(scenario.gapId())).isEqualTo(gapRowBefore);
        assertThat(storedSeqs()).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L);
        assertThat(sessionHead()).isEqualTo(9L);
        assertThat(headHash()).isEqualTo(scenario.chain().get(8).hash());
        assertThat(headReceipt()).isEqualTo(receipt.serverHash());
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED", "RECONCILED");
    }

    @Test
    @DisplayName("Given an open gap, when only part of it arrives, then it is partial and the gap stays unexplained")
    void aPartialLateFillKeepsTheGapUnexplained() {
        Scenario scenario = scenarioWithGap(true);

        adapter(true).appendVerified(session, batches.batch(scenario.chain().subList(3, 5), scenario.jumpReceipt()));

        assertThat(reconciliations(scenario.gapId())).singleElement().satisfies(reconciliation -> {
            assertThat(reconciliation.outcome()).isEqualTo(ReconciliationOutcome.PARTIAL);
            assertThat(reconciliation.recovered()).isEqualTo(new SeqRange(4, 5));
        });
        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED));
        assertThat(sessionHead()).isEqualTo(9L);
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED");
    }

    @Test
    @DisplayName("Given an open gap, when an altered fill arrives, then it is rejected as altered and not recovered")
    void anAlteredLateFillIsRejectedAsAltered() {
        Scenario scenario = scenarioWithGap(true);
        // Self-consistent hashes, but the first event does not link to the stored event 3: the batch
        // hasher accepts it, the reconciliation does not.
        List<ClientEventEnvelope> altered = EventChainFixture.chain(sessionId, 4, 6, "b".repeat(64));

        adapter(true).appendVerified(session, batches.batch(altered, scenario.jumpReceipt()));

        assertThat(reconciliations(scenario.gapId())).singleElement()
                .satisfies(reconciliation -> {
                    assertThat(reconciliation.outcome()).isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
                    assertThat(reconciliation.recovered()).isNull();
                });
        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED));
        assertThat(sessionHead()).isEqualTo(9L);
    }

    @Test
    @DisplayName("Given a gap filled by several batches, when the last one completes it, then it is reconciled")
    void aGapFilledByTwoBatchesIsReconciledWithoutAResidualGap() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatchReceipt first = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(3, 4), scenario.jumpReceipt()));
        Map<String, Object> gapRowBefore = gapRow(scenario.gapId());

        AssessmentBatchReceipt second = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(4, 6), first.serverHash()));
        sweeper().sweepGaps();

        assertThat(reconciliations(scenario.gapId())).extracting(GapReconciliation::outcome)
                .containsExactly(ReconciliationOutcome.PARTIAL, ReconciliationOutcome.RECOVERED);
        assertThat(reconciliations(scenario.gapId()).get(1).recovered()).isEqualTo(new SeqRange(4, 6));
        assertThat(reconciliations(scenario.gapId()).get(1).batchId()).isEqualTo(second.batchId());
        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.RECONCILED));
        assertThat(gapRow(scenario.gapId())).isEqualTo(gapRowBefore);
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED", "RECONCILED");
        assertThat(reconciledVerdictReference()).isEqualTo(unexplainedVerdictId());
    }

    @Test
    @DisplayName("Given fills that arrive out of order, the batch that completes the range reconciles it")
    void theOrderOfTheFillBatchesDoesNotMatter() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatchReceipt first = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(3, 4), scenario.jumpReceipt()));
        AssessmentBatchReceipt second = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(5, 6), first.serverHash()));

        adapter(true).appendVerified(session, batches.batch(scenario.chain().subList(4, 5), second.serverHash()));

        assertThat(reconciliations(scenario.gapId())).extracting(GapReconciliation::outcome)
                .containsExactly(ReconciliationOutcome.PARTIAL, ReconciliationOutcome.PARTIAL,
                        ReconciliationOutcome.RECOVERED);
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED", "RECONCILED");
    }

    @Test
    @DisplayName("Given an incomplete multi-batch fill, the gap stays partial and unexplained and no residual gap appears")
    void anIncompleteMultiBatchFillStaysPartial() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatchReceipt first = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(3, 4), scenario.jumpReceipt()));

        adapter(true).appendVerified(session, batches.batch(scenario.chain().subList(4, 5), first.serverHash()));
        sweeper().sweepGaps();

        assertThat(reconciliations(scenario.gapId())).extracting(GapReconciliation::outcome)
                .containsExactly(ReconciliationOutcome.PARTIAL, ReconciliationOutcome.PARTIAL);
        assertThat(gaps.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED));
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED");
    }

    @Test
    @DisplayName("Given a stored altered fill, a later intact fill cannot reconcile the gap")
    void anAlteredBatchBlocksTheReconciliation() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatchReceipt first = adapter(true).appendVerified(session,
                batches.batch(EventChainFixture.chain(sessionId, 4, 4, "b".repeat(64)), scenario.jumpReceipt()));

        adapter(true).appendVerified(session, batches.batch(scenario.chain().subList(4, 6), first.serverHash()));

        assertThat(reconciliations(scenario.gapId())).extracting(GapReconciliation::outcome)
                .doesNotContain(ReconciliationOutcome.RECOVERED);
        assertThat(verdictStatuses()).containsExactly("UNEXPLAINED");
    }

    @Test
    @DisplayName("Given a late fill, the session head never moves backward")
    void aLateFillNeverMovesTheClientHeadBackward() {
        Scenario scenario = scenarioWithGap(true);
        String hashBefore = headHash();

        adapter(true).appendVerified(session, batches.batch(scenario.chain().subList(3, 4), scenario.jumpReceipt()));

        assertThat(sessionHead()).isEqualTo(9L);
        assertThat(headHash()).isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("Given a retry of an accepted late fill, the original receipt returns and nothing is reconciled twice")
    void anExactRetryOfALateFillIsIdempotent() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatch fill = batches.batch(scenario.chain().subList(3, 6), scenario.jumpReceipt());
        AssessmentBatchReceipt first = adapter(true).appendVerified(session, fill);

        AssessmentBatchReceipt retry = adapter(true).appendVerified(session, fill);

        assertThat(retry).isEqualTo(first);
        assertThat(retry.nextExpectedSeq()).isEqualTo(10L);
        assertThat(reconciliations(scenario.gapId())).hasSize(1);
    }

    @Test
    @DisplayName("Given a retry of a contiguous batch after more batches, the receipt keeps its own next seq")
    void aContiguousRetryKeepsItsOriginalNextSeq() {
        JdbcAssessmentBatchAppendAdapter adapter = adapter(true);
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 6, GENESIS_HASH);
        AssessmentBatch firstBatch = batches.batch(chain.subList(0, 3), GENESIS_HASH);
        AssessmentBatchReceipt first = adapter.appendVerified(session, firstBatch);
        adapter.appendVerified(session, batches.batch(chain.subList(3, 6), first.serverHash()));

        assertThat(adapter.appendVerified(session, firstBatch).nextExpectedSeq()).isEqualTo(4L);
    }

    @Test
    @DisplayName("Given the flag is off, a late fill is still a REPLAY and nothing is stored")
    void withTheFlagOffALateFillIsStillAReplay() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatch fill = batches.batch(scenario.chain().subList(3, 6), scenario.jumpReceipt());

        assertThatThrownBy(() -> adapter(false).appendVerified(session, fill))
                .isInstanceOfSatisfying(AssessmentIngestionException.class, failure -> {
                    assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.REPLAY);
                    assertThat(failure.lastAcceptedSeq()).isEqualTo(9L);
                });
        assertThat(reconciliations(scenario.gapId())).isEmpty();
        assertThat(storedSeqs()).containsExactly(1L, 2L, 3L, 7L, 8L, 9L);
    }

    @Test
    @DisplayName("Given a batch that is not entirely inside an open gap, it stays a REPLAY")
    void batchesOutsideTheGapStayReplays() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatch straddling = batches.batch(scenario.chain().subList(1, 5), scenario.jumpReceipt());

        assertThatThrownBy(() -> adapter(true).appendVerified(session, straddling))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.REPLAY));
        assertThat(reconciliations(scenario.gapId())).isEmpty();
        assertThat(storedSeqs()).containsExactly(1L, 2L, 3L, 7L, 8L, 9L);
    }

    @Test
    @DisplayName("Given a second fill over seqs a first fill already stored, it stays a REPLAY")
    void aSecondFillOverStoredSeqsIsAReplay() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatchReceipt first = adapter(true).appendVerified(session,
                batches.batch(scenario.chain().subList(3, 5), scenario.jumpReceipt()));
        AssessmentBatch overlapping = batches.batch(scenario.chain().subList(4, 6), first.serverHash());

        assertThatThrownBy(() -> adapter(true).appendVerified(session, overlapping))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.REPLAY));
        assertThat(reconciliations(scenario.gapId())).hasSize(1);
    }

    @Test
    @DisplayName("Given a late fill with a wrong receipt hash, it is a CHAIN_BREAK and nothing is stored")
    void aLateFillStillChecksThePrevReceiptHash() {
        Scenario scenario = scenarioWithGap(true);
        AssessmentBatch wrongReceipt = batches.batch(scenario.chain().subList(3, 6), "c".repeat(64));

        assertThatThrownBy(() -> adapter(true).appendVerified(session, wrongReceipt))
                .isInstanceOfSatisfying(AssessmentIngestionException.class,
                        failure -> assertThat(failure.category()).isEqualTo(AssessmentIngestionFailure.CHAIN_BREAK));
        assertThat(reconciliations(scenario.gapId())).isEmpty();
        assertThat(storedSeqs()).hasSize(6);
    }

    /** Stores seqs 1..3, then jumps to 7..9, which leaves the open gap 4..6. */
    private Scenario scenarioWithGap(boolean flag) {
        JdbcAssessmentBatchAppendAdapter adapter = adapter(flag);
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 9, GENESIS_HASH);
        AssessmentBatchReceipt first = adapter.appendVerified(session, batches.batch(chain.subList(0, 3), GENESIS_HASH));
        AssessmentBatchReceipt jump = adapter.appendVerified(session,
                batches.batch(chain.subList(6, 9), first.serverHash()));
        UUID gapId = gaps.findBySession(sessionId).get(0).gap().id();
        return new Scenario(chain, jump.serverHash(), gapId);
    }

    private record Scenario(List<ClientEventEnvelope> chain, String jumpReceipt, UUID gapId) {
    }

    private GapSweeper sweeper() {
        JdbcGapSourceAdapter source = new JdbcGapSourceAdapter(jdbcTemplate);
        AssessmentProperties properties = new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment",
                "env:PEPPER", 10, Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(),
                        Duration.ofHours(2)), SessionPropertiesFixture.defaults());
        return new GapSweeper(source, new GapDetectionService(source, gaps, new GapDetector(), properties),
                Clock.systemUTC());
    }

    private String unexplainedVerdictId() {
        return jdbcTemplate.queryForObject(verdictSql("UNEXPLAINED", "event_id::text"), String.class, sessionId);
    }

    private String reconciledVerdictReference() {
        return jdbcTemplate.queryForObject(verdictSql("RECONCILED", "payload ->> 'refersToEventId'"),
                String.class, sessionId);
    }

    private static String verdictSql(String status, String column) {
        return "SELECT " + column + " FROM assessment_events WHERE session_id = ? AND stream = 'SERVER' "
                + "AND event_type = 'GAP_VERDICT' AND payload ->> 'status' = '" + status + "'";
    }

    private List<String> verdictStatuses() {
        return jdbcTemplate.queryForList("""
                SELECT payload ->> 'status' FROM assessment_events
                WHERE session_id = ? AND stream = 'SERVER' AND event_type = 'GAP_VERDICT'
                ORDER BY seq
                """, String.class, sessionId);
    }

    private List<GapReconciliation> reconciliations(UUID gapId) {
        return gaps.findReconciliations(gapId);
    }

    private Map<String, Object> gapRow(UUID gapId) {
        return jdbcTemplate.queryForMap("SELECT * FROM assessment_gaps WHERE gap_id = ?", gapId);
    }

    private String headHash() {
        return jdbcTemplate.queryForObject(
                "SELECT last_client_hash FROM assessment_sessions WHERE session_id = ?", String.class, sessionId).trim();
    }

    private String headReceipt() {
        return jdbcTemplate.queryForObject(
                "SELECT last_server_hash FROM assessment_sessions WHERE session_id = ?", String.class, sessionId).trim();
    }

    private JdbcAssessmentBatchAppendAdapter adapter(boolean acceptSequenceGaps) {
        JdbcGapSourceAdapter source = new JdbcGapSourceAdapter(jdbcTemplate);
        SequenceGapIngestion sequenceGaps = new SequenceGapIngestion(gaps, source,
                new GapReconciliationService(gaps, source, Clock.systemUTC()),
                new JdbcGapVerdictProjector(jdbcTemplate, new JdbcServerEventAppender(jdbcTemplate)),
                Clock.systemUTC(), acceptSequenceGaps);
        return new JdbcAssessmentBatchAppendAdapter(jdbcTemplate, transactionTemplate, Duration.ofMinutes(10),
                sequenceGaps);
    }

    private long sessionHead() {
        Long head = jdbcTemplate.queryForObject(
                "SELECT last_client_seq FROM assessment_sessions WHERE session_id = ?", Long.class, sessionId);
        return head == null ? -1L : head;
    }

    private List<Long> storedSeqs() {
        return jdbcTemplate.queryForList(
                "SELECT seq FROM assessment_events WHERE session_id = ? AND stream = 'CLIENT' ORDER BY seq",
                Long.class, sessionId);
    }
}
