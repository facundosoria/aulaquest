package ar.edu.utn.frc.tup.p4.dtos.sales;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Sales of one offer inside the platform sales summary. Offers belong to one
 * course, so the course travels with it (issue #272).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Units sold and coins spent on one of the best-selling offers of the platform")
public class PlatformOfferSalesDto {

    /**
     * Course cohort the offer belongs to.
     */
    @Schema(description = "Course cohort identifier of the offer", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Offer identifier.
     */
    @Schema(description = "Offer identifier", example = "7")
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Name the professor gave the offer, or its item type when unnamed.
     */
    @Schema(description = "Offer name, or its item type when it has no custom name", example = "Escudo",
            nullable = true)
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
