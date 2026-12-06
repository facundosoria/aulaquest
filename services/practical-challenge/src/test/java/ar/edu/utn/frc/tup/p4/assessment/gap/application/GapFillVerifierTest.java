package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.StoredLink;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies hash-continuity checks for late events offered for a sequence gap (ING-006, CON-002).
 */
class GapFillVerifierTest {

    private static final String GENESIS_HASH = "0".repeat(64);

    @Test
    void returnsRecoveredWhenFillIsCompleteAndAnchored() {
        SeqRange range = new SeqRange(2, 4);
        String hashBefore = "aa".repeat(32);
        ClientEventEnvelope first = event(2, hashBefore);
        ClientEventEnvelope second = event(3, first.hash());
        ClientEventEnvelope third = event(4, second.hash());
        List<ClientEventEnvelope> fill = List.of(first, second, third);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, hashBefore, third.hash());

        assertEquals(ReconciliationOutcome.RECOVERED, outcome);
    }

    @Test
    void returnsPartialWhenFillCoversOnlyPartOfTheRange() {
        SeqRange range = new SeqRange(2, 5);
        ClientEventEnvelope first = event(2, GENESIS_HASH);
        ClientEventEnvelope second = event(3, first.hash());
        List<ClientEventEnvelope> partialFill = List.of(first, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, partialFill, GENESIS_HASH, null);

        assertEquals(ReconciliationOutcome.PARTIAL, outcome);
    }

    @Test
    void returnsPartialWhenHashBeforeIsNull() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope first = event(1, GENESIS_HASH);
        ClientEventEnvelope second = event(2, first.hash());
        List<ClientEventEnvelope> fill = List.of(first, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, null, null);

        assertEquals(ReconciliationOutcome.PARTIAL, outcome);
    }

    @Test
    void returnsPartialWhenPrevHashAfterIsNull() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope first = event(1, GENESIS_HASH);
        ClientEventEnvelope second = event(2, first.hash());
        List<ClientEventEnvelope> fill = List.of(first, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, GENESIS_HASH, null);

        assertEquals(ReconciliationOutcome.PARTIAL, outcome);
    }

    @Test
    void returnsRejectedAlteredWhenEventHashDoesNotMatchPayload() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope tampered = eventWithBrokenHash(1, GENESIS_HASH);
        ClientEventEnvelope second = event(2, tampered.hash());
        List<ClientEventEnvelope> fill = List.of(tampered, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, GENESIS_HASH, null);

        assertEquals(ReconciliationOutcome.REJECTED_ALTERED, outcome);
    }

    @Test
    void returnsRejectedAlteredWhenPrevHashDoesNotLinkToPreviousEvent() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope first = event(1, GENESIS_HASH);
        ClientEventEnvelope broken = event(2, "cc".repeat(32));
        List<ClientEventEnvelope> fill = List.of(first, broken);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, GENESIS_HASH, null);

        assertEquals(ReconciliationOutcome.REJECTED_ALTERED, outcome);
    }

    @Test
    void returnsRejectedAlteredWhenHashBeforeDoesNotMatchFirstEventPrevHash() {
        SeqRange range = new SeqRange(2, 3);
        ClientEventEnvelope first = event(2, GENESIS_HASH);
        ClientEventEnvelope second = event(3, first.hash());
        List<ClientEventEnvelope> fill = List.of(first, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, "dd".repeat(32), null);

        assertEquals(ReconciliationOutcome.REJECTED_ALTERED, outcome);
    }

    @Test
    void returnsRejectedAlteredWhenPrevHashAfterDoesNotMatchLastEventHash() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope first = event(1, GENESIS_HASH);
        ClientEventEnvelope second = event(2, first.hash());
        List<ClientEventEnvelope> fill = List.of(first, second);

        ReconciliationOutcome outcome = GapFillVerifier.verify(range, fill, GENESIS_HASH, "ee".repeat(32));

        assertEquals(ReconciliationOutcome.REJECTED_ALTERED, outcome);
    }

    @Test
    void returnsPartialWhenStoredLinksAreEmpty() {
        SeqRange range = new SeqRange(1, 3);

        ReconciliationOutcome outcome = GapFillVerifier.verifyStored(range, List.of(), GENESIS_HASH, null,
                false);

        assertEquals(ReconciliationOutcome.PARTIAL, outcome);
    }

    @Test
    void returnsRecoveredWhenStoredLinksCoverFullRangeAndAreAnchored() {
        SeqRange range = new SeqRange(2, 4);
        String hashBefore = "aa".repeat(32);
        ClientEventEnvelope first = event(2, hashBefore);
        ClientEventEnvelope second = event(3, first.hash());
        ClientEventEnvelope third = event(4, second.hash());
        List<StoredLink> stored = List.of(
                new StoredLink(2, hashBefore, first.hash()),
                new StoredLink(3, first.hash(), second.hash()),
                new StoredLink(4, second.hash(), third.hash()));

        ReconciliationOutcome outcome = GapFillVerifier.verifyStored(range, stored, hashBefore, third.hash(),
                false);

        assertEquals(ReconciliationOutcome.RECOVERED, outcome);
    }

    @Test
    void returnsRejectedAlteredWhenStoredLinksHaveBrokenChain() {
        SeqRange range = new SeqRange(1, 3);
        List<StoredLink> stored = List.of(
                new StoredLink(1, GENESIS_HASH, "aa".repeat(32)),
                new StoredLink(2, "bb".repeat(32), "cc".repeat(32)));

        ReconciliationOutcome outcome = GapFillVerifier.verifyStored(range, stored, GENESIS_HASH, null,
                false);

        assertEquals(ReconciliationOutcome.REJECTED_ALTERED, outcome);
    }

    @Test
    void returnsPartialWhenEarlierBatchWasAltered() {
        SeqRange range = new SeqRange(1, 2);
        ClientEventEnvelope first = event(1, GENESIS_HASH);
        ClientEventEnvelope second = event(2, first.hash());
        List<StoredLink> stored = List.of(
                new StoredLink(1, GENESIS_HASH, first.hash()),
                new StoredLink(2, first.hash(), second.hash()));

        ReconciliationOutcome outcome = GapFillVerifier.verifyStored(range, stored, GENESIS_HASH,
                second.hash(), true);

        assertEquals(ReconciliationOutcome.PARTIAL, outcome);
    }

    private ClientEventEnvelope event(long seq, String prevHash) {
        ObjectNode payload = payloadForSeq(seq);
        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        String clientTs = tsForSeq(seq);
        UUID sessionId = UUID.randomUUID();
        ClientEventEnvelope temp = new ClientEventEnvelope(UUID.randomUUID(), sessionId,
                AssessmentStream.CLIENT, seq, clientTs, "FILE_CHANGED", 1, payload, payloadHash, prevHash,
                GENESIS_HASH, AssessmentEventSource.AGENT);
        String hash = AssessmentEventHasher.eventHash(temp);
        return new ClientEventEnvelope(UUID.randomUUID(), sessionId, AssessmentStream.CLIENT, seq,
                clientTs, "FILE_CHANGED", 1, payload, payloadHash, prevHash, hash,
                AssessmentEventSource.AGENT);
    }

    private ClientEventEnvelope eventWithBrokenHash(long seq, String prevHash) {
        ObjectNode payload = payloadForSeq(seq);
        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        String clientTs = tsForSeq(seq);
        return new ClientEventEnvelope(UUID.randomUUID(), UUID.randomUUID(), AssessmentStream.CLIENT, seq,
                clientTs, "FILE_CHANGED", 1, payload, payloadHash, prevHash, "ff".repeat(32),
                AssessmentEventSource.AGENT);
    }

    private ObjectNode payloadForSeq(long seq) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("action", "edit");
        payload.put("path", "/file" + seq + ".txt");
        return payload;
    }

    private String tsForSeq(long seq) {
        return "2026-10-03T12:31:0" + seq + ".000Z";
    }
}
