package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AssessmentReceiptHashTest {

    @Test
    void hashesTheExactMillisecondWireTimestamp() {
        String serverTs = AssessmentBatchReceiptResponse.formatServerTimestamp(
                Instant.parse("2026-03-01T12:00:00Z"));

        assertEquals("2026-03-01T12:00:00.000Z", serverTs);
        assertEquals("64cee6c64cf0b711f5d2fdc99c90e493b2673563438b515146f1caa358c966e3",
                AssessmentReceiptHash.calculate("0".repeat(64), "1".repeat(64), serverTs));
    }

    @Test
    void hashesFractionalMillisecondsWithoutChangingTheirWireValue() {
        String serverTs = AssessmentBatchReceiptResponse.formatServerTimestamp(
                Instant.parse("2026-03-01T12:00:00.120Z"));

        assertEquals("2026-03-01T12:00:00.120Z", serverTs);
        assertEquals("4112178ca52e6bb1da7bfe2d0f08bd15fd225cabef7eb560e84c548a58b77f67",
                AssessmentReceiptHash.calculate("0".repeat(64), "1".repeat(64), serverTs));
    }
}
