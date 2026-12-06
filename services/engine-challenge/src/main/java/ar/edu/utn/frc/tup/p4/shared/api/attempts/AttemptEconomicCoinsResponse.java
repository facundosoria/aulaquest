package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.EconomicBlockStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * Coin effect block of an attempt's economic breakdown.
 *
 * @param status block confirmation status (CONFIRMED, PENDING, UNKNOWN)
 * @param netAmount signed net coin amount attributable to the attempt; null unless CONFIRMED
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Coin effect block of the attempt economic breakdown")
public record AttemptEconomicCoinsResponse(
        @Schema(description = "Block confirmation status")
        EconomicBlockStatus status,

        @Schema(description = "Signed net coin amount attributable to the attempt; null unless CONFIRMED")
        @JsonProperty("net_amount")
        BigDecimal netAmount) {

    /**
     * Builds a pending coins block with null amount.
     *
     * @return pending coins block
     */
    public static AttemptEconomicCoinsResponse pending() {
        return new AttemptEconomicCoinsResponse(EconomicBlockStatus.PENDING, null);
    }

    /**
     * Builds an unknown coins block with null amount.
     *
     * @return unknown coins block
     */
    public static AttemptEconomicCoinsResponse unknown() {
        return new AttemptEconomicCoinsResponse(EconomicBlockStatus.UNKNOWN, null);
    }
}
