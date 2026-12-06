package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

/**
 * CSAT portion of {@code SURVEY_SUMMARY_CLOSED} payload.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class SurveySummaryCsatPayload {

    /** Distribution of 1 to 5 star ratings. */
    @JsonProperty("distribution")
    private Map<String, Integer> distribution;

    /** Total count of explicit abstentions. */
    @JsonProperty("abstentions")
    private Integer abstentions;
}
