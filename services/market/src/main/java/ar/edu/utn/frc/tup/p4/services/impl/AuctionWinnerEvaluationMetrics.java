package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Metrics of the auction winner evaluation (Task-8418), exported through the
 * application registry and so through the existing Prometheus endpoint. The
 * outcome is the only tag: no auction, bid or student identity and no amount
 * ever reaches a meter. Every series is registered at zero, so it exists
 * before the first evaluation.
 */
@Component
public class AuctionWinnerEvaluationMetrics {

    /** Counter of the auctions the evaluation sweep processed, by outcome. */
    public static final String PROCESSED_METRIC = "market.auctions.winner_evaluation.processed";
    /** Name of the single tag of the meter. */
    public static final String OUTCOME_TAG = "outcome";

    /** Bounded outcome of one processed auction, the tag value of the meter. */
    public enum Result {
        /** Winner resolved without a draw and settlement registered. */
        EVALUATED,
        /** Winner drawn among tied bids and settlement registered. */
        TIE_DRAWN,
        /** No longer an auction awaiting its evaluation; nothing was changed. */
        SKIPPED,
        /** Lost the optimistic lock to a concurrent evaluation or cancellation. */
        CONFLICT,
        /** Failed unexpectedly; retried on a later pass. */
        FAILED
    }

    /** One counter series per result. */
    private final Map<Result, Counter> processed = new EnumMap<>(Result.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    public AuctionWinnerEvaluationMetrics(MeterRegistry registry) {
        for (Result result : Result.values()) {
            processed.put(result, Counter.builder(PROCESSED_METRIC)
                    .description("Auctions processed by the winner evaluation job")
                    .tag(OUTCOME_TAG, result.name()).register(registry));
        }
    }

    /**
     * Records one committed evaluation attempt.
     *
     * @param outcome what the evaluation transaction did
     */
    public void record(AuctionWinnerEvaluationWriter.Outcome outcome) {
        Result result = switch (outcome) {
            case EVALUATED -> Result.EVALUATED;
            case TIE_DRAWN -> Result.TIE_DRAWN;
            case SKIPPED, NO_CONFIRMED_BIDS -> Result.SKIPPED;
        };
        processed.get(result).increment();
    }

    /** Records an auction skipped because a concurrent run won the optimistic lock. */
    public void recordConflict() {
        processed.get(Result.CONFLICT).increment();
    }

    /** Records an auction whose evaluation failed unexpectedly. */
    public void recordFailure() {
        processed.get(Result.FAILED).increment();
    }
}
