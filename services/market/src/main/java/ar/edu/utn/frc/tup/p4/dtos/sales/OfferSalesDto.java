package ar.edu.utn.frc.tup.p4.dtos.sales;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Sales of one offer inside a course sales summary.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Units sold and coins spent on one offer of the course")
public class OfferSalesDto {

    /**
     * Offer identifier.
     */
    @Schema(description = "Offer identifier", example = "7")
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Name the professor gave the offer, or its item type when unnamed.
     */
    @Schema(description = "Offer name, or its item type when it has no custom name", example = "Escudo")
    @JsonProperty("offer_name")
    private String offerName;

    /**
     * Confirmed purchases of the offer; each one buys one unit.
     */
    @Schema(description = "Units sold, one per confirmed purchase", example = "12")
    @JsonProperty("units_sold")
    private long unitsSold;

    /**
     * Coins spent on the confirmed purchases of the offer.
     */
    @Schema(description = "Coins spent on the offer", example = "600.00")
    @JsonProperty("coins_spent")
    private BigDecimal coinsSpent;
}
