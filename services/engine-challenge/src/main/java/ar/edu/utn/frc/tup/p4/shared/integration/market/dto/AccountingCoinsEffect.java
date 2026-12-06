package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

/**
 * Coin effect block returned inside Accounting's economic outcome snapshot.
 *
 * @param status block status (CONFIRMED, PENDING, UNKNOWN)
 * @param netAmount signed net coin amount attributable to the attempt
 */
public record AccountingCoinsEffect(
        String status,

        @JsonProperty("net_amount")
        BigDecimal netAmount) {
}
