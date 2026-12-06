package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** CON-204 boundary tests for the configurable batch and payload limits (ING-007, ING-011). */
class AssessmentBatchValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final UUID SESSION_ID = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final String CLIENT_TS = "2026-10-03T12:30:45.123Z";
    private static final String GENESIS_HASH = "0".repeat(64);
    private static final long CON204_EVENT_BYTES = 262_144L;

    @Test
    void acceptsABatchAtTheEventCountBoundary() {
        AssessmentBatch batch = batchOf(500, heartbeatPayload(0));

        assertDoesNotThrow(() -> AssessmentBatchValidator.validate(batch,
                new AssessmentLimits(500, CON204_EVENT_BYTES)));
    }

    @Test
    void rejectsOneEventAboveTheEventCountBoundary() {
        AssessmentBatch batch = batchOf(501, heartbeatPayload(0));

        assertThrows(AssessmentBatchLimitException.class,
                () -> AssessmentBatchValidator.validate(batch, new AssessmentLimits(500, CON204_EVENT_BYTES)));
    }

    @Test
    void acceptsAPayloadExactlyAtTheConfiguredByteBoundary() {
        JsonNode payload = heartbeatPayload(0);
        int exactBytes = JcsCanonicalizer.canonicalize(payload).length;
        AssessmentBatch batch = batchOf(1, payload);

        assertDoesNotThrow(() -> AssessmentBatchValidator.validate(batch,
                new AssessmentLimits(500, exactBytes)));
    }

    @Test
    void rejectsAPayloadOneByteAboveTheConfiguredByteBoundary() {
        JsonNode payload = heartbeatPayload(0);
        int exactBytes = JcsCanonicalizer.canonicalize(payload).length;
        AssessmentBatch batch = batchOf(1, payload);

        assertThrows(AssessmentBatchLimitException.class,
                () -> AssessmentBatchValidator.validate(batch, new AssessmentLimits(500, exactBytes - 1)));
    }

    @Test
    void defaultLimitsEnforceTheCon204PayloadCap() {
        JsonNode empty = heartbeatPayload(0);
        int baseBytes = JcsCanonicalizer.canonicalize(empty).length;
        JsonNode atCap = heartbeatPayload((int) (CON204_EVENT_BYTES - baseBytes));
        assertEquals(CON204_EVENT_BYTES, JcsCanonicalizer.canonicalize(atCap).length);

        assertDoesNotThrow(() -> AssessmentBatchValidator.validate(batchOf(1, atCap)));
        assertThrows(AssessmentBatchLimitException.class,
                () -> AssessmentBatchValidator.validate(batchOf(1, heartbeatPayload((int) (CON204_EVENT_BYTES - baseBytes + 1)))));
    }

    @Test
    void classifiesAnUnknownTypeAsMalformedBeforeTheSignatureCheck() {
        AssessmentBatch unknown = batchOf(1, MAPPER.createObjectNode().put("x", 1), "FOO",
                AssessmentEventSource.AGENT);

        assertEquals(BatchVerificationVerdict.MALFORMED,
                AssessmentBatchVerifier.verify(unknown, "not-used-by-a-malformed-batch"));
    }

    @Test
    void classifiesAServerOnlyTypeAsMalformedBeforeTheSignatureCheck() {
        AssessmentBatch serverOnly = batchOf(1, MAPPER.createObjectNode().put("ref", "refs/heads/main"),
                "GIT_PUSH_ACCEPTED", AssessmentEventSource.RUNNER);

        assertEquals(BatchVerificationVerdict.MALFORMED,
                AssessmentBatchVerifier.verify(serverOnly, "not-used-by-a-malformed-batch"));
    }

    @Test
    void rejectsANonPositiveFirstSequence() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(0, 1, 1)));
    }

    @Test
    void rejectsALastSequenceBeforeTheFirst() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(2, 1, 1, 2)));
    }

    @Test
    void rejectsARangeThatDoesNotMatchTheFirstEvent() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(2, 2, 1)));
    }

    @Test
    void rejectsARangeThatDoesNotMatchTheLastEvent() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(1, 3, 1)));
    }

    @Test
    void rejectsARangeWithMoreSequencesThanEvents() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(1, 3, 1, 3)));
    }

    @Test
    void rejectsANonContiguousSequence() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(
                batchWithSeqs(1, 3, 1, 3, 3)));
    }

    @Test
    void rejectsABrokenHashChain() {
        AssessmentBatch valid = batchOf(2, heartbeatPayload(0));
        List<ClientEventEnvelope> broken = new ArrayList<>(valid.events());
        ClientEventEnvelope second = broken.get(1);
        broken.set(1, new ClientEventEnvelope(second.eventId(), second.sessionId(), second.stream(),
                second.seq(), second.clientTs(), second.type(), second.typeVersion(), second.payload(),
                second.payloadHash(), GENESIS_HASH, second.hash(), second.source()));
        AssessmentBatch batch = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), broken, valid.treeHash(), valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), valid.batchHash(), valid.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(batch));
    }

    @Test
    void rejectsABatchThatIsNotOnTheClientStream() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch server = new AssessmentBatch(valid.batchId(), valid.sessionId(),
                AssessmentStream.SERVER, valid.firstSeq(), valid.lastSeq(), valid.events(),
                valid.treeHash(), valid.prevReceiptHash(), valid.clientSentAt(), valid.keyId(),
                valid.batchHash(), valid.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(server));
    }

    @Test
    void rejectsATimestampWithoutUtcMillisecondPrecision() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch skewed = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), valid.treeHash(),
                valid.prevReceiptHash(), "2026-10-03T12:31:00.1234Z", valid.keyId(), valid.batchHash(),
                valid.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(skewed));
    }

    @Test
    void rejectsAMalformedTreeHash() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch malformed = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), "not-a-digest", valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), valid.batchHash(), valid.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(malformed));
    }

    @Test
    void acceptsAValidTreeHash() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch withTree = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), GENESIS_HASH, valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), valid.batchHash(), valid.signature());

        assertDoesNotThrow(() -> AssessmentBatchValidator.validate(withTree));
    }

    @Test
    void rejectsANullBatchOrLimits() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertThrows(NullPointerException.class, () -> AssessmentBatchValidator.validate(null));
        assertThrows(NullPointerException.class, () -> AssessmentBatchValidator.validate(valid, null));
    }

    @Test
    void rejectsABlankKeyId() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch noKey = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), valid.treeHash(), valid.prevReceiptHash(),
                valid.clientSentAt(), "  ", valid.batchHash(), valid.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(noKey));
    }

    @Test
    void rejectsAnEventWhosePayloadHashDoesNotMatchItsPayload() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        ClientEventEnvelope event = valid.events().get(0);
        AssessmentBatch tampered = withFirstEvent(valid, new ClientEventEnvelope(event.eventId(),
                event.sessionId(), event.stream(), event.seq(), event.clientTs(), event.type(),
                event.typeVersion(), event.payload(), GENESIS_HASH, event.prevHash(), event.hash(),
                event.source()));

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(tampered));
    }

    @Test
    void rejectsAnEventWhoseHashDoesNotMatchItsEnvelope() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        ClientEventEnvelope event = valid.events().get(0);
        AssessmentBatch tampered = withFirstEvent(valid, new ClientEventEnvelope(event.eventId(),
                event.sessionId(), event.stream(), event.seq(), event.clientTs(), event.type(),
                event.typeVersion(), event.payload(), event.payloadHash(), event.prevHash(),
                GENESIS_HASH, event.source()));

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchValidator.validate(tampered));
    }

    @Test
    void rejectsABatchOutsideTheClientStreamWithTheStreamMessage() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        AssessmentBatch server = new AssessmentBatch(valid.batchId(), valid.sessionId(),
                AssessmentStream.SERVER, valid.firstSeq(), valid.lastSeq(), valid.events(),
                valid.treeHash(), valid.prevReceiptHash(), valid.clientSentAt(), valid.keyId(),
                valid.batchHash(), valid.signature());

        assertRejected(server, "CLIENT stream");
    }

    @Test
    void rejectsAMissingOrBlankSignature() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertRejected(batchWith(valid, valid.treeHash(), valid.prevReceiptHash(), valid.clientSentAt(), null),
                "signature is required");
        assertRejected(batchWith(valid, valid.treeHash(), valid.prevReceiptHash(), valid.clientSentAt(), " "),
                "signature is required");
    }

    @Test
    void rejectsAMissingOrMalformedPreviousReceiptHash() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertRejected(batchWith(valid, null, null, valid.clientSentAt(), valid.signature()),
                "prevReceiptHash must be a lowercase SHA-256 digest");
        assertRejected(batchWith(valid, null, GENESIS_HASH.toUpperCase(java.util.Locale.ROOT).replace('0', 'A'),
                valid.clientSentAt(), valid.signature()), "prevReceiptHash must be a lowercase SHA-256 digest");
        assertRejected(batchWith(valid, "XYZ", valid.prevReceiptHash(), valid.clientSentAt(), valid.signature()),
                "treeHash must be a lowercase SHA-256 digest");
    }

    @Test
    void rejectsAMissingOrBlankClientSentAt() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertRejected(batchWith(valid, null, valid.prevReceiptHash(), null, valid.signature()),
                "clientSentAt is required");
        assertRejected(batchWith(valid, null, valid.prevReceiptHash(), "  ", valid.signature()),
                "clientSentAt is required");
    }

    @Test
    void acceptsAClientSentAtWithNonZeroMilliseconds() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertDoesNotThrow(() -> AssessmentBatchValidator.validate(batchWith(valid, null,
                valid.prevReceiptHash(), "2026-10-03T12:31:00.123Z", valid.signature())));
    }

    @Test
    void rejectsAClientSentAtWithSubMillisecondPrecisionWithItsMessage() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));

        assertRejected(batchWith(valid, null, valid.prevReceiptHash(), "2026-10-03T12:31:00.123456Z",
                valid.signature()), "UTC with millisecond precision");
    }

    @Test
    void reportsTheInvalidSequenceRangeBeforeAnyOtherSequenceCheck() {
        assertRejected(batchWithSeqs(0, 1, 1), "sequence range is invalid");
        assertRejected(batchWithSeqs(2, 1, 1, 2), "sequence range is invalid");
    }

    @Test
    void reportsARangeThatDoesNotMatchTheEdgeEvents() {
        assertRejected(batchWithSeqs(2, 2, 1), "must match the first and last event");
        assertRejected(batchWithSeqs(1, 3, 1), "must match the first and last event");
        assertRejected(batchWithSeqs(1, 3, 1, 3), "exactly one sequence per event");
    }

    @Test
    void reportsANonContiguousSequenceInTheMiddle() {
        assertRejected(batchWithSeqs(1, 3, 1, 3, 3), "must be contiguous");
    }

    @Test
    void reportsADiscontinuousHashChainWithItsOwnMessage() {
        AssessmentBatch valid = batchOf(2, heartbeatPayload(0));
        ClientEventEnvelope second = valid.events().get(1);
        List<ClientEventEnvelope> broken = new ArrayList<>(valid.events());
        broken.set(1, new ClientEventEnvelope(second.eventId(), second.sessionId(), second.stream(),
                second.seq(), second.clientTs(), second.type(), second.typeVersion(), second.payload(),
                second.payloadHash(), GENESIS_HASH, second.hash(), second.source()));

        assertRejected(new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), broken, valid.treeHash(), valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), valid.batchHash(), valid.signature()),
                "hash chain is discontinuous");
    }

    @Test
    void reportsAnEventFromAnotherSessionWithItsOwnMessage() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        ClientEventEnvelope event = valid.events().get(0);

        assertRejected(withFirstEvent(valid, new ClientEventEnvelope(event.eventId(), UUID.randomUUID(),
                event.stream(), event.seq(), event.clientTs(), event.type(), event.typeVersion(),
                event.payload(), event.payloadHash(), event.prevHash(), event.hash(), event.source())),
                "match its session and stream");
    }

    @Test
    void reportsPayloadAndEnvelopeHashMismatchesWithTheirOwnMessages() {
        AssessmentBatch valid = batchOf(1, heartbeatPayload(0));
        ClientEventEnvelope event = valid.events().get(0);

        assertRejected(withFirstEvent(valid, new ClientEventEnvelope(event.eventId(), event.sessionId(),
                event.stream(), event.seq(), event.clientTs(), event.type(), event.typeVersion(),
                event.payload(), GENESIS_HASH, event.prevHash(), event.hash(), event.source())),
                "payload hash does not match its payload");
        assertRejected(withFirstEvent(valid, new ClientEventEnvelope(event.eventId(), event.sessionId(),
                event.stream(), event.seq(), event.clientTs(), event.type(), event.typeVersion(),
                event.payload(), event.payloadHash(), event.prevHash(), GENESIS_HASH, event.source())),
                "hash does not match its envelope");
    }

    private static void assertRejected(AssessmentBatch batch, String messagePart) {
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> AssessmentBatchValidator.validate(batch));
        org.junit.jupiter.api.Assertions.assertTrue(thrown.getMessage().contains(messagePart),
                () -> "expected '" + messagePart + "' in: " + thrown.getMessage());
    }

    private static AssessmentBatch batchWith(AssessmentBatch batch, String treeHash, String prevReceiptHash,
            String clientSentAt, String signature) {
        return new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(), batch.firstSeq(),
                batch.lastSeq(), batch.events(), treeHash, prevReceiptHash, clientSentAt, batch.keyId(),
                batch.batchHash(), signature);
    }

    private AssessmentBatch withFirstEvent(AssessmentBatch batch, ClientEventEnvelope replacement) {
        List<ClientEventEnvelope> events = new ArrayList<>(batch.events());
        events.set(0, replacement);
        return new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(), batch.firstSeq(),
                batch.lastSeq(), events, batch.treeHash(), batch.prevReceiptHash(), batch.clientSentAt(),
                batch.keyId(), batch.batchHash(), batch.signature());
    }

    private AssessmentBatch batchWithSeqs(long firstSeq, long lastSeq, long... seqs) {
        List<ClientEventEnvelope> events = new ArrayList<>();
        String prevHash = GENESIS_HASH;
        for (long seq : seqs) {
            JsonNode payload = heartbeatPayload(0);
            String payloadHash = AssessmentEventHasher.payloadHash(payload);
            ClientEventEnvelope provisional = new ClientEventEnvelope(UUID.randomUUID(), SESSION_ID,
                    AssessmentStream.CLIENT, seq, CLIENT_TS, "HEARTBEAT", 1, payload, payloadHash,
                    prevHash, GENESIS_HASH, AssessmentEventSource.AGENT);
            String hash = AssessmentEventHasher.eventHash(provisional);
            events.add(new ClientEventEnvelope(provisional.eventId(), SESSION_ID, AssessmentStream.CLIENT,
                    seq, CLIENT_TS, "HEARTBEAT", 1, payload, payloadHash, prevHash, hash,
                    AssessmentEventSource.AGENT));
            prevHash = hash;
        }
        return new AssessmentBatch(UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, firstSeq,
                lastSeq, events, null, GENESIS_HASH, "2026-10-03T12:31:00.000Z", "fixture-key",
                GENESIS_HASH, "signature");
    }

    private AssessmentBatch batchOf(int eventCount, JsonNode payload) {
        return batchOf(eventCount, payload, "HEARTBEAT", AssessmentEventSource.AGENT);
    }

    private AssessmentBatch batchOf(int eventCount, JsonNode payload, String type,
            AssessmentEventSource source) {
        List<ClientEventEnvelope> events = new ArrayList<>();
        String prevHash = GENESIS_HASH;
        for (long seq = 1; seq <= eventCount; seq++) {
            String payloadHash = AssessmentEventHasher.payloadHash(payload);
            ClientEventEnvelope provisional = new ClientEventEnvelope(UUID.randomUUID(), SESSION_ID,
                    AssessmentStream.CLIENT, seq, CLIENT_TS, type, 1, payload, payloadHash,
                    prevHash, GENESIS_HASH, source);
            String hash = AssessmentEventHasher.eventHash(provisional);
            events.add(new ClientEventEnvelope(provisional.eventId(), SESSION_ID, AssessmentStream.CLIENT,
                    seq, CLIENT_TS, type, 1, payload, payloadHash, prevHash, hash, source));
            prevHash = hash;
        }
        return new AssessmentBatch(UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, 1, eventCount,
                events, null, GENESIS_HASH, "2026-10-03T12:31:00.000Z", "fixture-key",
                GENESIS_HASH, "signature");
    }

    private ObjectNode heartbeatPayload(int blobChars) {
        return MAPPER.createObjectNode()
                .put("intervalSec", 20)
                .put("bufferedEvents", 0)
                .put("blob", "a".repeat(blobChars));
    }

    @Test
    void acceptsVitestFailureEvidenceInsideTheSignedRunnerPayload() {
        var payload = MAPPER.createObjectNode();
        payload.put("runId", "run-node").put("kind", "TEST").put("toolchainAlias", "node")
                .put("imageDigest", "node@sha256:" + GENESIS_HASH).put("command", "npm test")
                .put("exitCode", 1).put("durationMs", 100).put("terminatedBy", "EXIT");
        payload.putObject("build").put("outcome", "TEST_FAILED").putArray("evidence").add("VITEST_FAILURE");
        var event = new ClientEventEnvelope(UUID.randomUUID(), SESSION_ID, AssessmentStream.CLIENT, 1, CLIENT_TS,
                "RUN_FINISHED", 1, payload, AssessmentEventHasher.payloadHash(payload), GENESIS_HASH,
                GENESIS_HASH, AssessmentEventSource.RUNNER);
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(event));
        assertEquals("VITEST_FAILURE", event.payload().path("build").path("evidence").get(0).asString());
    }

}
