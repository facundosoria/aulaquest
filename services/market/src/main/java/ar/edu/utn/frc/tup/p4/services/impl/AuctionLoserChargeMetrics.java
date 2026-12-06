package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Metrics of the answers to a losing bid charge (DEC-048), exported through
 * the application registry. The dispatch side shares the loser release
 * meters ({@link AuctionLoserReleaseMetrics}). The outcome is the only tag:
 * no amount, bid or student identity ever reaches a meter. Every series is
 * registered at zero.
 */
@Component
public class AuctionLoserChargeMetrics {

    /** Counter of the answers applied to a loser charge step, by outcome. */
    public static final String ANSWERS_METRIC = "market.auctions.loser_charge.answers";

    /** Name of the single tag. */
    public static final String OUTCOME_TAG = "outcome";

    /** Bounded outcome of one answer. */
    public enum AnswerOutcome {
        /** Accounting confirmed our charge; the step was confirmed. */
        CONFIRMED,
        /** The confirmation arrived after the charge had failed; it was confirmed anyway. */
        CONFIRMED_LATE,
        /** Accounting rejected our charge; the step failed for good. */
        REJECTED,
        /** The hold expired or was released before the charge; the step failed for good. */
        HOLD_ENDED,
        /** The step was already settled; the answer changed nothing. */
        DUPLICATE,
        /** The answer belongs to no loser charge, or to another command or hold. */
        IGNORED
    }

    /** One counter series per answer outcome. */
    private final Map<AnswerOutcome, Counter> answers = new EnumMap<>(AnswerOutcome.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    public AuctionLoserChargeMetrics(MeterRegistry registry) {
        for (AnswerOutcome outcome : AnswerOutcome.values()) {
            answers.put(outcome, Counter.builder(ANSWERS_METRIC)
                    .description("Hold answers applied to loser charge steps")
                    .tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
    }

    /**
     * Counts one answer.
     *
     * @param outcome what the answer did
     */
    public void recordAnswer(AnswerOutcome outcome) {
        answers.get(outcome).increment();
    }
}
