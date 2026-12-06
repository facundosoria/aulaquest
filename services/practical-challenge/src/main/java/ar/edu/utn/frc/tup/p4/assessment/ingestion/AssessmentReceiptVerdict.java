package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A range-level verdict included in a CON-203 receipt.
 *
 * @param code verdict code
 * @param fromSeq first sequence in the verdict range
 * @param toSeq last sequence in the verdict range
 */
public record AssessmentReceiptVerdict(String code,
        @JsonProperty("from_seq") long fromSeq,
        @JsonProperty("to_seq") long toSeq) {
}
