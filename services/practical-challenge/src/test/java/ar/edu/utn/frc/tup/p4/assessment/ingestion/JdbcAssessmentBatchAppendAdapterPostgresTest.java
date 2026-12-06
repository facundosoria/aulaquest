package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ConfidenceProjectionService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CorroborationPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** PostgreSQL integration tests for append, idempotency and immutable evidence rows. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcAssessmentBatchAppendAdapterPostgresTest {

    /** Cryptographic fixture decoder. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** Shared contract fixture identity. */
    private static final String SESSION_ID = "d9428888-122b-4a3b-8b5a-55b1e3f6a102";
    /** Empty-chain starting hash. */
    private static final String GENESIS_HASH = "0".repeat(64);

    /** Real database for append-only evidence and transaction semantics. */
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcAssessmentBatchAppendAdapterPostgresTest.class);

    /** Migrated database handle. */
    private static JdbcTemplate jdbcTemplate;
    /** Shared database transaction boundary. */
    private static TransactionTemplate transactionTemplate;
    /** Append adapter under test. */
    private JdbcAssessmentBatchAppendAdapter adapter;
    /** Verified fixture batch. */
    private AssessmentBatch batch;
    /** Paired session identity. */
    private AuthenticatedAssessmentSession session;

    @BeforeAll
    static void migratePostgres() {
        AssessmentIngestionPostgresSupport.Harness harness = AssessmentIngestionPostgresSupport.migrate(POSTGRES);
        jdbcTemplate = harness.jdbc();
        transactionTemplate = harness.transactions();
    }

    @BeforeEach
    void insertPairedSession() throws Exception {
        adapter = new JdbcAssessmentBatchAppendAdapter(jdbcTemplate, transactionTemplate, Duration.ofMinutes(10));
        batch = readBatch();
        session = new AuthenticatedAssessmentSession(batch.sessionId(), "fixture-key",
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=");
        insertSession(batch.sessionId(), "attempt-1", "fixture-key", session.devicePublicKeyBase64());
    }

    private void insertSession(UUID sessionId, String attemptId, String deviceKeyId, String devicePublicKeyBase64) {
        jdbcTemplate.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, attemptId, "student-" + sessionId, deviceKeyId, devicePublicKeyBase64,
                UUID.randomUUID(), Timestamp.from(Instant.now().plusSeconds(3600)),
                GENESIS_HASH, GENESIS_HASH);
    }

    @AfterEach
    void resetEvidence() {
        // The immutability triggers reject DELETE on the evidence tables; TRUNCATE resets
        // without firing them, so every test starts from an empty store. CASCADE is needed
        // because assessment_gaps (V16) references assessment_sessions.
        AssessmentIngestionPostgresSupport.truncateEvidence(jdbcTemplate);
    }

    @Test
    void appendsEventsAndReturnsTheOriginalReceiptOnAnExactRetry() {
        AssessmentAppendResult inserted = adapter.appendWithDisposition(session, batch);
        AssessmentAppendResult duplicate = adapter.appendWithDisposition(session, batch);
        AssessmentBatchReceipt first = inserted.receipt();
        AssessmentBatchReceipt retry = duplicate.receipt();

        assertEquals(true, inserted.inserted());
        assertEquals(AssessmentAppendResult.Placement.CONTIGUOUS, inserted.placement());
        assertEquals(false, duplicate.inserted());
        assertEquals(null, duplicate.placement());
        assertEquals(first, retry);
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM assessment_events WHERE session_id = ?", Integer.class, batch.sessionId()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM assessment_batches WHERE session_id = ?", Integer.class, batch.sessionId()));
        String canonicalPayload = jdbcTemplate.queryForObject(
                "SELECT payload_canonical FROM assessment_events WHERE event_id = ?", String.class,
                batch.events().get(0).eventId());
        assertEquals(new String(JcsCanonicalizer.canonicalize(batch.events().get(0).payload()),
                StandardCharsets.UTF_8), canonicalPayload);
    }

    @Test
    void persistsTheMeasuredClockSkewReadableByTheFlagPath() {
        AssessmentBatchReceipt receipt = adapter.appendVerified(session, batch);

        Long storedSkew = jdbcTemplate.queryForObject(
                "SELECT skew_ms FROM assessment_batches WHERE batch_id = ?", Long.class, batch.batchId());
        Timestamp acceptedAt = jdbcTemplate.queryForObject(
                "SELECT accepted_at FROM assessment_batches WHERE batch_id = ?", Timestamp.class, batch.batchId());
        long measured = acceptedAt.toInstant().toEpochMilli()
                - Instant.parse(batch.clientSentAt()).toEpochMilli();

        assertEquals(measured, storedSkew.longValue());
        assertEquals(measured, receipt.skewMs());

        List<AssessmentEventReadRepository.BatchSkew> skews =
                new AssessmentEventReadRepository(jdbcTemplate).findBatchSkews("attempt-1");
        assertEquals(1, skews.size());
        assertEquals(batch.batchId(), skews.get(0).batchId());
        assertEquals(measured, skews.get(0).skewMs());
    }

    @Test
    void storesAClientClaimOfAttestedAsClientReportedAndProjectsItUnchanged() {
        DeviceKeyFixture device = new DeviceKeyFixture();
        UUID sessionId = UUID.randomUUID();
        insertSession(sessionId, "attempt-confidence-1", device.keyId(), device.publicKeyBase64());
        AssessmentBatch claiming = batchClaimingAttested(sessionId, device);
        UUID eventId = claiming.events().get(0).eventId();

        AssessmentBatchReceipt receipt = adapter.appendVerified(new AuthenticatedAssessmentSession(sessionId,
                device.keyId(), device.publicKeyBase64()), claiming);

        assertEquals(claiming.batchId(), receipt.batchId());
        assertEquals("CLIENT_REPORTED", storedConfidence(eventId));
        assertEquals("ATTESTED", claimedConfidence(eventId));

        AssessmentEventReadRepository events = new AssessmentEventReadRepository(jdbcTemplate);
        CorroborationPort.EvidenceFact fact = events.findProjectionFacts("attempt-confidence-1").stream()
                .filter(candidate -> candidate.eventId().equals(eventId))
                .findFirst().orElseThrow();
        ConfidenceProjectionService projection = new ConfidenceProjectionService(corroboration -> Optional.empty());

        assertEquals("CLIENT_REPORTED", fact.confidence());
        assertEquals("CLIENT_REPORTED", projection.project(fact).label());
        assertEquals(List.of(), projection.project(fact).references());

        // The projection is read only: the server-assigned label and the signed client
        // payload survive it untouched.
        assertEquals("CLIENT_REPORTED", storedConfidence(eventId));
        assertEquals("ATTESTED", claimedConfidence(eventId));
    }

    @Test
    void rejectsReplayedSequenceRangesAndConflictingBatchIds() {
        adapter.appendVerified(session, batch);
        AssessmentBatch replay = copyWithBatchId(UUID.randomUUID());

        AssessmentIngestionException replayFailure = assertThrows(AssessmentIngestionException.class,
                () -> adapter.appendVerified(session, replay));
        assertEquals(AssessmentIngestionFailure.REPLAY, replayFailure.category());
        assertEquals(1L, replayFailure.lastAcceptedSeq());
        assertEquals(batch.events().get(0).hash(), replayFailure.lastAcceptedHash());
        assertEquals(adapterReceiptHash(), replayFailure.lastReceiptHash());

        AssessmentBatch conflict = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), batch.keyId(), "a".repeat(64), batch.signature());
        AssessmentIngestionException conflictFailure = assertThrows(AssessmentIngestionException.class,
                () -> adapter.appendVerified(session, conflict));
        assertEquals(AssessmentIngestionFailure.IDEMPOTENCY_CONFLICT, conflictFailure.category());
    }

    @Test
    void postgresRejectsEvidenceUpdatesAndDeletes() {
        adapter.appendVerified(session, batch);
        UUID eventId = batch.events().get(0).eventId();

        assertThrows(RuntimeException.class, () -> jdbcTemplate.update(
                "UPDATE assessment_events SET event_type = 'TAMPERED' WHERE event_id = ?", eventId));
        assertThrows(RuntimeException.class, () -> jdbcTemplate.update(
                "DELETE FROM assessment_events WHERE event_id = ?", eventId));
    }

    private String adapterReceiptHash() {
        return jdbcTemplate.queryForObject(
                "SELECT last_server_hash FROM assessment_sessions WHERE session_id = ?", String.class,
                batch.sessionId()).trim();
    }

    @Test
    void returnsAConflictWhenAClientReusesAnEventIdAcrossSessions() {
        adapter.appendVerified(session, batch);
        UUID otherSessionId = UUID.randomUUID();
        insertSession(otherSessionId, "attempt-2", session.deviceKeyId(), session.devicePublicKeyBase64());
        ClientEventEnvelope original = batch.events().get(0);
        ClientEventEnvelope reusedId = new ClientEventEnvelope(original.eventId(), otherSessionId,
                original.stream(), original.seq(), original.clientTs(), original.type(), original.typeVersion(),
                original.payload(), original.payloadHash(), original.prevHash(), original.hash(), original.source());
        AssessmentBatch conflicting = new AssessmentBatch(UUID.randomUUID(), otherSessionId, batch.stream(), 1, 1,
                List.of(reusedId), null, batch.prevReceiptHash(), batch.clientSentAt(), batch.keyId(),
                batch.batchHash(), batch.signature());
        AuthenticatedAssessmentSession other = new AuthenticatedAssessmentSession(otherSessionId,
                session.deviceKeyId(), session.devicePublicKeyBase64());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> adapter.appendVerified(other, conflicting));
        assertEquals(AssessmentIngestionFailure.EVENT_ID_CONFLICT, exception.category());
    }

    private AssessmentBatch copyWithBatchId(UUID newBatchId) {
        return new AssessmentBatch(newBatchId, batch.sessionId(), batch.stream(), batch.firstSeq(), batch.lastSeq(),
                batch.events(), batch.treeHash(), batch.prevReceiptHash(), batch.clientSentAt(), batch.keyId(),
                batch.batchHash(), batch.signature());
    }

    private String storedConfidence(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT confidence FROM assessment_events WHERE event_id = ?", String.class, eventId);
    }

    private String claimedConfidence(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT payload ->> 'confidence' FROM assessment_events WHERE event_id = ?", String.class, eventId);
    }

    private AssessmentBatch batchClaimingAttested(UUID sessionId, DeviceKeyFixture device) {
        String clientTs = "2026-10-03T12:31:00.000Z";
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("intervalSec", 20)
                .put("bufferedEvents", 0)
                .put("confidence", "ATTESTED");
        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        ClientEventEnvelope draft = new ClientEventEnvelope(eventId, sessionId, AssessmentStream.CLIENT, 1,
                clientTs, "HEARTBEAT", 1, payload, payloadHash, GENESIS_HASH, GENESIS_HASH,
                AssessmentEventSource.AGENT);
        ClientEventEnvelope event = new ClientEventEnvelope(eventId, sessionId, AssessmentStream.CLIENT, 1,
                clientTs, "HEARTBEAT", 1, payload, payloadHash, GENESIS_HASH,
                AssessmentEventHasher.eventHash(draft), AssessmentEventSource.AGENT);
        UUID batchId = UUID.randomUUID();
        AssessmentBatch draftBatch = new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, 1, 1,
                List.of(event), null, GENESIS_HASH, clientTs, device.keyId(), GENESIS_HASH, "draft");
        String batchHash = AssessmentBatchHasher.computeBatchHash(draftBatch);
        return new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, 1, 1, List.of(event), null,
                GENESIS_HASH, clientTs, device.keyId(), batchHash, device.signDigest(batchHash));
    }

    private AssessmentBatch readBatch() throws Exception {
        JsonNode eventFixture = readFixture("/assessment-contract/client-event-v1.json");
        JsonNode eventInput = eventFixture.get("input");
        JsonNode eventExpected = eventFixture.get("expected");
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(eventInput.get("eventId").asString()),
                UUID.fromString(eventInput.get("sessionId").asString()), AssessmentStream.CLIENT,
                eventInput.get("seq").longValue(), eventInput.get("clientTs").asString(),
                eventInput.get("type").asString(), eventInput.get("typeVersion").intValue(),
                eventInput.get("payload"), eventExpected.get("payloadHash").asString(),
                eventExpected.get("prevHash").asString(), eventExpected.get("eventHash").asString(),
                AssessmentEventSource.AGENT);
        JsonNode batchFixture = readFixture("/assessment-contract/assessment-batch-v1.json");
        JsonNode batchData = batchFixture.get("batch");
        JsonNode expected = batchFixture.get("expected");
        return new AssessmentBatch(UUID.fromString(batchData.get("batchId").asString()),
                UUID.fromString(batchData.get("sessionId").asString()), AssessmentStream.CLIENT,
                1, 1, List.of(event), null, batchData.get("prevReceiptHash").asString(),
                "2026-10-03T12:31:00.000Z", "fixture-key", expected.get("batchHash").asString(),
                expected.get("signatureBase64").asString());
    }

    private JsonNode readFixture(String resource) throws Exception {
        try (var stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture " + resource);
            }
            return MAPPER.readTree(stream);
        }
    }
}
