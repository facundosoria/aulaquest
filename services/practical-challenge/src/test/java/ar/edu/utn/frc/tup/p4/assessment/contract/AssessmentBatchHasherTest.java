package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Batch hash and Ed25519 vectors shared with the desktop Node implementation. */
class AssessmentBatchHasherTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String EVENT_FIXTURE = "/assessment-contract/client-event-v1.json";
    private static final String BATCH_FIXTURE = "/assessment-contract/assessment-batch-v1.json";
    private static final String GENESIS_HASH = "0".repeat(64);

    @Test
    void computesCanonicalBatchHashAndVerifiesEd25519OverTheRawDigest() throws IOException {
        JsonNode fixture = readFixture(BATCH_FIXTURE);
        JsonNode batchData = fixture.get("batch");
        JsonNode expected = fixture.get("expected");
        ClientEventEnvelope event = eventFromFixture();
        AssessmentBatch batch = batch(batchData, expected, event);

        String batchHash = AssessmentBatchHasher.computeBatchHash(batch);
        ObjectNode hashInput = MAPPER.createObjectNode();
        hashInput.put("sessionId", batch.sessionId().toString());
        hashInput.put("batchId", batch.batchId().toString());
        hashInput.putArray("eventHashes").add(event.hash());
        hashInput.put("prevReceiptHash", batch.prevReceiptHash());

        assertEquals(expected.get("canonicalBatchHashInput").asString(), canonical(hashInput));
        assertEquals(expected.get("batchHash").asString(), batchHash);
        assertEquals(expected.get("signatureInputHex").asString(), batchHash);
        assertEquals(expected.get("signatureBytesHex").asString(),
                java.util.HexFormat.of().formatHex(java.util.Base64.getDecoder().decode(batch.signature())));
        assertTrue(Ed25519BatchSignatures.verify(
                expected.get("publicKeySpkiBase64").asString(), batchHash, batch.signature()));
        assertEquals(BatchVerificationVerdict.VALID, AssessmentBatchVerifier.verify(
                batch, expected.get("publicKeySpkiBase64").asString()));
    }

    @Test
    void rejectsChangedDigestSignatureKeyAndNonCanonicalBase64() throws IOException {
        JsonNode expected = readFixture(BATCH_FIXTURE).get("expected");
        String publicKey = expected.get("publicKeySpkiBase64").asString();
        String batchHash = expected.get("batchHash").asString();
        String signature = expected.get("signatureBase64").asString();

        assertFalse(Ed25519BatchSignatures.verify(publicKey, GENESIS_HASH, signature));
        assertFalse(Ed25519BatchSignatures.verify(publicKey, batchHash, signature.substring(0, signature.length() - 1) + "A"));
        assertFalse(Ed25519BatchSignatures.verify("not-base64", batchHash, signature));
        assertFalse(Ed25519BatchSignatures.verify(publicKey, null, signature));
        assertFalse(Ed25519BatchSignatures.verify(publicKey, batchHash, signature.replace("=", "")));
    }

    @Test
    void distinguishesBatchHashAndSignatureFailures() throws IOException {
        JsonNode fixture = readFixture(BATCH_FIXTURE);
        JsonNode expected = fixture.get("expected");
        AssessmentBatch valid = batch(fixture.get("batch"), expected, eventFromFixture());
        AssessmentBatch alteredDigest = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), valid.treeHash(), valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), GENESIS_HASH, valid.signature());
        AssessmentBatch alteredSignature = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), valid.treeHash(), valid.prevReceiptHash(),
                valid.clientSentAt(), valid.keyId(), valid.batchHash(), valid.signature().substring(0,
                        valid.signature().length() - 4) + "AAAA");
        String publicKey = expected.get("publicKeySpkiBase64").asString();

        assertEquals(BatchVerificationVerdict.BATCH_HASH_INVALID,
                AssessmentBatchVerifier.verify(alteredDigest, publicKey));
        assertEquals(BatchVerificationVerdict.SIGNATURE_INVALID,
                AssessmentBatchVerifier.verify(alteredSignature, publicKey));

        AssessmentBatch malformedTimestamp = new AssessmentBatch(valid.batchId(), valid.sessionId(), valid.stream(),
                valid.firstSeq(), valid.lastSeq(), valid.events(), valid.treeHash(), valid.prevReceiptHash(),
                "not-a-timestamp", valid.keyId(), valid.batchHash(), valid.signature());
        assertEquals(BatchVerificationVerdict.MALFORMED,
                AssessmentBatchVerifier.verify(malformedTimestamp, publicKey));
    }

    @Test
    void treeHashIsPartOfTheBatchHashOnlyWhenPresent() throws IOException {
        JsonNode fixture = readFixture(BATCH_FIXTURE);
        AssessmentBatch withoutTree = batch(
                fixture.get("batch"), fixture.get("expected"), eventFromFixture());
        AssessmentBatch withTree = new AssessmentBatch(withoutTree.batchId(), withoutTree.sessionId(),
                withoutTree.stream(), withoutTree.firstSeq(), withoutTree.lastSeq(), withoutTree.events(),
                "1".repeat(64), withoutTree.prevReceiptHash(), withoutTree.clientSentAt(), withoutTree.keyId(),
                withoutTree.batchHash(), withoutTree.signature());

        assertNotEquals(AssessmentBatchHasher.computeBatchHash(withoutTree),
                AssessmentBatchHasher.computeBatchHash(withTree));
    }

    @Test
    void rejectsDiscontinuousOrTamperedEventsBeforeComputingTheBatchHash() throws IOException {
        JsonNode fixture = readFixture(BATCH_FIXTURE);
        AssessmentBatch batch = batch(fixture.get("batch"), fixture.get("expected"), eventFromFixture());
        ClientEventEnvelope changed = new ClientEventEnvelope(batch.events().get(0).eventId(),
                batch.sessionId(), AssessmentStream.CLIENT, 1, batch.events().get(0).clientTs(),
                batch.events().get(0).type(), batch.events().get(0).typeVersion(),
                MAPPER.createObjectNode().put("different", true), batch.events().get(0).payloadHash(),
                batch.events().get(0).prevHash(), batch.events().get(0).hash(), AssessmentEventSource.AGENT);
        AssessmentBatch tampered = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                batch.firstSeq(), batch.lastSeq(), List.of(changed), batch.treeHash(), batch.prevReceiptHash(),
                batch.clientSentAt(), batch.keyId(), batch.batchHash(), batch.signature());

        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchHasher.computeBatchHash(tampered));
        AssessmentBatch badRange = new AssessmentBatch(batch.batchId(), batch.sessionId(), batch.stream(),
                2, batch.lastSeq(), batch.events(), batch.treeHash(), batch.prevReceiptHash(), batch.clientSentAt(),
                batch.keyId(), batch.batchHash(), batch.signature());
        assertThrows(IllegalArgumentException.class, () -> AssessmentBatchHasher.computeBatchHash(badRange));
    }

    private AssessmentBatch batch(JsonNode batchData, JsonNode expected, ClientEventEnvelope event) {
        return new AssessmentBatch(UUID.fromString(batchData.get("batchId").asString()),
                UUID.fromString(batchData.get("sessionId").asString()), AssessmentStream.CLIENT,
                1, 1, List.of(event), null, batchData.get("prevReceiptHash").asString(),
                "2026-10-03T12:31:00.000Z", "fixture-key",
                expected.get("batchHash").asString(), expected.get("signatureBase64").asString());
    }

    private ClientEventEnvelope eventFromFixture() throws IOException {
        JsonNode fixture = readFixture(EVENT_FIXTURE);
        JsonNode input = fixture.get("input");
        JsonNode expected = fixture.get("expected");
        return new ClientEventEnvelope(UUID.fromString(input.get("eventId").asString()),
                UUID.fromString(input.get("sessionId").asString()), AssessmentStream.CLIENT,
                input.get("seq").longValue(), input.get("clientTs").asString(), input.get("type").asString(),
                input.get("typeVersion").intValue(), input.get("payload"),
                expected.get("payloadHash").asString(), expected.get("prevHash").asString(),
                expected.get("eventHash").asString(), AssessmentEventSource.valueOf(input.get("source").asString()));
    }

    private String canonical(JsonNode value) {
        return new String(JcsCanonicalizer.canonicalize(value), java.nio.charset.StandardCharsets.UTF_8);
    }

    private JsonNode readFixture(String resource) throws IOException {
        try (InputStream fixtureStream = getClass().getResourceAsStream(resource)) {
            if (fixtureStream == null) {
                throw new IllegalStateException("Assessment contract fixture is missing: " + resource);
            }
            return MAPPER.readTree(fixtureStream);
        }
    }
}
