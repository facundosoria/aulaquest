package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.contract.Ed25519PublicKeyEncoding;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionEvents;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Taiga #6322/#6324: an accepted telemetry batch refreshes the connection state of the
 * session (SES-008) with the server clock, so an OFFLINE session returns ONLINE, while a
 * rejected batch never signals and leaves the session offline.
 */
class AssessmentBatchIngestionLivenessTest {

    /** Shared contract fixture decoder. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** Signal time observed by the service. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-03T12:31:01Z"), ZoneOffset.UTC);
    /** Previous signal, old enough to leave the session offline. */
    private static final Instant LAST_SIGNAL = Instant.parse("2026-10-03T12:20:00Z");

    /** Append disposition supplied after successful verification. */
    private final AssessmentBatchAppendPort appendPort = mock(AssessmentBatchAppendPort.class);
    /** Session persistence used by the actual liveness service. */
    private final SessionStore sessions = mock(SessionStore.class);
    /** Post-commit session evidence boundary. */
    private final SessionEvents events = mock(SessionEvents.class);

    /** Ingestion with real liveness behavior. */
    private AssessmentBatchIngestionService service;
    /** Offline persisted session fixture. */
    private AssessmentSessionEntity stored;
    /** Signed client fixture batch. */
    private AssessmentBatch batch;
    /** Authenticated fixture identity. */
    private AuthenticatedAssessmentSession session;

    @BeforeEach
    void setUp() throws IOException {
        AssessmentIngestionProperties properties = new AssessmentIngestionProperties(1_048_576L, 500, 262_144L);
        service = new AssessmentBatchIngestionService(appendPort, properties,
                new IngestionRateLimiter(properties, CLOCK), mock(AssessmentRejectionEvidencePort.class),
                new SessionLivenessService(sessions, events, assessmentProperties()), CLOCK);
        batch = readBatch();
        session = new AuthenticatedAssessmentSession(batch.sessionId(), "fixture-key",
                Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(
                        "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk="));
        stored = offlineSession(batch.sessionId());
        when(sessions.lockById(batch.sessionId())).thenReturn(Optional.of(stored));
    }

    @Test
    void anAcceptedBatchBringsAnOfflineSessionBackOnlineWithTheServerClock() {
        AssessmentBatchReceipt receipt = receipt();
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(
                new AssessmentAppendResult(receipt, true, AssessmentAppendResult.Placement.CONTIGUOUS));

        AssessmentBatchReceipt returned = service.ingest(session, batch);

        assertThat(returned).isEqualTo(receipt);
        assertThat(stored.getLiveness()).isEqualTo(SessionLiveness.ONLINE);
        assertThat(stored.getLastSignalAt()).isEqualTo(CLOCK.instant());
        verify(sessions).update(stored);
        verify(events).appendAfterCommit(batch.sessionId(), "SESSION_STATE_CHANGED",
                Map.of("from", "OFFLINE", "to", "ONLINE"));
    }

    @Test
    void aRejectedBatchNeverSignalsAndLeavesTheSessionOffline() {
        AssessmentBatch tampered = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), batch.keyId(), "0".repeat(64), batch.signature());

        assertThatThrownBy(() -> service.ingest(session, tampered))
                .isInstanceOf(AssessmentIngestionException.class);

        assertThat(stored.getLiveness()).isEqualTo(SessionLiveness.OFFLINE);
        assertThat(stored.getLastSignalAt()).isEqualTo(LAST_SIGNAL);
        verifyNoInteractions(sessions);
        verifyNoInteractions(events);
    }

    @Test
    void anInvalidSignatureNeverSignalsAndLeavesTheSessionOffline() {
        AuthenticatedAssessmentSession malformedKey = new AuthenticatedAssessmentSession(
                session.sessionId(), session.deviceKeyId(), "not-base64");

        assertThatThrownBy(() -> service.ingest(malformedKey, batch))
                .isInstanceOf(AssessmentIngestionException.class);

        assertThat(stored.getLiveness()).isEqualTo(SessionLiveness.OFFLINE);
        assertThat(stored.getLastSignalAt()).isEqualTo(LAST_SIGNAL);
        verifyNoInteractions(sessions);
        verifyNoInteractions(events);
    }

    private AssessmentSessionEntity offlineSession(UUID sessionId) {
        return AssessmentSessionEntity.builder()
                .id(sessionId)
                .attemptId("fixture-attempt")
                .studentId("fixture-student")
                .activeAttemptId("fixture-attempt")
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.OFFLINE)
                .lastSignalAt(LAST_SIGNAL)
                .tokenExpiresAt(CLOCK.instant().plusSeconds(600))
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.of(SessionScope.INGEST)))
                .build();
    }

    private AssessmentProperties assessmentProperties() {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:TEST-PEPPER",
                10, Duration.ofHours(1),
                new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                new AssessmentProperties.Session(Duration.ofMinutes(30), Duration.ofMinutes(10), 20,
                        Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X-Forwarded-For")));
    }

    private AssessmentBatchReceipt receipt() {
        return new AssessmentBatchReceipt(batch.batchId(), batch.sessionId(), 1, 1, 2,
                CLOCK.instant(), "3".repeat(64), List.of(), "ACTIVE", 20, 0);
    }

    private AssessmentBatch readBatch() throws IOException {
        JsonNode eventFixture = readFixture("/assessment-contract/client-event-v1.json");
        JsonNode eventInput = eventFixture.get("input");
        JsonNode eventExpected = eventFixture.get("expected");
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(eventInput.get("eventId").asString()),
                UUID.fromString(eventInput.get("sessionId").asString()),
                AssessmentStream.CLIENT,
                eventInput.get("seq").longValue(),
                eventInput.get("clientTs").asString(),
                eventInput.get("type").asString(),
                eventInput.get("typeVersion").intValue(),
                eventInput.get("payload"),
                eventExpected.get("payloadHash").asString(),
                eventExpected.get("prevHash").asString(),
                eventExpected.get("eventHash").asString(),
                AssessmentEventSource.AGENT);
        JsonNode batchFixture = readFixture("/assessment-contract/assessment-batch-v1.json");
        JsonNode batchInput = batchFixture.get("batch");
        JsonNode batchExpected = batchFixture.get("expected");
        return new AssessmentBatch(
                UUID.fromString(batchInput.get("batchId").asString()),
                UUID.fromString(batchInput.get("sessionId").asString()),
                AssessmentStream.CLIENT,
                1,
                1,
                List.of(event),
                null,
                batchInput.get("prevReceiptHash").asString(),
                "2026-10-03T12:31:00.000Z",
                "fixture-key",
                batchExpected.get("batchHash").asString(),
                batchExpected.get("signatureBase64").asString());
    }

    private JsonNode readFixture(String resource) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture " + resource);
            }
            return MAPPER.readTree(stream);
        }
    }
}
