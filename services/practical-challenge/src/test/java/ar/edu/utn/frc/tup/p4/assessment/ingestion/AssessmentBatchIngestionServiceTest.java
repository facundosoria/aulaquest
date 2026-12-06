package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import ar.edu.utn.frc.tup.p4.assessment.observability.IngestionMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.Ed25519PublicKeyEncoding;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchConsentGate;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssessmentBatchIngestionServiceTest {

    /** Reads the shared cryptographic fixtures. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    /** Deterministic rate-limiter and liveness clock. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-03T12:00:00Z"), ZoneOffset.UTC);
    /** Append boundary, called only after verification. */
    private AssessmentBatchAppendPort appendPort;
    /** Best-effort rejection evidence boundary. */
    private AssessmentRejectionEvidencePort rejectionEvidence;
    /** Signal boundary following the append result. */
    private SessionLivenessService liveness;
    /** Consent check of the batch, called after verification and before the append. */
    private BatchConsentGate consentGate;
    /** Service under test. */
    private AssessmentBatchIngestionService service;
    /** Signed fixture batch. */
    private AssessmentBatch batch;
    /** Fixture session and registered device key. */
    private AuthenticatedAssessmentSession session;
    /** Per-test metric values. */
    private SimpleMeterRegistry registry;

    @BeforeEach
    void setUp() throws IOException {
        appendPort = mock(AssessmentBatchAppendPort.class);
        rejectionEvidence = mock(AssessmentRejectionEvidencePort.class);
        liveness = mock(SessionLivenessService.class);
        consentGate = mock(BatchConsentGate.class);
        registry = new SimpleMeterRegistry();
        service = serviceWith(new AssessmentIngestionProperties(1_048_576L, 500, 262_144L));
        batch = readBatch();
        session = new AuthenticatedAssessmentSession(batch.sessionId(), "fixture-key",
                Ed25519PublicKeyEncoding.rawToSpkiBase64ForStoredRecordCompatibility(
                        "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk="));
    }

    private AssessmentBatchIngestionService serviceWith(AssessmentIngestionProperties properties) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("registry", registry);
        AssessmentBatchIngestionService built = new AssessmentBatchIngestionService(appendPort, properties,
                new IngestionRateLimiter(properties, CLOCK), rejectionEvidence, liveness, CLOCK,
                new IngestionMetrics(beans.getBeanProvider(MeterRegistry.class)));
        built.setConsentGate(consentGate);
        return built;
    }

    @Test
    void appendsOnlyAfterSessionKeyAndEd25519SignatureAreVerified() {
        AssessmentBatchReceipt receipt = receipt();
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(inserted(receipt));

        assertEquals(receipt, service.ingest(session, batch));
        verify(appendPort).appendWithDisposition(session, batch);
    }

    @Test
    void checksTheConsentOfEveryVerifiedBatchBeforeTheAppend() {
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(inserted(receipt()));

        service.ingest(session, batch);

        verify(consentGate).require(batch.sessionId(), batch);
    }

    @Test
    void aBatchTheAcceptedConsentDoesNotCoverIsMalformedAndNeverAppended() {
        doThrow(new IllegalArgumentException("needs consent 5")).when(consentGate).require(batch.sessionId(), batch);

        AssessmentIngestionException rejected = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, batch));

        assertEquals(AssessmentIngestionFailure.MALFORMED, rejected.category());
        verify(appendPort, never()).appendWithDisposition(any(), any());
    }

    @Test
    void aNullConsentGateIsRefused() {
        assertThrows(NullPointerException.class, () -> service.setConsentGate(null));
    }

    @Test
    void withoutAWiredGateABatchThatNeedsTheAiConsentFailsClosed() {
        AssessmentBatch aiEvents = withType(AiEvidenceTypes.IDE_AI_SETTINGS_CHANGED);

        assertThrows(IllegalArgumentException.class,
                () -> AssessmentBatchIngestionService.FAIL_CLOSED.require(batch.sessionId(), aiEvents));
        AssessmentBatchIngestionService.FAIL_CLOSED.require(batch.sessionId(), batch);
    }

    @Test
    void recordsAServerClockSignalAfterAnAcceptedBatch() {
        AssessmentBatchReceipt receipt = receipt();
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(inserted(receipt));

        assertEquals(receipt, service.ingest(session, batch));

        verify(liveness).recordSignal(session.sessionId(), CLOCK.instant());
    }

    @Test
    void neverSignalsForARejectedBatch() {
        AssessmentBatch tampered = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), batch.keyId(), "0".repeat(64), batch.signature());

        assertThrows(AssessmentIngestionException.class, () -> service.ingest(session, tampered));

        verify(appendPort, never()).appendWithDisposition(session, tampered);
        verify(liveness, never()).recordSignal(any(), any());
    }

    @Test
    void refusesAnotherSessionBeforeCallingTheAppendPort() {
        AuthenticatedAssessmentSession otherSession = new AuthenticatedAssessmentSession(
                UUID.randomUUID(), session.deviceKeyId(), session.devicePublicKeyBase64());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(otherSession, batch));

        assertEquals(AssessmentIngestionFailure.SESSION_MISMATCH, exception.category());
        verify(appendPort, never()).appendWithDisposition(otherSession, batch);
    }

    @Test
    void refusesAKeyIdThatDoesNotMatchThePairedDevice() {
        AssessmentBatch wrongKey = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), "other-key", batch.batchHash(), batch.signature());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, wrongKey));

        assertEquals(AssessmentIngestionFailure.DEVICE_KEY_MISMATCH, exception.category());
        verify(appendPort, never()).appendWithDisposition(session, wrongKey);
    }

    @Test
    void refusesTamperedBatchBeforeCallingTheAppendPort() {
        AssessmentBatch tampered = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), batch.keyId(), "0".repeat(64), batch.signature());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, tampered));

        assertEquals(AssessmentIngestionFailure.BATCH_HASH_INVALID, exception.category());
        verify(appendPort, never()).appendWithDisposition(session, tampered);
    }

    @Test
    void refusesMalformedPairedRawKeyBeforeCallingTheAppendPort() {
        AuthenticatedAssessmentSession malformedKey = new AuthenticatedAssessmentSession(
                session.sessionId(), session.deviceKeyId(), "not-base64");

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(malformedKey, batch));

        assertEquals(AssessmentIngestionFailure.SIGNATURE_INVALID, exception.category());
        verify(appendPort, never()).appendWithDisposition(malformedKey, batch);
    }

    @Test
    void refusesABatchAboveTheConfiguredEventByteLimitBeforeCallingTheAppendPort() {
        service = serviceWith(new AssessmentIngestionProperties(1_048_576L, 500, 1L));

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, batch));

        assertEquals(AssessmentIngestionFailure.BATCH_TOO_LARGE, exception.category());
        verify(appendPort, never()).appendWithDisposition(session, batch);
    }

    @Test
    void refusesABatchWhenTheSessionExceedsTheConfiguredRateLimit() {
        service = serviceWith(new AssessmentIngestionProperties(1_048_576L, 500, 262_144L,
                new AssessmentIngestionProperties.RateLimit(1, Duration.ofMinutes(1))));
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(inserted(receipt()));

        service.ingest(session, batch);
        assertThrows(SourceRateLimitedException.class, () -> service.ingest(session, batch));

        verify(appendPort, times(1)).appendWithDisposition(session, batch);
        assertEquals(1, outcome("rejected", "RATE_LIMITED"));
        assertEquals(1, outcome("accepted", "NONE"));
    }

    @Test
    void recordsTheRejectionEvidenceWithItsStableCategory() {
        AssessmentBatch wrongKey = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), "other-key", batch.batchHash(), batch.signature());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, wrongKey));

        assertEquals(AssessmentIngestionFailure.DEVICE_KEY_MISMATCH, exception.category());
        verify(rejectionEvidence).record(session, wrongKey, AssessmentIngestionFailure.DEVICE_KEY_MISMATCH);
    }

    @Test
    void keepsTheRejectionWhenTheEvidenceCannotBeRecorded() {
        service = serviceWith(new AssessmentIngestionProperties(1_048_576L, 500, 1L));
        doThrow(new IllegalStateException("database down")).when(rejectionEvidence)
                .record(any(), any(), any());

        AssessmentIngestionException exception = assertThrows(AssessmentIngestionException.class,
                () -> service.ingest(session, batch));

        assertEquals(AssessmentIngestionFailure.BATCH_TOO_LARGE, exception.category());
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

    private AssessmentBatch withType(String type) {
        ClientEventEnvelope original = batch.events().getFirst();
        ClientEventEnvelope event = new ClientEventEnvelope(original.eventId(), original.sessionId(),
                original.stream(), original.seq(), original.clientTs(), type, original.typeVersion(),
                original.payload(), original.payloadHash(), original.prevHash(), original.hash(),
                original.source());
        return new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(), batch.firstSeq(),
                batch.lastSeq(), List.of(event), batch.treeHash(), batch.prevReceiptHash(), batch.clientSentAt(),
                batch.keyId(), batch.batchHash(), batch.signature());
    }

    private AssessmentBatchReceipt receipt() {
        return new AssessmentBatchReceipt(batch.batchId(), batch.sessionId(), 1, 1, 2,
                java.time.Instant.parse("2026-10-03T12:31:01Z"), "3".repeat(64), List.of(), "ACTIVE", 20, 0);
    }

    private AssessmentAppendResult inserted(AssessmentBatchReceipt receipt) {
        return new AssessmentAppendResult(receipt, true, AssessmentAppendResult.Placement.CONTIGUOUS);
    }

    @Test
    void lateLivenessFailurePreservesAcceptedOutcomeAndStoredEventsExactlyOnce() {
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(inserted(receipt()));
        doThrow(new IllegalStateException("liveness failed")).when(liveness).recordSignal(any(), any());
        assertThrows(IllegalStateException.class, () -> service.ingest(session, batch));
        assertEquals(1, outcome("accepted", "NONE"));
        assertEquals(0, outcome("error", "INTERNAL_ERROR"));
        assertEquals(1, registry.get("assessment.ingestion.events.stored")
                .tag("event_type", batch.events().get(0).type()).counter().count());
        assertEquals(1, registry.get("assessment.ingestion.signal.failures").counter().count());
        assertEquals(1, registry.get("assessment.ingestion.duration").timer().count());
    }

    @Test
    void lateLivenessFailurePreservesDuplicateOutcomeWithoutAddingEvents() {
        when(appendPort.appendWithDisposition(session, batch)).thenReturn(new AssessmentAppendResult(receipt(), false, null));
        doThrow(new IllegalStateException("liveness failed")).when(liveness).recordSignal(any(), any());
        assertThrows(IllegalStateException.class, () -> service.ingest(session, batch));
        assertEquals(1, outcome("duplicate", "NONE"));
        assertEquals(0, outcome("accepted", "NONE"));
        assertEquals(0, outcome("error", "INTERNAL_ERROR"));
        assertEquals(0, registry.get("assessment.ingestion.events.stored")
                .tag("event_type", batch.events().get(0).type()).counter().count());
    }

    @Test
    void appendFailureAndInvalidArgumentsHaveOneErrorOutcomeAndAlwaysStopTheTimer() {
        when(appendPort.appendWithDisposition(session, batch)).thenThrow(new IllegalStateException("DB failed"));
        assertThrows(IllegalStateException.class, () -> service.ingest(session, batch));
        assertThrows(NullPointerException.class, () -> service.ingest(null, batch));
        assertThrows(NullPointerException.class, () -> service.ingest(session, null));
        assertEquals(3, outcome("error", "INTERNAL_ERROR"));
        assertEquals(0, outcome("accepted", "NONE"));
        assertEquals(3, registry.get("assessment.ingestion.duration").timer().count());
    }

    private double outcome(String outcome, String reason) {
        return registry.counter("assessment.ingestion.batches", "outcome", outcome, "reason", reason).count();
    }

    @Test
    void receiptOnlyCompatibilityMethodKeepsTheWireReceiptUnchanged() {
        AssessmentBatchReceipt receipt = receipt();
        AssessmentBatchAppendPort port = (authenticated, verified) -> inserted(receipt);
        assertEquals(receipt, port.appendVerified(session, batch));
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
