package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies batch digest and Ed25519 signature verification before ingestion (CON-202, CON-204).
 */
class AssessmentBatchVerifierTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String BATCH_FIXTURE = "/assessment-contract/assessment-batch-v1.json";
    private static final String EVENT_FIXTURE = "/assessment-contract/client-event-v1.json";
    private static final String GENESIS_HASH = "0".repeat(64);

    @Test
    void returnsMalformedWhenBatchIsNull() {
        DeviceKeyFixture key = new DeviceKeyFixture();

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(null, key.spkiPublicKeyBase64());

        assertEquals(BatchVerificationVerdict.MALFORMED, verdict);
    }

    @Test
    void returnsValidForACorrectlySignedBatch() throws IOException {
        Fixture fixture = readBatchFixture();

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(
                fixture.batch(), fixture.publicKey());

        assertEquals(BatchVerificationVerdict.VALID, verdict);
    }

    @Test
    void returnsBatchHashInvalidWhenDigestWasAltered() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentBatch altered = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(),
                fixture.batch().events(), fixture.batch().treeHash(), fixture.batch().prevReceiptHash(),
                fixture.batch().clientSentAt(), fixture.batch().keyId(), GENESIS_HASH, fixture.batch().signature());

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(altered, fixture.publicKey());

        assertEquals(BatchVerificationVerdict.BATCH_HASH_INVALID, verdict);
    }

    @Test
    void returnsSignatureInvalidWhenSignatureWasAltered() throws IOException {
        Fixture fixture = readBatchFixture();
        String alteredSignature = fixture.batch().signature().substring(0,
                fixture.batch().signature().length() - 4) + "AAAA";
        AssessmentBatch altered = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(),
                fixture.batch().events(), fixture.batch().treeHash(), fixture.batch().prevReceiptHash(),
                fixture.batch().clientSentAt(), fixture.batch().keyId(), fixture.batch().batchHash(),
                alteredSignature);

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(altered, fixture.publicKey());

        assertEquals(BatchVerificationVerdict.SIGNATURE_INVALID, verdict);
    }

    @Test
    void returnsMalformedWhenClientTimestampIsNotIso8601() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentBatch malformed = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(),
                fixture.batch().events(), fixture.batch().treeHash(), fixture.batch().prevReceiptHash(),
                "not-a-timestamp", fixture.batch().keyId(), fixture.batch().batchHash(),
                fixture.batch().signature());

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(malformed, fixture.publicKey());

        assertEquals(BatchVerificationVerdict.MALFORMED, verdict);
    }

    @Test
    void returnsBatchTooLargeWhenEventCountExceedsLimit() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentLimits smallLimits = new AssessmentLimits(1, 1_000_000L);
        List<ClientEventEnvelope> manyEvents = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            manyEvents.add(fixture.batch().events().get(0));
        }
        AssessmentBatch bigBatch = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(), manyEvents,
                fixture.batch().treeHash(), fixture.batch().prevReceiptHash(), fixture.batch().clientSentAt(),
                fixture.batch().keyId(), fixture.batch().batchHash(), fixture.batch().signature());

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(bigBatch, fixture.publicKey(),
                smallLimits);

        assertEquals(BatchVerificationVerdict.BATCH_TOO_LARGE, verdict);
    }

    @Test
    void returnsBatchTooLargeWhenPayloadBytesExceedLimit() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentLimits tinyLimits = new AssessmentLimits(500, 10L);

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(fixture.batch(), fixture.publicKey(),
                tinyLimits);

        assertEquals(BatchVerificationVerdict.BATCH_TOO_LARGE, verdict);
    }

    @Test
    void returnsMalformedWhenBatchHashIsNotLowercaseSha256() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentBatch badHash = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(),
                fixture.batch().events(), fixture.batch().treeHash(), fixture.batch().prevReceiptHash(),
                fixture.batch().clientSentAt(), fixture.batch().keyId(), "INVALID-NOT-HEX",
                fixture.batch().signature());

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(badHash, fixture.publicKey());

        assertEquals(BatchVerificationVerdict.BATCH_HASH_INVALID, verdict);
    }

    @Test
    void returnsBatchHashInvalidWhenBatchHashIsMissing() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentBatch noHash = new AssessmentBatch(fixture.batch().batchId(), fixture.batch().sessionId(),
                fixture.batch().stream(), fixture.batch().firstSeq(), fixture.batch().lastSeq(),
                fixture.batch().events(), fixture.batch().treeHash(), fixture.batch().prevReceiptHash(),
                fixture.batch().clientSentAt(), fixture.batch().keyId(), null, fixture.batch().signature());

        assertEquals(BatchVerificationVerdict.BATCH_HASH_INVALID,
                AssessmentBatchVerifier.verify(noHash, fixture.publicKey()));
    }

    @Test
    void acceptsCustomLimitsForBatchVerification() throws IOException {
        Fixture fixture = readBatchFixture();
        AssessmentLimits generousLimits = new AssessmentLimits(1000, 10_000_000L);

        BatchVerificationVerdict verdict = AssessmentBatchVerifier.verify(fixture.batch(), fixture.publicKey(),
                generousLimits);

        assertEquals(BatchVerificationVerdict.VALID, verdict);
    }

    private Fixture readBatchFixture() throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(BATCH_FIXTURE)) {
            if (stream == null) {
                throw new IllegalStateException("Assessment batch fixture is missing: " + BATCH_FIXTURE);
            }
            JsonNode fixture = MAPPER.readTree(stream);
            JsonNode batchData = fixture.get("batch");
            JsonNode expected = fixture.get("expected");
            ClientEventEnvelope event = eventFromFixture();
            AssessmentBatch batch = new AssessmentBatch(UUID.fromString(batchData.get("batchId").asString()),
                    UUID.fromString(batchData.get("sessionId").asString()), AssessmentStream.CLIENT,
                    1, 1, List.of(event), null, batchData.get("prevReceiptHash").asString(),
                    "2026-10-03T12:31:00.000Z", "fixture-key",
                    expected.get("batchHash").asString(), expected.get("signatureBase64").asString());
            return new Fixture(batch, expected.get("publicKeySpkiBase64").asString());
        }
    }

    private ClientEventEnvelope eventFromFixture() throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(EVENT_FIXTURE)) {
            if (stream == null) {
                throw new IllegalStateException("Client event fixture is missing: " + EVENT_FIXTURE);
            }
            JsonNode fixture = MAPPER.readTree(stream);
            JsonNode input = fixture.get("input");
            JsonNode expected = fixture.get("expected");
            return new ClientEventEnvelope(UUID.fromString(input.get("eventId").asString()),
                    UUID.fromString(input.get("sessionId").asString()), AssessmentStream.CLIENT,
                    input.get("seq").longValue(), input.get("clientTs").asString(), input.get("type").asString(),
                    input.get("typeVersion").intValue(), input.get("payload"),
                    expected.get("payloadHash").asString(), expected.get("prevHash").asString(),
                    expected.get("eventHash").asString(), AssessmentEventSource.valueOf(input.get("source").asString()));
        }
    }

    private record Fixture(AssessmentBatch batch, String publicKey) {
    }
}
