package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Tema 05 summary of the latest correction of an attempt (#316).
 * @param correctionId correction the summary was built from
 * @param summaryItems up to three items, already ordered by Tema 05
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PracticalCorrectionSummaryResponse(
        @JsonProperty("correction_id")
        String correctionId,
        @JsonProperty("summary_items")
        List<PracticalFeedbackItemResponse> summaryItems) {
}
