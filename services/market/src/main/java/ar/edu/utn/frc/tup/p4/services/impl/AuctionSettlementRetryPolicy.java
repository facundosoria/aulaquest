package ar.edu.utn.frc.tup.p4.services.impl;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * Retry policy of the auction settlement steps (US #8397, Task #8419;
 * decision D3), the same shape as the collective goals one: a step that gets no
 * answer for {@code market.auctions.settlement.retry-after} (default 5 minutes),
 * or that failed by a transient cause, is sent again up to
 * {@code market.auctions.settlement.max-attempts} commands in total (default 3).
 *
 * <p>Only a technical failure is transient. A definitive rejection (an expired
 * or unknown hold, a failed item credit, an undeliverable prize) is never
 * retried: the same command would fail the same way.</p>
 */
@Component
public class AuctionSettlementRetryPolicy {

    /**
     * Error codes worth another attempt: the answers that carry no reason (the
     * defaults recorded when Accounting rejects without one) and the technical
     * ones. Everything else is a definitive rejection.
     */
    private static final Set<String> TRANSIENT_CODES = Set.of("HOLD_CONFIRM_REJECTED", "HOLD_RELEASE_REJECTED",
            "SERVICE_UNAVAILABLE", "TEMPORARILY_UNAVAILABLE", "TIMEOUT", "INTERNAL_ERROR");

    /** Smallest valid total attempt budget. */
    private static final int MIN_ATTEMPTS = 1;

    /** Separator between the code and the detail of a recorded error. */
    private static final String DETAIL_SEPARATOR = ":";

    /** Time to wait for an answer before sending the command again. */
    @Getter
    private final Duration retryAfter;

    /** Maximum number of commands sent for one step, the first one included. */
    @Getter
    private final int maxAttempts;

    /**
     * Creates the policy.
     * @param configuredRetryAfter time to wait for an answer before a new attempt
     * @param configuredMaxAttempts maximum number of commands per step
     * @throws IllegalStateException when the wait or the budget is not positive
     */
    public AuctionSettlementRetryPolicy(
            @Value("${market.auctions.settlement.retry-after:PT5M}") Duration configuredRetryAfter,
            @Value("${market.auctions.settlement.max-attempts:3}") int configuredMaxAttempts) {
        if (configuredRetryAfter == null || configuredRetryAfter.isZero() || configuredRetryAfter.isNegative()) {
            throw new IllegalStateException("market.auctions.settlement.retry-after must be positive, got "
                    + configuredRetryAfter);
        }
        if (configuredMaxAttempts < MIN_ATTEMPTS) {
            throw new IllegalStateException("market.auctions.settlement.max-attempts must be at least 1, got "
                    + configuredMaxAttempts);
        }
        this.retryAfter = configuredRetryAfter;
        this.maxAttempts = configuredMaxAttempts;
    }

    /**
     * When a command sent at a moment is due again without an answer.
     * @param sentAt moment the command is sent
     * @return the next attempt moment
     */
    public LocalDateTime nextAttemptAt(LocalDateTime sentAt) {
        return sentAt.plus(retryAfter);
    }

    /**
     * Tells whether a recorded error is worth another attempt.
     * @param error code, optionally followed by {@code ": detail"}; nullable
     * @return {@code true} only for a transient cause
     */
    public boolean isTransient(String error) {
        if (error == null || error.isBlank()) {
            return false;
        }
        int separator = error.indexOf(DETAIL_SEPARATOR);
        String code = separator < 0 ? error : error.substring(0, separator);
        return TRANSIENT_CODES.contains(code.trim());
    }
}
