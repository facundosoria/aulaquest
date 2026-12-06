package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import org.slf4j.Logger;
import org.slf4j.MDC;
import org.slf4j.event.Level;

import java.time.Duration;
import java.util.Objects;
import java.util.Map;
import java.util.UUID;

/**
 * Structured log line of the auction settlement (US #8397, Task #11469).
 *
 * <p>Every transition and failure is one line of {@code key=value} pairs,
 * also exposed in the MDC for appenders that index it: {@code auction_id},
 * {@code step}, {@code state}, {@code attempt}, {@code latency_ms} (time from
 * the step registration
 * to the transition being logged) and {@code correlation_id} (the
 * command event id the answer is matched with). Amounts, student ids, hold
 * ids and the free text of an Accounting error never reach the line: only
 * the error code does.</p>
 */
public final class AuctionSettlementLog {

    /** Value of a key that has nothing to report. */
    public static final String NONE = "none";

    /** Auction correlation key. */
    private static final String AUCTION_ID = "auction_id";
    /** Settlement step key. */
    private static final String STEP_KEY = "step";
    /** Persisted step state key. */
    private static final String STATE = "state";
    /** Attempt count key. */
    private static final String ATTEMPT = "attempt";
    /** Latency key. */
    private static final String LATENCY_MS = "latency_ms";
    /** Command identity key. */
    private static final String CORRELATION_ID = "correlation_id";
    /** Safe outcome key. */
    private static final String DETAIL = "detail";

    private AuctionSettlementLog() {
    }

    /**
     * Logs a transition or failure of one settlement step.
     * @param logger logger of the calling component
     * @param level level of the line
     * @param event stable event name, e.g. {@code settlement.step.failed}
     * @param step step the line is about, already updated by the transition
     * @param detail error code or outcome, or {@code null}
     */
    public static void step(Logger logger, Level level, String event, AuctionSettlementStepEntity step,
            String detail) {
        Duration latency = step.getCreatedAt() == null || step.getUpdatedAt() == null ? Duration.ZERO
                : Duration.between(step.getCreatedAt(), step.getUpdatedAt());
        String correlation = Objects.toString(step.getCommandEventId(), NONE);
        String auctionId = Objects.toString(step.getAuctionId(), NONE);
        String type = Objects.toString(step.getStepType(), NONE);
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            MDC.put(AUCTION_ID, auctionId);
            MDC.put(STEP_KEY, type);
            MDC.put(STATE, Objects.toString(step.getStatus(), NONE));
            MDC.put(ATTEMPT, String.valueOf(step.getAttempts()));
            MDC.put(LATENCY_MS, String.valueOf(latency.toMillis()));
            MDC.put(CORRELATION_ID, correlation);
            logger.atLevel(level).log("{} {}={} {}={} {}={} {}={} {}={} {}={}{}", event, AUCTION_ID, auctionId,
                    STEP_KEY, type, STATE, step.getStatus(), ATTEMPT, step.getAttempts(), LATENCY_MS, latency.toMillis(),
                    CORRELATION_ID, correlation, suffix(detail));
        } finally {
            restore(previous);
        }
    }

    /**
     * Logs a transition of the auction as a whole, with no step.
     * @param logger logger of the calling component
     * @param level level of the line
     * @param event stable event name
     * @param auctionId auction the line is about
     * @param detail error code or outcome, or {@code null}
     * @param latencyMs milliseconds the transition took or waited
     */
    public static void auction(Logger logger, Level level, String event, UUID auctionId, String detail,
            long latencyMs) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            MDC.put(AUCTION_ID, auctionId.toString());
            MDC.put(LATENCY_MS, String.valueOf(latencyMs));
            logger.atLevel(level).log("{} {}={} {}={}{}", event, AUCTION_ID, auctionId, LATENCY_MS, latencyMs,
                    suffix(detail));
        } finally {
            restore(previous);
        }
    }

    /**
     * Reduces a stored error to its code, dropping the free text after the
     * first colon, which may quote amounts or identities.
     * @param error stored error, e.g. {@code HOLD_EXPIRED: hold gone}
     * @return the code, or {@code none}
     */
    public static String code(String error) {
        if (error == null || error.isBlank()) {
            return NONE;
        }
        int colon = error.indexOf(':');
        String candidate = (colon < 0 ? error : error.substring(0, colon)).trim();
        return candidate.matches("[A-Z][A-Z0-9_]*") ? candidate : NONE;
    }

    private static void restore(Map<String, String> previous) {
        if (previous == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(previous);
        }
    }

    private static String suffix(String detail) {
        return detail == null ? "" : " " + DETAIL + "=" + detail;
    }
}
