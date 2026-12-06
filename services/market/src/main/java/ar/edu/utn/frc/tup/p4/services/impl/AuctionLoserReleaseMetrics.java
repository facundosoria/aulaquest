package ar.edu.utn.frc.tup.p4.services.impl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * Metrics of the loser release (US #8397, Task #8419), exported through the
 * application registry. The outcome is the only tag: no amount, bid or
 * student identity ever reaches a meter. Every series is registered at zero.
 */
@Component
public class AuctionLoserReleaseMetrics {

    /** Counter of the release dispatch attempts, by outcome. */
    public static final String DISPATCHED_METRIC = "market.auctions.loser_release.dispatched";

    /** Counter of the release answers applied to a step, by outcome. */
    public static final String ANSWERS_METRIC = "market.auctions.loser_release.answers";

    /** Name of the single tag of both meters. */
    public static final String OUTCOME_TAG = "outcome";

    /** Bounded outcome of one dispatch attempt. */
    public enum DispatchOutcome {
        /** The release command was written and the attempt recorded. */
        DISPATCHED,
        /** The step is no longer a due release as read; nothing was sent. */
        SKIPPED,
        /** The release command was written again after no answer or a transient failure. */
        RETRIED,
        /** The attempts ran out; the step stays failed for the administrator. */
        EXHAUSTED,
        /** The bid has no hold to release; the step was marked failed. */
        NO_HOLD,
        /** The bid was already released; the step was marked failed. */
        ALREADY_RELEASED,
        /** Accounting already released the hold; the step was confirmed. */
        RELEASED_BY_ACCOUNTING,
        /** The auction is not releasing its losers; nothing was sent. */
        NOT_RELEASING,
        /** The administrator cancelled the auction; the charge was failed unsent. */
        CANCELLED,
        /** Lost the optimistic lock to a concurrent answer; nothing was sent. */
        CONFLICT,
        /** Failed unexpectedly; nothing was sent. */
        FAILED
    }

    /** Bounded outcome of one answer. */
    public enum AnswerOutcome {
        /** The release answered our command and the step was confirmed. */
        CONFIRMED,
        /** Accounting released the hold on its own; the step was confirmed. */
        CONFIRMED_BY_ACCOUNTING,
        /** The release was rejected; the step was marked failed. */
        REJECTED,
        /** The step was already confirmed; the answer changed nothing. */
        DUPLICATE,
        /** The answer belongs to no loser release step or to another command. */
        IGNORED
    }

    /** One counter series per dispatch outcome. */
    private final Map<DispatchOutcome, Counter> dispatched = new EnumMap<>(DispatchOutcome.class);

    /** One counter series per answer outcome. */
    private final Map<AnswerOutcome, Counter> answers = new EnumMap<>(AnswerOutcome.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    public AuctionLoserReleaseMetrics(MeterRegistry registry) {
        for (DispatchOutcome outcome : DispatchOutcome.values()) {
            dispatched.put(outcome, Counter.builder(DISPATCHED_METRIC)
                    .description("Loser release dispatch attempts")
                    .tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
        for (AnswerOutcome outcome : AnswerOutcome.values()) {
            answers.put(outcome, Counter.builder(ANSWERS_METRIC)
                    .description("Hold release answers applied to loser release steps")
                    .tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
    }

    /**
     * Counts one dispatch attempt.
     *
     * @param outcome what the attempt did
     */
    public void recordDispatch(DispatchOutcome outcome) {
        dispatched.get(outcome).increment();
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
