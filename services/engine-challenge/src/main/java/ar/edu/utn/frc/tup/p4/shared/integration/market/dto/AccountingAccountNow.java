package ar.edu.utn.frc.tup.p4.shared.integration.market.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Current student account state returned inside Accounting's economic outcome snapshot.
 *
 * @param observedAt timestamp when Accounting observed the current account state
 * @param currentLives current available lives
 * @param reservedLives currently reserved lives
 * @param maxLives maximum lives configured for the account, may be null
 * @param totalBalance current total coin balance
 */
@SuppressWarnings("PMD.CommentSize")
public record AccountingAccountNow(
        @JsonProperty("observed_at")
        Instant observedAt,

        @JsonProperty("current_lives")
        Integer currentLives,

        @JsonProperty("reserved_lives")
        Integer reservedLives,

        @JsonProperty("max_lives")
        Integer maxLives,

        @JsonProperty("total_balance")
        BigDecimal totalBalance) {
}
