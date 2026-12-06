package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Metrics of the expired auction closing (Task-8417), exported through the
 * application registry and so through the existing Prometheus endpoint. The
 * outcome is the only tag: no auction, course or student identity, amount or
 * blind bid ever reaches a meter. Every series is registered at zero, so it
 * exists before the first closing.
 */
@Component
public class AuctionClosureMetrics {

    /** Counter of the auctions the closing sweep processed, by outcome. */
    public static final String PROCESSED_METRIC = "market.auctions.closure.processed";
    /** Timer of the lag from {@code ends_at} to the closing, by closing outcome. */
    public static final String LAG_METRIC = "market.auctions.closure.lag";
    /** Name of the single tag of both meters. */
    public static final String OUTCOME_TAG = "outcome";

    /** Bounded outcome of one processed auction, the tag value of the meters. */
    public enum Result {
        /** Closed as {@code MARKED_DESERTED}. */
        DESERTED,
        /** Closed into {@code EVALUATING_WINNER}. */
        EVALUATING_WINNER,
        /** No longer the expired open auction the sweep read. */
        SKIPPED,
        /** Lost the optimistic lock to a concurrent closing or cancellation. */
        CONFLICT,
        /** Failed unexpectedly; retried on the next tick. */
        FAILED
    }

    /** One counter series per result. */
    private final Map<Result, Counter> processed = new EnumMap<>(Result.class);
    /** One lag series per result that closes the auction. */
    private final Map<Result, Timer> lags = new EnumMap<>(Result.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    public AuctionClosureMetrics(MeterRegistry registry) {
        for (Result result : Result.values()) {
            processed.put(result, Counter.builder(PROCESSED_METRIC)
                    .description("Expired auctions processed by the closing job")
                    .tag(OUTCOME_TAG, result.name()).register(registry));
        }
        for (Result result : new Result[] {Result.DESERTED, Result.EVALUATING_WINNER}) {
            lags.put(result, Timer.builder(LAG_METRIC)
                    .description("Time from the auction ends_at to its closing")
                    .tag(OUTCOME_TAG, result.name()).register(registry));
        }
    }

    /**
     * Records one committed closing attempt; a skip is counted but not timed.
     *
     * @param closure what the closing transaction did
     */
    public void recordClosure(AuctionClosureWriter.Closure closure) {
        Result result = switch (closure.outcome()) {
            case DESERTED -> Result.DESERTED;
            case EVALUATING_WINNER -> Result.EVALUATING_WINNER;
            case SKIPPED -> Result.SKIPPED;
        };
        processed.get(result).increment();
        Timer lag = lags.get(result);
        if (lag != null) {
            lag.record(closure.lag());
        }
    }

    /** Records an auction skipped because a concurrent run won the optimistic lock. */
    public void recordConflict() {
        processed.get(Result.CONFLICT).increment();
    }

    /** Records an auction whose closing failed unexpectedly. */
    public void recordFailure() {
        processed.get(Result.FAILED).increment();
    }
}
