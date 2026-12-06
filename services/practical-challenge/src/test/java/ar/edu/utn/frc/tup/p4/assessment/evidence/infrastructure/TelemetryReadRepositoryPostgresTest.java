package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.limits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real PostgreSQL snapshots, native aggregation, V44 compatibility and authenticated erasure semantics. */
@Testcontainers(disabledWithoutDocker = true)
class TelemetryReadRepositoryPostgresTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TelemetryReadRepositoryPostgresTest.class);
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static JdbcTemplate jdbc;
    private static TelemetryReadRepository repository;

    @BeforeAll
    static void migrate() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        repository = new TelemetryReadRepository(jdbc, limits());
    }

    @Test
    void groupsFactsAtReceiptTimeExcludesUpperEdgeAndDoesNotSelectPayloads() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        event(session, "CLIENT", 1, 1, "FILE_CHANGED", "{\"content\":\"PRIVATE_CANARY\"}");
        event(session, "SERVER", 1, 2, "SESSION_STATE_CHANGED", "{\"to\":\"OFFLINE\"}");
        event(session, "CLIENT", 2, 10, "FILE_CHANGED", "{}");
        var range = new Range(START, START.plusSeconds(10));
        var facts = repository.inSnapshot(() -> repository.events(attempt, range, 5));
        assertThat(facts).hasSize(2);
        assertThat(facts).allMatch(fact -> fact.value() == 1);
        assertThat(facts.toString()).doesNotContain("PRIVATE_CANARY");
        assertThat(repository.events(UUID.randomUUID().toString(), range, 5)).isEmpty();
        assertThat(repository.transitions(attempt)).singleElement().satisfies(fact ->
                assertThat(fact.liveness()).isEqualTo("OFFLINE"));
        assertThat(repository.sessions(attempt)).singleElement().satisfies(lane -> assertThat(lane.id()).isEqualTo(session));
        assertThat(repository.boundaryContext(attempt, range)).isNotEmpty().allMatch(edge -> edge.sessionId().equals(session));
        assertThat(repository.freshness(attempt, START)).anySatisfy(source -> {
            assertThat(source.source()).isEqualTo("EVENTS");
            assertThat(source.latestRecordedAt()).isEqualTo(START.plusSeconds(10));
        });
    }

    @Test
    void databaseCancelsSlowStatementsAndLeavesSubsequentReadsUsable() {
        assertThatThrownBy(() -> repository.inSnapshot(() -> jdbc.queryForObject("SELECT pg_sleep(10)", String.class)))
                .isInstanceOf(DataAccessException.class);
        assertThat(repository.inSnapshot(() -> jdbc.queryForObject("SELECT 1", Integer.class))).isEqualTo(1);
    }

    @Test
    void snapshotIsReadOnlyRepeatableAndItsStatementTimeoutDoesNotLeak() {
        repository.inSnapshot(() -> {
            assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("repeatable read");
            assertThat(jdbc.queryForObject("SHOW transaction_read_only", String.class)).isEqualTo("on");
            assertThat(jdbc.queryForObject("SHOW statement_timeout", String.class)).isEqualTo("2s");
            return null;
        });
        assertThat(jdbc.queryForObject("SHOW statement_timeout", String.class)).isEqualTo("0");
        assertThatThrownBy(() -> repository.inSnapshot(() -> jdbc.update("DELETE FROM assessment_events WHERE false")))
                .isInstanceOf(DataAccessException.class).hasRootCauseMessage("ERROR: cannot execute DELETE in a read-only transaction");
    }

    @Test
    void acceptedBatchPrimaryKeyCannotDoubleCountExactRetryAndSkewKeepsItsSign() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        UUID batch = batch(session, 1, -7000);
        UUID original = event(session, "CLIENT", 1, 1, "HEARTBEAT", "{}", batch);
        jdbc.update("""
                INSERT INTO assessment_batches SELECT * FROM assessment_batches WHERE batch_id = ?
                ON CONFLICT DO NOTHING
                """, batch);
        assertThat(repository.batches(attempt)).singleElement().satisfies(value -> {
            assertThat(value.id()).isEqualTo(batch);
            assertThat(value.skewMs()).isEqualTo(-7000);
        });
        var episodes = ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryClockEpisodes.project(
                repository.batches(attempt), List.of(), repository.sessions(attempt),
                new Range(START, START.plusSeconds(60)), 5000, Duration.ofMinutes(2));
        var references = repository.episodeReferences(attempt, episodes);
        assertThat(references.values()).singleElement().satisfies(reference -> assertThat(reference.sourceId()).isEqualTo(original));
        assertThat(repository.episodeReferences(UUID.randomUUID().toString(), episodes)).isEmpty();
        assertThat(repository.episodeReferences(attempt, List.of())).isEmpty();
    }

    @Test
    void captureAndBufferProjectionAllowlistDiagnosticsInsteadOfReturningArbitraryText() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        event(session, "CLIENT", 1, 1, "CAPTURE_INTERRUPTED",
                "{\"component\":\"pty\",\"reason\":\"permission_denied\",\"details\":\"SECRET_CANARY\"}");
        event(session, "CLIENT", 2, 2, "CAPTURE_RESUMED",
                "{\"component\":\"SECRET_COMPONENT\",\"reason\":\"SECRET_REASON\"}");
        event(session, "CLIENT", 3, 3, "BUFFER_RESUMED", "{\"cause\":\"disk_full\",\"bufferedCount\":12}");
        event(session, "CLIENT", 4, 4, "BUFFER_RESUMED", "{\"cause\":\"PRIVATE_CAUSE\",\"bufferedCount\":-1}");
        var facts = repository.transitions(attempt);
        assertThat(facts.getFirst().component()).isEqualTo("PTY");
        assertThat(facts.getFirst().reasonCode()).isEqualTo("PERMISSION_DENIED");
        assertThat(facts.get(1).component()).isNull();
        assertThat(facts.get(1).reasonCode()).isEqualTo("UNDETERMINED");
        assertThat(facts.get(2).pendingCount()).isEqualTo(12);
        assertThat(facts.get(3).pendingCount()).isNull();
        assertThat(facts.toString()).doesNotContain("SECRET", "PRIVATE_CAUSE");
    }

    @Test
    void mutableTutorFinalizationRewritesOriginalCreatedBucketIncludingEveryOutcome() {
        String attempt = attempt();
        for (var outcome : ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome.values()) {
            jdbc.update("""
                    INSERT INTO tutor_interactions (interaction_id, attempt_id, challenge_id, learner_id,
                        modality, risk_level, content, created_at, outcome)
                    VALUES (?, ?, ?, ?, 'SOCRATIC_TUTOR', 'LOW', 'PRIVATE_QUESTION', ?, ?)
                    """, UUID.randomUUID(), attempt, UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                    Timestamp.from(START.plusSeconds(1)), outcome.name());
        }
        var range = new Range(START, START.plusSeconds(60));
        int outcomes = ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome.values().length;
        assertThat(repository.tutor(attempt, range, 60)).hasSize(outcomes);
        jdbc.update("UPDATE tutor_interactions SET outcome = 'COMPLETED', finished_at = ? WHERE attempt_id = ? AND outcome = 'PENDING'",
                Timestamp.from(START.plusSeconds(120)), attempt);
        assertThat(repository.tutor(attempt, range, 60)).hasSize(outcomes - 1).anySatisfy(fact -> {
            assertThat(fact.outcome()).isEqualTo("COMPLETED");
            assertThat(fact.value()).isEqualTo(2);
            assertThat(fact.bucket()).isEqualTo(START);
        });
    }

    @Test
    void sequenceGapContextStaysWithinSessionAndRecoveryUsesStoredReconciliations() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        UUID before = event(session, "CLIENT", 1, 1, "HEARTBEAT", "{}");
        UUID after = event(session, "CLIENT", 5, 50, "HEARTBEAT", "{}");
        event(session(attempt), "CLIENT", 2, 20, "HEARTBEAT", "{}");
        UUID gap = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_gaps (gap_id, session_id, kind, from_seq, to_seq, cause, detected_at)
                VALUES (?, ?, 'SEQ_GAP', 2, 4, 'UNDETERMINED', ?)
                """, gap, session, Timestamp.from(START.plusSeconds(10)));
        var facts = repository.gaps(attempt);
        assertThat(facts).singleElement().satisfies(value -> {
            assertThat(value.from()).isNull();
            assertThat(value.before().sourceId()).isEqualTo(before);
            assertThat(value.after().sourceId()).isEqualTo(after);
            assertThat(value.recovery()).isEqualTo("UNEXPLAINED");
        });
        reconcile(gap, "PARTIAL", 2, 2);
        assertThat(repository.gaps(attempt).getFirst().recovery()).isEqualTo("PARTIAL");
        reconcile(gap, "RECOVERED", 2, 4);
        assertThat(repository.gaps(attempt).getFirst().recovery()).isEqualTo("RECOVERED");
    }

    @Test
    void heartbeatGapRetainsRecordedTimesAndSessionScopedBoundaryEnvelopes() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        UUID before = event(session, "CLIENT", 1, 1, "HEARTBEAT", "{}");
        UUID after = event(session, "CLIENT", 2, 50, "HEARTBEAT", "{}");
        event(session(attempt), "CLIENT", 1, 41, "HEARTBEAT", "{}");
        jdbc.update("""
                INSERT INTO assessment_gaps (gap_id, session_id, kind, from_at, to_at, cause, detected_at)
                VALUES (?, ?, 'HEARTBEAT_GAP', ?, ?, 'UNDETERMINED', ?)
                """, UUID.randomUUID(), session, Timestamp.from(START.plusSeconds(10)),
                Timestamp.from(START.plusSeconds(40)), Timestamp.from(START.plusSeconds(41)));
        assertThat(repository.gaps(attempt)).singleElement().satisfies(gap -> {
            assertThat(gap.from()).isEqualTo(START.plusSeconds(10));
            assertThat(gap.to()).isEqualTo(START.plusSeconds(40));
            assertThat(gap.before().sourceId()).isEqualTo(before);
            assertThat(gap.after().sourceId()).isEqualTo(after);
            assertThat(gap.before().storedConfidence()).isEqualTo("CLIENT_REPORTED");
            assertThat(gap.recovery()).isEqualTo("UNEXPLAINED");
        });
    }

    @Test
    void snapshotIsRepeatableWhileLateCommittedEvidenceAppearsOnNextRead() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        var range = new Range(START, START.plusSeconds(60));
        repository.inSnapshot(() -> {
            assertThat(repository.events(attempt, range, 60)).isEmpty();
            // REQUIRES_NEW uses another physical connection; simulates a concurrent durable append.
            var writer = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
            writer.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            writer.executeWithoutResult(status -> event(session, "CLIENT", 1, 10, "HEARTBEAT", "{}"));
            assertThat(repository.events(attempt, range, 60)).isEmpty();
            assertThat(repository.snapshotAt()).isBeforeOrEqualTo(Instant.now());
            return null;
        });
        assertThat(repository.inSnapshot(() -> repository.events(attempt, range, 60))).hasSize(1);
    }

    @Test
    void boundedHistoriesAndLaneBudgetsFailRatherThanTruncate() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        session(attempt);
        event(session, "SERVER", 1, 1, "SESSION_STARTED", "{}");
        event(session, "SERVER", 2, 2, "SESSION_ENDED", "{}");
        batch(session, 1, 0);
        batch(session, 2, 0);
        var small = new TelemetryReadRepository(jdbc, new TelemetryProperties(1, 1, 1, 1, 1000, 1, 1, 1, 1, 2, 5,
                Duration.ofMinutes(2)));
        assertThatThrownBy(() -> small.sessions(attempt)).isInstanceOf(TelemetryQueryException.class);
        assertThatThrownBy(() -> small.transitions(attempt)).isInstanceOf(TelemetryQueryException.class);
        assertThatThrownBy(() -> small.batches(attempt)).isInstanceOf(TelemetryQueryException.class);
    }

    @Test
    void erasedContentRetainsOnlyEnvelopeCountsAndNeverBecomesStateOrRawContent() {
        String attempt = UUID.randomUUID().toString();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, 1, "FILE_SNAPSHOT", "{\"content\":\"ERASURE_CANARY\"}");
        var erasure = new EvidenceErasureRepository(jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())));
        erasure.erase(UUID.fromString(attempt), target, "admin", "SENSITIVE_DATA_EXPOSURE");
        assertThat(repository.events(attempt, new Range(START, START.plusSeconds(10)), 5)).singleElement()
                .satisfies(fact -> assertThat(fact.type()).isEqualTo("FILE_SNAPSHOT"));
        assertThat(repository.transitions(attempt)).isEmpty();
        assertThat(repository.events(attempt, new Range(START, START.plusSeconds(10)), 5).toString())
                .doesNotContain("ERASURE_CANARY");
    }

    @Test
    void v44RetainsAllAuditActionsAndAppendOnlyProtection() {
        var audit = new EvidenceAccessAuditRepository(jdbc);
        String attempt = UUID.randomUUID().toString();
        for (String action : List.of("SUMMARY", "TIMELINE", "PAYLOAD", "TUTOR_INTERACTIONS", "TELEMETRY")) {
            audit.append(new EvidenceAccessAuditRepository.AuditRecord(attempt, "professor", "ROLE_PROFESSOR",
                    action, "GRANTED", null, 0, START, null));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evidence_access_audit WHERE attempt_id = ?", Integer.class,
                attempt)).isEqualTo(5);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM evidence_access_audit WHERE attempt_id = ?", attempt))
                .isInstanceOf(DataAccessException.class);
    }

    private UUID session(String attempt) {
        UUID session = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (session_id, attempt_id, student_id, device_key_id, device_public_key,
                    install_id, app_version, os, token_expires_at, scopes, state, liveness, created_at, version)
                VALUES (?, ?, 'student', ?, 'public-key', ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE', ?, 0)
                """, session, attempt, "key-" + session, UUID.randomUUID(), Timestamp.from(START.plusSeconds(3600)),
                Timestamp.from(START));
        return session;
    }

    private UUID event(UUID session, String stream, long sequence, long seconds, String type, String payload) {
        return event(session, stream, sequence, seconds, type, payload, null);
    }

    private UUID event(UUID session, String stream, long sequence, long seconds, String type, String payload, UUID batchId) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash, event_hash, source, confidence, batch_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?::jsonb, ?, repeat('a',64), repeat('0',64), repeat('b',64),
                    'AGENT', 'CLIENT_REPORTED', ?)
                """, id, session, stream, sequence, Timestamp.from(START.minusSeconds(3600)),
                Timestamp.from(START.plusSeconds(seconds)), type, payload, payload, batchId);
        return id;
    }

    private UUID batch(UUID session, int sequence, long skew) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_batches (session_id, batch_id, batch_hash, first_seq, last_seq, prev_receipt_hash,
                    accepted_at, server_hash, skew_ms, receipt_session_state, heartbeat_interval_sec)
                VALUES (?, ?, repeat('a',64), ?, ?, repeat('0',64), ?, repeat('b',64), ?, 'ACTIVE', 20)
                """, session, id, sequence, sequence, Timestamp.from(START.plusSeconds(sequence)), skew);
        return id;
    }

    private void reconcile(UUID gap, String outcome, long from, long to) {
        jdbc.update("""
                INSERT INTO assessment_gap_reconciliations (reconciliation_id, gap_id, batch_id, outcome,
                    recovered_from_seq, recovered_to_seq, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), gap, UUID.randomUUID(), outcome, from, to, Timestamp.from(START.plusSeconds(60)));
    }

    private String attempt() {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        String attempt = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("""
                INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,is_active,allow_multifile)
                VALUES (?, ?, ?, 1, true, false)
                """, type, profile, Timestamp.from(START));
        jdbc.update("""
                INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,repository_url,
                    version_commit_sha,creation_datetime,version,organization_id)
                VALUES (?, ?, 'test', 'https://example.invalid', 'sha', ?, 1, ?)
                """, challenge, type, Timestamp.from(START), TEST_ORGANIZATION_ID);
        jdbc.update("""
                INSERT INTO attempts (attempt_id,practical_challenge_id,repository_url,creation_datetime,organization_id)
                VALUES (?, ?, 'https://example.invalid', ?, ?)
                """, attempt, challenge, Timestamp.from(START), TEST_ORGANIZATION_ID);
        assertThat(repository.period(attempt).createdAt()).isEqualTo(START);
        return attempt;
    }
}
