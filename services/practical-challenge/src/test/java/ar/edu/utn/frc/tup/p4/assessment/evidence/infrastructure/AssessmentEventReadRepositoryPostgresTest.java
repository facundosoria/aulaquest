package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CorroborationPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CursorPosition;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL drills of the timeline read queries: the row-wise tuple cursor, the optional
 * type filter (null by default, which is why the SQL casts it) and the projection facts
 * of the read-time confidence labels. The 20.000-event walk is the scale evidence of 6416.
 */
@Testcontainers(disabledWithoutDocker = true)
class AssessmentEventReadRepositoryPostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);
    private static final Timestamp SERVER_TS = Timestamp.from(Instant.parse("2026-10-05T10:00:00Z"));
    private static final Timestamp CLIENT_TS = Timestamp.from(Instant.parse("2026-10-05T09:59:00Z"));
    private static final int PAGE_SIZE = 500;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AssessmentEventReadRepositoryPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static AssessmentEventReadRepository repository;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        repository = new AssessmentEventReadRepository(jdbc);
    }

    @Test
    void walksTwentyThousandEventsWithoutATypeFilterWithoutLosingOrRepeatingAnItem() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        int total = 20_000;
        seedEvents(sessionId, LongStream.rangeClosed(1, total).boxed().toList(), "HEARTBEAT", "CLIENT_REPORTED");

        Set<UUID> seen = new HashSet<>();
        List<AssessmentEventReadRepository.StoredEvent> rows = repository.findFirstPage(attemptId, null, PAGE_SIZE);
        while (!rows.isEmpty()) {
            for (AssessmentEventReadRepository.StoredEvent row : rows) {
                assertThat(seen.add(row.eventId())).isTrue();
            }
            AssessmentEventReadRepository.StoredEvent last = rows.get(rows.size() - 1);
            rows = repository.findNextPage(attemptId, null,
                    new CursorPosition(last.serverTs(), last.seq(), last.stream(), last.eventId()), PAGE_SIZE);
        }

        assertThat(seen).hasSize(total);
        assertThat(repository.findProjectionFacts(attemptId))
                .extracting(CorroborationPort.EvidenceFact::confidence)
                .containsOnly("CLIENT_REPORTED")
                .hasSize(total);
    }

    @Test
    void filtersByEventTypeOnBothPagesAndCountsTheConfidenceLabels() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        seedEvents(sessionId, List.of(1L, 2L, 3L), "HEARTBEAT", "CLIENT_REPORTED");
        seedEvents(sessionId, List.of(4L, 5L), "FILE_CHANGED", "ATTESTED");

        List<AssessmentEventReadRepository.StoredEvent> heartbeats =
                repository.findFirstPage(attemptId, "HEARTBEAT", 10);
        assertThat(heartbeats).hasSize(3);
        assertThat(heartbeats).allMatch(row -> "HEARTBEAT".equals(row.type()));

        List<AssessmentEventReadRepository.StoredEvent> fileChanges =
                repository.findFirstPage(attemptId, "FILE_CHANGED", 10);
        assertThat(fileChanges).hasSize(2);
        assertThat(fileChanges).allMatch(row -> "FILE_CHANGED".equals(row.type()));

        AssessmentEventReadRepository.StoredEvent lastHeartbeat = heartbeats.get(heartbeats.size() - 1);
        assertThat(repository.findNextPage(attemptId, "HEARTBEAT",
                new CursorPosition(lastHeartbeat.serverTs(), lastHeartbeat.seq(), lastHeartbeat.stream(),
                        lastHeartbeat.eventId()), 10)).isEmpty();

        assertThat(repository.findProjectionFacts(attemptId))
                .filteredOn(fact -> "CLIENT_REPORTED".equals(fact.confidence())).hasSize(3);
        assertThat(repository.findProjectionFacts(attemptId))
                .filteredOn(fact -> "ATTESTED".equals(fact.confidence())).hasSize(2);
    }

    @Test
    void readsOnlyClientActivityAndServerAcceptedPushesForGitCorrelation() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertEvent(sessionId, "CLIENT", 1, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(sessionId, "CLIENT", 2, "PTY_COMMAND", "AGENT", "CLIENT_REPORTED");
        insertEvent(sessionId, "CLIENT", 3, "HEARTBEAT", "APP", "CLIENT_REPORTED");
        insertEvent(sessionId, "SERVER", 1, "GIT_PUSH_ACCEPTED", "GIT_PROXY", "ATTESTED");
        insertEvent(sessionId, "SERVER", 2, "SESSION_STARTED", "SERVER", "ATTESTED");

        assertThat(repository.findGitEvidenceEvents(attemptId))
                .extracting(AssessmentEventReadRepository.GitEvidenceEvent::type)
                .containsExactly("FILE_CHANGED", "GIT_PUSH_ACCEPTED", "PTY_COMMAND");
    }

    @Test
    void theAgentClientEventsIncludeProposalsAndResolutionsSoTheAnalyzerSeesTheStudentDecision() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertEvent(sessionId, "SERVER", 1, "AI_TOOL_CALL", "SERVER", "ATTESTED",
                "{\"stepId\":\"s1\",\"turnId\":\"t1\",\"toolCallId\":\"c1\",\"toolName\":\"apply_patch\","
                        + "\"path\":\"src/Main.java\",\"linesAdded\":3,\"linesRemoved\":0,\"allowed\":true}");
        insertEvent(sessionId, "CLIENT", 1, "AGENT_EDIT_PROPOSED", "AGENT", "CLIENT_REPORTED",
                "{\"turnId\":\"t1\",\"toolCallId\":\"c1\",\"path\":\"src/Main.java\"}");
        insertEvent(sessionId, "CLIENT", 2, "AGENT_EDIT_RESOLVED", "AGENT", "CLIENT_REPORTED",
                "{\"turnId\":\"t1\",\"toolCallId\":\"c1\",\"resolution\":\"REJECTED\"}");
        insertEvent(sessionId, "CLIENT", 3, "HEARTBEAT", "APP", "CLIENT_REPORTED");

        assertThat(repository.findAgentClientEvents(attemptId))
                .extracting(AssessmentEventReadRepository.AttemptEvent::type)
                .containsExactly("AGENT_EDIT_PROPOSED", "AGENT_EDIT_RESOLVED");
        var analysis = new ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditCorrelationService(
                repository, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(
                        new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(
                                java.time.Duration.ofMinutes(5), java.time.Duration.ofSeconds(5),
                                java.time.Duration.ofSeconds(10)), null, null, null),
                tools.jackson.databind.json.JsonMapper.builder().build()).analyze(attemptId);
        assertThat(analysis.matches()).singleElement().satisfies(match -> {
            assertThat(match.basis()).isEqualTo(
                    ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Basis.RESOLUTION_EVENTS);
            assertThat(match.classification()).isEqualTo(
                    ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance.DISCARDED);
        });
    }

    @Test
    void readsOnlyTheClientTerminalCommandsOfTheAttemptInOrder() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        UUID otherSession = pairedSession(UUID.randomUUID().toString());
        insertEvent(sessionId, "CLIENT", 1, "PTY_COMMAND", "AGENT", "CLIENT_REPORTED",
                "{\"command\":\"tpi-run dotnet run\",\"launchedBy\":\"AGENT\",\"toolCallId\":\"c1\"}");
        insertEvent(sessionId, "CLIENT", 2, "PTY_OUTPUT", "AGENT", "CLIENT_REPORTED");
        insertEvent(sessionId, "CLIENT", 3, "PTY_COMMAND", "AGENT", "CLIENT_REPORTED",
                "{\"command\":\"ls\",\"launchedBy\":\"STUDENT\"}");
        insertEvent(sessionId, "SERVER", 1, "AI_TOOL_CALL", "SERVER", "ATTESTED");
        insertEvent(otherSession, "CLIENT", 1, "PTY_COMMAND", "AGENT", "CLIENT_REPORTED");

        assertThat(repository.findTerminalCommands(attemptId))
                .extracting(AssessmentEventReadRepository.AttemptEvent::type)
                .containsExactly("PTY_COMMAND", "PTY_COMMAND");
    }

    @Test
    void readsOnlyPastesAndAiResponsesForThePasteCorrelation() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertEvent(sessionId, "CLIENT", 1, "EDITOR_PASTE", "AGENT", "CLIENT_REPORTED");
        insertEvent(sessionId, "CLIENT", 2, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(sessionId, "SERVER", 1, "AI_RESPONSE", "AI_PROXY", "ATTESTED");
        insertEvent(sessionId, "SERVER", 2, "AI_REQUEST", "AI_PROXY", "ATTESTED");

        assertThat(repository.findPasteAiEvents(attemptId))
                .extracting(AssessmentEventReadRepository.PasteAiEvent::type)
                .containsExactly("EDITOR_PASTE", "AI_RESPONSE");
    }

    @Test
    void readsRunDeclarationsAndServerObservationsForCorroboration() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertRunPayloadEvent(sessionId, "CLIENT", 1, "RUN_STARTED", "run-1", "RUNNER", "CLIENT_REPORTED");
        insertRunPayloadEvent(sessionId, "CLIENT", 2, "RUN_FINISHED", "run-1", "RUNNER", "CLIENT_REPORTED");
        insertRunPayloadEvent(sessionId, "SERVER", 1, "RUN_FINISHED", "run-1", "RUN_OBSERVER", "ATTESTED");
        insertRunPayloadEvent(sessionId, "CLIENT", 3, "RUN_FINISHED", "run-2", "RUNNER", "CLIENT_REPORTED");
        insertEvent(sessionId, "CLIENT", 4, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");

        assertThat(repository.findRunEvents(attemptId))
                .extracting(AssessmentEventReadRepository.RunEvent::runId)
                .containsExactly("run-1", "run-1", "run-1", "run-2");
        assertThat(repository.findRunEvents(attemptId))
                .extracting(AssessmentEventReadRepository.RunEvent::stream)
                .contains("SERVER");
        assertThat(repository.findObservedRunAt(sessionId, "run-1")).isPresent();
        assertThat(repository.findObservedRunAt(sessionId, "run-2")).isEmpty();
    }

    @Test
    void readsTheFinishedRunsOfTheClientWithTheirExitCodeWhenItIsANumber() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertFinishedRun(sessionId, "CLIENT", 1, "{\"runId\":\"a\",\"exitCode\":1}");
        insertFinishedRun(sessionId, "CLIENT", 2, "{\"runId\":\"b\",\"exitCode\":0}");
        insertFinishedRun(sessionId, "CLIENT", 3, "{\"runId\":\"c\",\"exitCode\":\"none\"}");
        insertFinishedRun(sessionId, "CLIENT", 4, "{\"runId\":\"d\"}");
        insertFinishedRun(sessionId, "SERVER", 1, "{\"runId\":\"a\",\"exitCode\":0}");

        List<AssessmentEventReadRepository.FinishedRun> runs = repository.findFinishedRuns(attemptId);

        assertThat(runs).extracting(AssessmentEventReadRepository.FinishedRun::exitCode)
                .containsExactly(1, 0, null, null);
        assertThat(repository.findFinishedRuns(UUID.randomUUID().toString())).isEmpty();
    }

    @Test
    void readsOnlyRunDeclaredDigestsForTheImageFlag() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertRunEvent(sessionId, 1, "RUN_STARTED", "run-1", "sha256:" + "a".repeat(64));
        insertRunEvent(sessionId, 2, "RUN_FINISHED", "run-1", "sha256:" + "a".repeat(64));
        insertRunEvent(sessionId, 3, "RUN_STARTED", "run-2", null);
        insertEvent(sessionId, "CLIENT", 4, "ENV_REPORTED", "APP", "CLIENT_REPORTED");

        assertThat(repository.findRunReportedDigests(attemptId))
                .extracting(AssessmentEventReadRepository.RunReportedDigest::type)
                .containsExactly("RUN_STARTED", "RUN_FINISHED");
        assertThat(repository.findRunReportedDigests(attemptId))
                .extracting(AssessmentEventReadRepository.RunReportedDigest::runId)
                .containsExactly("run-1", "run-1");
    }

    @Test
    void findsChangedTreeHashesOnlyWhenTheLaterBatchHasNoFileEvent() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        insertBatchWithEvent(sessionId, 1, "1".repeat(64), "HEARTBEAT");
        UUID unexplained = insertBatchWithEvent(sessionId, 2, "2".repeat(64), "PTY_COMMAND");
        insertBatchWithEvent(sessionId, 3, "3".repeat(64), "FILE_CHANGED");

        assertThat(repository.findTreeHashChangesWithoutFileEvents(attemptId))
                .singleElement()
                .satisfies(change -> {
                    assertThat(change.batchId()).isNotNull();
                    assertThat(change.evidenceEventId()).isEqualTo(unexplained);
                });
    }

    @Test
    void filtersByExactSourceAndHalfOpenRangeBeforePaging() {
        String attempt = UUID.randomUUID().toString();
        UUID session = pairedSession(attempt);
        UUID foreign = pairedSession(UUID.randomUUID().toString());
        insertEvent(session, "CLIENT", 1, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 2, "FILE_CHANGED", "APP", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 3, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 4, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(foreign, "CLIENT", 1, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        var filter = new EvidenceReadFilter(SERVER_TS.toInstant().plusMillis(1),
                SERVER_TS.toInstant().plusMillis(4), new EvidenceReadFilter.SourceFilter("CLIENT", "AGENT", session, null));
        var first = repository.findFilteredPage(attempt, "FILE_CHANGED", null, 1, filter);
        assertThat(first).singleElement().extracting(AssessmentEventReadRepository.StoredEvent::seq).isEqualTo(1L);
        var row = first.getFirst();
        var next = repository.findFilteredPage(attempt, "FILE_CHANGED", new CursorPosition(
                row.serverTs(), row.seq(), row.stream(), row.eventId()), 10, filter);
        assertThat(next).extracting(AssessmentEventReadRepository.StoredEvent::seq).containsExactly(3L);
        var exact = new EvidenceReadFilter(null, null, new EvidenceReadFilter.SourceFilter(null, null, null, row.eventId()));
        assertThat(repository.findFilteredPage(attempt, null, null, 10, exact)).hasSize(1);
        assertThat(repository.findFilteredPage(UUID.randomUUID().toString(), null, null, 10, exact)).isEmpty();
    }

    @Test
    void appliesTypeUnionAndTimeRangeBeforeEveryCursorPage() {
        String attempt = UUID.randomUUID().toString();
        UUID session = pairedSession(attempt);
        UUID other = pairedSession(UUID.randomUUID().toString());
        insertEvent(session, "CLIENT", 1, "HEARTBEAT", "APP", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 2, "ENV_REPORTED", "APP", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 3, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 4, "HEARTBEAT", "APP", "CLIENT_REPORTED");
        insertEvent(session, "CLIENT", 5, "FILE_CHANGED", "AGENT", "CLIENT_REPORTED");
        insertEvent(other, "CLIENT", 1, "HEARTBEAT", "APP", "CLIENT_REPORTED");
        var filter = new EvidenceReadFilter(SERVER_TS.toInstant().plusMillis(1),
                SERVER_TS.toInstant().plusMillis(5), EvidenceReadFilter.SourceFilter.NONE);
        var first = repository.findFilteredPage(attempt, "HEARTBEAT,FILE_CHANGED", null, 1, filter);
        assertThat(first).extracting(AssessmentEventReadRepository.StoredEvent::seq).containsExactly(1L);
        var row = first.getFirst();
        var next = repository.findFilteredPage(attempt, "HEARTBEAT,FILE_CHANGED", new CursorPosition(
                row.serverTs(), row.seq(), row.stream(), row.eventId()), 10, filter);
        assertThat(next).extracting(AssessmentEventReadRepository.StoredEvent::seq).containsExactly(3L, 4L);
    }

    @Test
    void walksATypeUnionWithoutDatesAcrossTiedTimestampsAndSessions() {
        String attempt = UUID.randomUUID().toString();
        UUID session = pairedSession(attempt);
        UUID sibling = pairedSession(attempt);
        UUID foreign = pairedSession(UUID.randomUUID().toString());
        seedEvents(session, List.of(1L, 3L), "HEARTBEAT", "CLIENT_REPORTED");
        seedEvents(session, List.of(2L), "FILE_CHANGED", "CLIENT_REPORTED");
        seedEvents(session, List.of(4L), "ENV_REPORTED", "CLIENT_REPORTED");
        seedEvents(sibling, List.of(1L), "FILE_CHANGED", "CLIENT_REPORTED");
        seedEvents(foreign, List.of(1L), "HEARTBEAT", "CLIENT_REPORTED");
        String types = "HEARTBEAT,FILE_CHANGED,HEARTBEAT";
        var expected = repository.findFilteredPage(attempt, types, null, 10, EvidenceReadFilter.NONE);
        List<UUID> seen = new ArrayList<>();
        CursorPosition cursor = null;
        for (int page = 0; page < expected.size(); page++) {
            var rows = repository.findFilteredPage(attempt, types, cursor, 1, EvidenceReadFilter.NONE);
            assertThat(rows).hasSize(1);
            var row = rows.getFirst();
            seen.add(row.eventId());
            cursor = new CursorPosition(row.serverTs(), row.seq(), row.stream(), row.eventId());
        }

        assertThat(expected).hasSize(4).allMatch(row -> row.serverTs().equals(SERVER_TS.toInstant()));
        assertThat(seen).doesNotHaveDuplicates()
                .containsExactlyElementsOf(expected.stream().map(AssessmentEventReadRepository.StoredEvent::eventId).toList());
        assertThat(repository.findFilteredPage(attempt, types, cursor, 1, EvidenceReadFilter.NONE)).isEmpty();
        assertThat(repository.findFilteredPage(attempt, "FUTURE_EVENT", null, 10, EvidenceReadFilter.NONE)).isEmpty();
    }

    private UUID pairedSession(String attemptId) {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, attemptId, "student-" + sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=", UUID.randomUUID(),
                Timestamp.from(Instant.parse("2027-10-05T10:00:00Z")),
                GENESIS_HASH, GENESIS_HASH);
        return sessionId;
    }

    private void seedEvents(UUID sessionId, List<Long> seqs, String type, String confidence) {
        List<Object[]> batch = new ArrayList<>();
        for (long seq : seqs) {
            String hash = String.format("%064x", seq);
            String prevHash = seq == 1L ? GENESIS_HASH : String.format("%064x", seq - 1);
            batch.add(new Object[] {UUID.randomUUID(), sessionId, seq, CLIENT_TS, SERVER_TS,
                    type, hash, prevHash, hash, confidence});
        }
        jdbc.batchUpdate("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, ?, 1, '{}'::jsonb, '{}', ?, ?, ?, 'AGENT', ?)
                """, batch);
    }

    private void insertRunEvent(UUID sessionId, long seq, String type, String runId, String digest) {
        String hash = String.format("%064x", seq + 30_000);
        String payload = digest == null
                ? "{\"runId\":\"" + runId + "\"}"
                : "{\"runId\":\"" + runId + "\",\"imageDigest\":\"" + digest + "\"}";
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, ?, 1, ?::jsonb, ?, ?, ?, ?, 'RUNNER', 'CLIENT_REPORTED')
                """, UUID.randomUUID(), sessionId, seq, CLIENT_TS,
                Timestamp.from(SERVER_TS.toInstant().plusMillis(seq)), type, payload, payload,
                hash, GENESIS_HASH, hash);
    }

    private void insertFinishedRun(UUID sessionId, String stream, long seq, String payload) {
        String hash = String.format("%064x", seq + 50_000 + ("SERVER".equals(stream) ? 5_000 : 0));
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, ?, ?, ?, ?, 'RUN_FINISHED', 1, ?::jsonb, ?, ?, ?, ?, 'RUNNER', 'CLIENT_REPORTED')
                """, UUID.randomUUID(), sessionId, stream, seq,
                Timestamp.from(CLIENT_TS.toInstant().plusSeconds(seq)),
                Timestamp.from(SERVER_TS.toInstant().plusMillis(seq)), payload, payload, hash, GENESIS_HASH, hash);
    }

    private void insertRunPayloadEvent(UUID sessionId, String stream, long seq, String type,
            String runId, String source, String confidence) {
        String hash = String.format("%064x", seq + 40_000);
        String payload = "{\"runId\":\"" + runId + "\"}";
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?::jsonb, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), sessionId, stream, seq, CLIENT_TS,
                Timestamp.from(SERVER_TS.toInstant().plusMillis(seq)), type, payload, payload,
                hash, GENESIS_HASH, hash, source, confidence);
    }

    private void insertEvent(UUID sessionId, String stream, long seq, String type,
            String source, String confidence) {
        insertEvent(sessionId, stream, seq, type, source, confidence, "{}");
    }

    private void insertEvent(UUID sessionId, String stream, long seq, String type,
            String source, String confidence, String payload) {
        String hash = String.format("%064x", seq + ("SERVER".equals(stream) ? 10_000 : 0));
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?::jsonb, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), sessionId, stream, seq, CLIENT_TS,
                Timestamp.from(SERVER_TS.toInstant().plusMillis(seq)), type, payload, payload, hash,
                GENESIS_HASH, hash, source, confidence);
    }

    private UUID insertBatchWithEvent(UUID sessionId, long seq, String treeHash, String eventType) {
        UUID batchId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String hash = String.format("%064x", seq + 20_000);
        Instant acceptedAt = SERVER_TS.toInstant().plusSeconds(seq);
        jdbc.update("""
                INSERT INTO assessment_batches (session_id, batch_id, batch_hash, first_seq, last_seq,
                    tree_hash, prev_receipt_hash, accepted_at, server_hash, skew_ms,
                    receipt_session_state, heartbeat_interval_sec)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'ACTIVE', 20)
                """, sessionId, batchId, hash, seq, seq, treeHash, GENESIS_HASH,
                Timestamp.from(acceptedAt), hash);
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence, batch_id)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, ?, 1, '{}'::jsonb, '{}', ?, ?, ?, 'AGENT',
                    'CLIENT_REPORTED', ?)
                """, eventId, sessionId, seq, CLIENT_TS, Timestamp.from(acceptedAt), eventType,
                hash, GENESIS_HASH, hash, batchId);
        return eventId;
    }
}
