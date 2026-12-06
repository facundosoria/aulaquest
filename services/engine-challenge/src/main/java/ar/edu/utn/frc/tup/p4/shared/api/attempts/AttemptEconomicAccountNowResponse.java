package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Current student account state observed by Accounting at query time.
 *
 * @param observedAt timestamp when Accounting observed the account state
 * @param currentLives current available lives
 * @param reservedLives currently reserved lives
 * @param maxLives maximum lives configured for the account; may be null
 * @param totalBalance current total coin balance
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Current student account state observed by Accounting")
public record AttemptEconomicAccountNowResponse(
        @Schema(description = "Timestamp when Accounting observed the account state")
        @JsonProperty("observed_at")
        Instant observedAt,

        @Schema(description = "Current available lives")
        @JsonProperty("current_lives")
        Integer currentLives,

        @Schema(description = "Currently reserved lives")
        @JsonProperty("reserved_lives")
        Integer reservedLives,

        @Schema(description = "Maximum lives configured for the account; may be null")
        @JsonProperty("max_lives")
        Integer maxLives,

        @Schema(description = "Current total coin balance")
        @JsonProperty("total_balance")
        BigDecimal totalBalance) {
}
