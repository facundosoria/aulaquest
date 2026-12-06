package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** EVS-004 exception and original proof preservation on real PostgreSQL, never H2. */
@Testcontainers(disabledWithoutDocker = true)
class EvidenceErasurePostgresTest {

    private static final String REASON = "CREDENTIAL_EXPOSURE";
    private static final String ACTOR = "admin-1";
    private static final String TIME = "2026-10-05T10:00:00.000Z";
    private static final String SECRET = "SECRET_CANARY_ERASURE";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(EvidenceErasurePostgresTest.class);

    private static JdbcTemplate jdbc;
    private static EvidenceErasureRepository repository;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
        repository = new EvidenceErasureRepository(jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(source)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FILE_CHANGED", "FILE_SNAPSHOT", "PTY_COMMAND", "PTY_OUTPUT", "AI_REQUEST", "AI_RESPONSE",
            "EDITOR_PASTE"})
    void erasesOnlyTheTargetAndPreservesEveryOriginalProof(String type) {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, type, AssessmentEventHasher.genesisHash());
        UUID other = event(session, "CLIENT", 2, type, row(target).get("event_hash").toString());
        Map<String, Object> original = row(target);
        Map<String, Object> untouched = row(other);
        UUID audit = repository.erase(attempt, target, ACTOR, REASON);

        Map<String, Object> erased = row(target);
        assertThat(erased).containsAllEntriesOf(withoutPayload(original));
        assertThat(row(other)).isEqualTo(untouched);
        String marker = "{\"erased\":true,\"erasureEventId\":\"" + audit + "\"}";
        assertThat(erased.get("payload_canonical")).isEqualTo(marker);
        AssessmentEventReadRepository reads = new AssessmentEventReadRepository(jdbc);
        assertThat(MAPPER.readTree(reads.findPayloadByEvent(attempt.toString(), target).orElseThrow()))
                .isEqualTo(MAPPER.readTree(marker));
        assertThat(reads.findBrokenChainLinks(attempt.toString())).isEmpty();
        assertThat(reads.findProjectionFacts(attempt.toString()))
                .filteredOn(fact -> "CLIENT_REPORTED".equals(fact.confidence())).hasSize(2);
        JsonNode auditPayload = MAPPER.readTree(row(audit).get("payload").toString());
        assertThat(auditPayload.path("targetEventIds")).isEqualTo(MAPPER.readTree("[\"" + target + "\"]"));
        assertThat(auditPayload.path("targets").size()).isEqualTo(1);
        assertThat(auditPayload.at("/targets/0/eventId").asString()).isEqualTo(target.toString());
        assertThat(auditPayload.at("/targets/0/payloadHash").asString()).isEqualTo(original.get("payload_hash"));
        assertThat(auditPayload.path("actorId").asString()).isEqualTo(ACTOR);
        assertThat(auditPayload.path("reason").asString()).isEqualTo(REASON);
        assertThat(Instant.parse(auditPayload.path("erasedAt").asString())).isBeforeOrEqualTo(Instant.now());
        assertThat(row(audit)).containsEntry("event_type", "PAYLOAD_ERASED")
                .containsEntry("source", "EVIDENCE_STORE").containsEntry("confidence", "ATTESTED");
        assertThat(row(audit).toString()).doesNotContain(SECRET);
        assertThat(erased.toString()).doesNotContain(SECRET);
        verifyStream(session, "CLIENT");
        verifyStream(session, "SERVER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"AI_REQUEST", "AI_RESPONSE"})
    void erasingAnAiEventAlsoRedactsTheStoredAnswerOfItsAssistantStepOnly(String type) {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID key = UUID.randomUUID();
        UUID otherKey = UUID.randomUUID();
        step(session, key, attempt);
        step(session, otherKey, attempt);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("interactionKey", key.toString())
                .put("message", SECRET);
        UUID target = event(session, "SERVER", 1, type, AssessmentEventHasher.genesisHash(), payload);

        repository.erase(attempt, target, ACTOR, REASON);

        Map<String, Object> erased = stepRow(session, key);
        assertThat(erased.get("response")).isNull();
        assertThat(erased.get("status")).isEqualTo("ERASED");
        assertThat(erased.get("request_hash")).isEqualTo("a".repeat(64));
        Map<String, Object> untouched = stepRow(session, otherKey);
        assertThat(untouched.get("status")).isEqualTo("DONE");
        assertThat(untouched.get("response").toString()).contains(SECRET);
        assertThat(row(target).toString()).doesNotContain(SECRET);
    }

    @Test
    void erasingAContentEventThatIsNotAnAiEventLeavesTheAssistantStepsAlone() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID key = UUID.randomUUID();
        step(session, key, attempt);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("interactionKey", key.toString())
                .put("chunk", SECRET);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash(), payload);

        repository.erase(attempt, target, ACTOR, REASON);

        assertThat(stepRow(session, key).get("status")).isEqualTo("DONE");
    }

    @Test
    void anAiEventWithoutAStepKeyIsErasedWithoutTouchingAnyStep() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID key = UUID.randomUUID();
        step(session, key, attempt);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("interactionKey", "not-a-uuid")
                .put("message", SECRET);
        UUID target = event(session, "SERVER", 1, "AI_RESPONSE", AssessmentEventHasher.genesisHash(), payload);

        repository.erase(attempt, target, ACTOR, REASON);

        assertThat(stepRow(session, key).get("status")).isEqualTo("DONE");
        assertThat(row(target).toString()).doesNotContain(SECRET);
    }

    private void step(UUID session, UUID key, UUID attempt) {
        jdbc.update("""
                INSERT INTO assistant_steps (session_id, idempotency_key, organization_id, attempt_id, request_hash,
                    status, step_id, response, created_at, completed_at)
                VALUES (?, ?, ?, ?, repeat('a', 64), 'DONE', 'step_1', ?, now(), now())
                """, session, key, UUID.randomUUID(), attempt.toString(),
                "{\"choices\":[{\"message\":{\"content\":\"" + SECRET + "\"}}]}");
    }

    private Map<String, Object> stepRow(UUID session, UUID key) {
        return jdbc.queryForMap("SELECT * FROM assistant_steps WHERE session_id = ? AND idempotency_key = ?",
                session, key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CHAIN_VERDICT", "GIT_PUSH_ACCEPTED", "SESSION_STARTED", "BATCH_REJECTED", "PAYLOAD_ERASED"})
    void refusesNonContentEventsWithoutAppendingAnything(String type) {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "SERVER", 1, type, AssessmentEventHasher.genesisHash());
        assertThatThrownBy(() -> repository.erase(attempt, target, ACTOR, REASON))
                .isInstanceOf(EvidenceErasureException.class).hasMessage("NOT_ERASABLE");
        assertThat(count(session)).isEqualTo(1);
    }

    @Test
    void rejectsAlreadyErasedUnknownAndForeignEventsWithoutExtraAudit() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash());
        repository.erase(attempt, target, ACTOR, REASON);
        assertThatThrownBy(() -> repository.erase(attempt, target, ACTOR, REASON))
                .hasMessage("ALREADY_ERASED");
        assertThatThrownBy(() -> repository.erase(UUID.randomUUID(), target, ACTOR, REASON))
                .isInstanceOf(EvidenceEventNotFoundException.class);
        assertThatThrownBy(() -> repository.erase(attempt, UUID.randomUUID(), ACTOR, REASON))
                .isInstanceOf(EvidenceEventNotFoundException.class);
        assertThat(count(session)).isEqualTo(2);
    }

    @Test
    void clientErasedBooleanCannotPreventAuditedErasureOfStoredContent() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("chunk", SECRET)
                .put("truncated", false).put("erased", true);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash(), payload);
        Map<String, Object> original = row(target);
        assertThat(count(session)).isEqualTo(1);
        AssessmentEventReadRepository reads = new AssessmentEventReadRepository(jdbc);
        assertThat(reads.findErasureAuditByEvent(attempt.toString(), target)).isEmpty();

        UUID audit = repository.erase(attempt, target, ACTOR, REASON);

        assertThat(row(target)).containsAllEntriesOf(withoutPayload(original));
        assertThat(row(target).get("payload_canonical"))
                .isEqualTo("{\"erased\":true,\"erasureEventId\":\"" + audit + "\"}");
        assertThat(row(target).toString()).doesNotContain(SECRET);
        assertThat(row(audit)).containsEntry("stream", "SERVER").containsEntry("event_type", "PAYLOAD_ERASED");
        JsonNode auditPayload = MAPPER.readTree(row(audit).get("payload").toString());
        assertThat(auditPayload.path("targetEventIds")).isEqualTo(MAPPER.readTree("[\"" + target + "\"]"));
        assertThat(auditPayload.at("/targets/0/payloadHash").asString()).isEqualTo(original.get("payload_hash"));
        assertThat(count(session)).isEqualTo(2);
        assertThat(reads.findErasureAuditByEvent(attempt.toString(), target)).contains(audit);
        assertThat(reads.findErasureAuditByEvent(UUID.randomUUID().toString(), target)).isEmpty();
        verifyStream(session, "CLIENT");
        verifyStream(session, "SERVER");
        assertThatThrownBy(() -> repository.erase(attempt, target, ACTOR, REASON)).hasMessage("ALREADY_ERASED");
        assertThat(count(session)).isEqualTo(2);
        assertThatThrownBy(() -> replace(target, row(target).get("payload_canonical").toString()))
                .isInstanceOf(DataAccessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-uuid", "00000000-0000-0000-0000-000000000000"})
    void markerShapeWithoutMatchingAuditIsStillErasable(String auditId) {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("erased", true)
                .put("erasureEventId", auditId);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash(), payload);
        Map<String, Object> original = row(target);
        AssessmentEventReadRepository reads = new AssessmentEventReadRepository(jdbc);
        assertThat(reads.findErasureAuditByEvent(attempt.toString(), target)).isEmpty();
        UUID audit = repository.erase(attempt, target, ACTOR, REASON);
        assertThat(row(target)).containsAllEntriesOf(withoutPayload(original));
        assertThat(row(target).get("payload_canonical"))
                .isEqualTo("{\"erased\":true,\"erasureEventId\":\"" + audit + "\"}");
        assertThat(count(session)).isEqualTo(2);
    }

    @Test
    void databaseRejectsUnauditedMarkersEveryOtherUpdateAndAllDeletes() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash());
        Map<String, Object> original = row(target);
        String marker = "{\"erased\":true,\"erasureEventId\":\"" + UUID.randomUUID() + "\"}";
        assertThatThrownBy(() -> replace(target, marker)).isInstanceOf(DataAccessException.class);
        for (String mutation : List.of("payload = '{}'::jsonb", "payload_canonical = '{}'", "seq = 10",
                "payload_hash = repeat('a',64)", "event_hash = repeat('b',64)", "prev_hash = repeat('c',64)",
                "event_id = gen_random_uuid()", "client_ts = now()", "server_ts = now()", "source = 'SERVER'",
                "event_type = 'FILE_CHANGED'", "confidence = 'ATTESTED'", "type_version = 2")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE assessment_events SET " + mutation + " WHERE event_id = ?", target))
                    .isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM assessment_events WHERE event_id = ?", target))
                .isInstanceOf(DataAccessException.class);
        assertThat(row(target)).isEqualTo(original);
        UUID audit = repository.erase(attempt, target, ACTOR, REASON);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM assessment_events WHERE event_id = ?", audit))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> replace(target, marker)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void retainsAuditAndOriginalPayloadIfClearingFailsThenChainsTheRetry() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "AI_REQUEST", AssessmentEventHasher.genesisHash());
        Map<String, Object> original = row(target);
        jdbc.execute("""
                CREATE FUNCTION force_erasure_failure() RETURNS trigger AS $$
                BEGIN RAISE EXCEPTION 'forced test failure'; END; $$ LANGUAGE plpgsql
                """);
        jdbc.execute("""
                CREATE TRIGGER test_erasure_failure BEFORE UPDATE ON assessment_events
                FOR EACH ROW EXECUTE FUNCTION force_erasure_failure()
                """);
        try {
            assertThatThrownBy(() -> repository.erase(attempt, target, ACTOR, REASON)).hasMessage("CLEARING_FAILED");
        } finally {
            jdbc.execute("DROP TRIGGER test_erasure_failure ON assessment_events");
            jdbc.execute("DROP FUNCTION force_erasure_failure()");
        }
        assertThat(row(target)).isEqualTo(original);
        assertThat(count(session)).isEqualTo(2);
        UUID retry = repository.erase(attempt, target, ACTOR, REASON);
        assertThat(row(retry).get("seq")).isEqualTo(2L);
        verifyStream(session, "SERVER");
    }

    @Test
    void matchingAuditPermitsOnlyTheExactMarkerAndNeverMetadataChangesOrAnotherTarget() {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash());
        UUID other = event(session, "CLIENT", 2, "PTY_OUTPUT", row(target).get("event_hash").toString());
        UUID audit = seedAudit(session, target);
        String marker = "{\"erased\":true,\"erasureEventId\":\"" + audit + "\"}";
        Map<String, Object> original = row(target);
        assertThatThrownBy(() -> replace(other, marker)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> replace(target, marker.replace("true", "false")))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> replace(target, marker.replace("}", ",\"content\":\"" + SECRET + "\"}")))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE assessment_events SET payload = CAST(? AS jsonb), payload_canonical = 'unchanged secret'
                WHERE event_id = ?
                """, marker, target)).isInstanceOf(DataAccessException.class);
        for (String mutation : List.of("seq = 10", "payload_hash = repeat('a',64)", "event_hash = repeat('b',64)",
                "prev_hash = repeat('c',64)", "event_id = gen_random_uuid()", "client_ts = now()",
                "server_ts = now()", "source = 'SERVER'", "event_type = 'FILE_CHANGED'", "confidence = 'ATTESTED'",
                "type_version = 2", "session_id = '" + session(UUID.randomUUID()) + "'")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE assessment_events SET payload = CAST(? AS jsonb), "
                    + "payload_canonical = ?, " + mutation + " WHERE event_id = ?", marker, marker, target))
                    .isInstanceOf(DataAccessException.class);
        }
        assertThat(row(target)).isEqualTo(original);
        replace(target, marker);
        assertThat(row(target)).containsAllEntriesOf(withoutPayload(original));
        assertThat(row(target).get("payload_canonical")).isEqualTo(marker);
    }

    @Test
    void concurrentRequestsProduceOnlyOneSuccessfulErasureAndOneAudit() throws Exception {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "PTY_COMMAND", AssessmentEventHasher.genesisHash());
        Callable<String> command = () -> {
            try {
                repository.erase(attempt, target, ACTOR, REASON);
                return "ERASED";
            } catch (EvidenceErasureException failure) {
                return failure.code().name();
            }
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            List<Future<String>> results = workers.invokeAll(List.of(command, command));
            assertThat(List.of(results.get(0).get(), results.get(1).get()))
                    .containsExactlyInAnyOrder("ERASED", "ALREADY_ERASED");
        }
        assertThat(count(session)).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "[\"00000000-0000-0000-0000-000000000000\"]", "\"not-an-array\"",
            "[\"%s\",\"00000000-0000-0000-0000-000000000000\"]"})
    void hashBindingCannotReplaceTheRequiredSingleTargetEventIdsArray(String targetIdsJson) {
        UUID attempt = UUID.randomUUID();
        UUID session = session(attempt);
        UUID target = event(session, "CLIENT", 1, "PTY_OUTPUT", AssessmentEventHasher.genesisHash());
        Map<String, Object> original = row(target);
        UUID audit = seedAudit(session, target, targetIdsJson.formatted(target));
        String marker = "{\"erased\":true,\"erasureEventId\":\"" + audit + "\"}";

        assertThatThrownBy(() -> replace(target, marker)).isInstanceOf(DataAccessException.class);
        assertThat(row(target)).isEqualTo(original);
        verifyStream(session, "CLIENT");
        verifyStream(session, "SERVER");
    }

    private void verifyStream(UUID session, String stream) {
        String previous = AssessmentEventHasher.genesisHash();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT * FROM assessment_events WHERE session_id = ? AND stream = ? ORDER BY seq", session, stream)) {
            JsonNode payload = MAPPER.readTree(row.get("payload").toString());
            String payloadHash = row.get("payload_hash").toString();
            if (jdbc.queryForObject("SELECT assessment_erasure_audit(e) IS NULL FROM assessment_events e "
                    + "WHERE event_id = ?", Boolean.class, row.get("event_id"))) {
                assertThat(AssessmentEventHasher.payloadHash(payload)).isEqualTo(payloadHash);
            }
            assertThat(row.get("prev_hash")).isEqualTo(previous);
            ObjectNode envelope = envelope(session, stream, ((Number) row.get("seq")).longValue(),
                    row.get("event_type").toString(), payloadHash, previous);
            envelope.put("clientTs", java.time.format.DateTimeFormatter
                    .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC)
                    .format(((Timestamp) row.get("client_ts")).toInstant()));
            previous = AssessmentEventHasher.sha256Canonical(envelope);
            assertThat(row.get("event_hash")).isEqualTo(previous);
        }
    }

    private UUID session(UUID attempt) {
        UUID session = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (session_id, attempt_id, student_id, device_key_id,
                    device_public_key, install_id, app_version, os, token_expires_at,
                    scopes, state, liveness, created_at, version)
                VALUES (?, ?, 'student', ?, 'public-key', ?, '1.0', 'test', now() + interval '1 day',
                    'INGEST', 'ACTIVE', 'ONLINE', now(), 0)
                """, session, attempt.toString(), UUID.randomUUID().toString(), UUID.randomUUID());
        return session;
    }

    private UUID event(UUID session, String stream, long seq, String type, String previous) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("content", SECRET);
        return event(session, stream, seq, type, previous, payload);
    }

    private UUID event(UUID session, String stream, long seq, String type, String previous, ObjectNode payload) {
        UUID id = UUID.randomUUID();
        String hash = AssessmentEventHasher.payloadHash(payload);
        ObjectNode envelope = envelope(session, stream, seq, type, hash, previous);
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, CAST(? AS jsonb), ?, ?, ?, ?, ?, 'CLIENT_REPORTED')
                """, id, session, stream, seq, Timestamp.from(Instant.parse(TIME)), Timestamp.from(Instant.parse(TIME)),
                type, payload.toString(), payload.toString(), hash, previous,
                AssessmentEventHasher.sha256Canonical(envelope), envelope.path("source").asString());
        return id;
    }

    private ObjectNode envelope(UUID session, String stream, long seq, String type, String hash, String previous) {
        return JsonNodeFactory.instance.objectNode().put("sessionId", session.toString()).put("stream", stream)
                .put("seq", seq).put("clientTs", TIME).put("type", type).put("typeVersion", 1)
                .put("payloadHash", hash).put("prevHash", previous)
                .put("source", "SERVER".equals(stream) ? "EVIDENCE_STORE" : "AGENT");
    }

    private Map<String, Object> row(UUID id) {
        return jdbc.queryForMap("SELECT * FROM assessment_events WHERE event_id = ?", id);
    }

    private UUID seedAudit(UUID session, UUID target) {
        return seedAudit(session, target, "[\"" + target + "\"]");
    }

    private UUID seedAudit(UUID session, UUID target, String targetIdsJson) {
        UUID audit = UUID.randomUUID();
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("actorId", ACTOR)
                .put("reason", REASON).put("erasedAt", TIME);
        if (!targetIdsJson.isEmpty()) {
            payload.set("targetEventIds", MAPPER.readTree(targetIdsJson));
        }
        payload.putArray("targets").addObject().put("eventId", target.toString())
                .put("payloadHash", row(target).get("payload_hash").toString());
        String hash = AssessmentEventHasher.payloadHash(payload);
        ObjectNode envelope = envelope(session, "SERVER", 1, "PAYLOAD_ERASED", hash, AssessmentEventHasher.genesisHash());
        jdbc.update("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'SERVER', 1, ?, ?, 'PAYLOAD_ERASED', 1, CAST(? AS jsonb), ?, ?, ?, ?,
                    'EVIDENCE_STORE', 'ATTESTED')
                """, audit, session, Timestamp.from(Instant.parse(TIME)), Timestamp.from(Instant.parse(TIME)),
                payload.toString(), payload.toString(), hash, AssessmentEventHasher.genesisHash(),
                AssessmentEventHasher.sha256Canonical(envelope));
        return audit;
    }

    private Map<String, Object> withoutPayload(Map<String, Object> row) {
        Map<String, Object> metadata = new java.util.HashMap<>(row);
        metadata.remove("payload");
        metadata.remove("payload_canonical");
        return metadata;
    }

    private long count(UUID session) {
        return jdbc.queryForObject("SELECT count(*) FROM assessment_events WHERE session_id = ?", Long.class, session);
    }

    private void replace(UUID target, String marker) {
        jdbc.update("UPDATE assessment_events SET payload = CAST(? AS jsonb), payload_canonical = ? WHERE event_id = ?",
                marker, marker, target);
    }
}
