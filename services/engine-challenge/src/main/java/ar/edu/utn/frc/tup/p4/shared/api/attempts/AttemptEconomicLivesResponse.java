package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Life effect block of an attempt's economic breakdown.
 *
 * @param status block confirmation status (CONFIRMED, PENDING, UNKNOWN)
 * @param netLifeDelta signed net life delta attributable to the attempt; null unless CONFIRMED
 * @param lifeReason reason for the net life delta; null unless CONFIRMED
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Life effect block of the attempt economic breakdown")
public record AttemptEconomicLivesResponse(
        @Schema(description = "Block confirmation status")
        EconomicBlockStatus status,

        @Schema(description = "Signed net life delta attributable to the attempt; null unless CONFIRMED")
        @JsonProperty("net_life_delta")
        Integer netLifeDelta,

        @Schema(description = "Reason for the net life delta; null unless CONFIRMED")
        @JsonProperty("life_reason")
        String lifeReason) {

    /**
     * Builds a pending lives block with null values.
     *
     * @return pending lives block
     */
    public static AttemptEconomicLivesResponse pending() {
        return new AttemptEconomicLivesResponse(EconomicBlockStatus.PENDING, null, null);
    }

    /**
     * Builds an unknown lives block with null values.
     *
     * @return unknown lives block
     */
    public static AttemptEconomicLivesResponse unknown() {
        return new AttemptEconomicLivesResponse(EconomicBlockStatus.UNKNOWN, null, null);
    }
}
