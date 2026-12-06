package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Metrics of the winner settlement (US #8397, Task #8418), exported through
 * the application registry. The only tags are the bounded outcome and, for the
 * answers, the step: no auction, bid, student or amount ever reaches a meter.
 * Every series is registered at zero.
 */
@Component
public class AuctionWinnerSettlementMetrics {

    /** Counter of the settlement start attempts, by outcome. */
    public static final String STARTED_METRIC = "market.auctions.winner_settlement.started";

    /** Counter of the answers applied to a winner step, by step and outcome. */
    public static final String ANSWERS_METRIC = "market.auctions.winner_settlement.answers";

    /** Name of the outcome tag of both meters. */
    public static final String OUTCOME_TAG = "outcome";

    /** Name of the step tag of the answers meter. */
    public static final String STEP_TAG = "step";

    /** Bounded outcome of one start attempt. */
    public enum StartOutcome {
        /** The charge was requested and the auction moved to {@code CONFIRMING_LEDGER}. */
        STARTED,
        /** The winner's hold was gone: the auction failed and nothing was charged. */
        WINNER_HOLD_UNAVAILABLE,
        /** The auction is no longer a settlement to start as read; nothing was changed. */
        SKIPPED,
        /** Lost the optimistic lock to a concurrent change; nothing was changed. */
        CONFLICT,
        /** Failed unexpectedly; retried on a later pass. */
        FAILED
    }

    /** Bounded outcome of one answer. */
    public enum AnswerOutcome {
        /** The positive answer confirmed the step and the settlement moved on. */
        CONFIRMED,
        /** The positive answer was recorded; the auction stayed as it was. */
        CONFIRMED_OUT_OF_STATE,
        /** The step was rejected or its hold ended; the auction failed. */
        FAILED,
        /**
         * The charge failed on an auction whose cohort was archived; the
         * auction was cancelled.
         */
        CANCELLED,
        /** The step failed by a transient cause; the same command is sent again later. */
        RETRY_SCHEDULED,
        /** The prize could not be delivered after the charge; the auction failed. */
        NOT_DELIVERABLE,
        /** The step was already confirmed; the answer changed nothing. */
        DUPLICATE,
        /** The answer belongs to no winner step, another command or a step with no command. */
        IGNORED
    }

    /** Steps of the winner settlement that receive answers. */
    private static final List<AuctionSettlementStepType> WINNER_STEPS =
            List.of(AuctionSettlementStepType.LEDGER_CONFIRM, AuctionSettlementStepType.ITEM_CREDIT);

    /** One counter series per start outcome. */
    private final Map<StartOutcome, Counter> started = new EnumMap<>(StartOutcome.class);

    /** One counter series per step and answer outcome. */
    private final Map<AuctionSettlementStepType, Map<AnswerOutcome, Counter>> answers =
            new EnumMap<>(AuctionSettlementStepType.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    public AuctionWinnerSettlementMetrics(MeterRegistry registry) {
        for (StartOutcome outcome : StartOutcome.values()) {
            started.put(outcome, Counter.builder(STARTED_METRIC)
                    .description("Winner settlement start attempts")
                    .tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
        for (AuctionSettlementStepType step : WINNER_STEPS) {
            answers.put(step, registerAnswers(registry, step));
        }
    }

    /**
     * Registers the answer series of one winner step at zero.
     *
     * @param registry application registry
     * @param step winner step
     * @return one counter per answer outcome
     */
    private static Map<AnswerOutcome, Counter> registerAnswers(MeterRegistry registry,
            AuctionSettlementStepType step) {
        Map<AnswerOutcome, Counter> perOutcome = new EnumMap<>(AnswerOutcome.class);
        for (AnswerOutcome outcome : AnswerOutcome.values()) {
            perOutcome.put(outcome, Counter.builder(ANSWERS_METRIC)
                    .description("Answers applied to the winner settlement steps")
                    .tag(STEP_TAG, step.name()).tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
        return perOutcome;
    }

    /**
     * Counts one start attempt.
     *
     * @param outcome what the attempt did
     */
    public void recordStart(StartOutcome outcome) {
        started.get(outcome).increment();
    }

    /**
     * Counts one answer.
     *
     * @param step winner step the answer belongs to
     * @param outcome what the answer did
     * @throws IllegalArgumentException when the step is not a winner step
     */
    public void recordAnswer(AuctionSettlementStepType step, AnswerOutcome outcome) {
        Map<AnswerOutcome, Counter> perOutcome = answers.get(step);
        if (perOutcome == null) {
            throw new IllegalArgumentException("Not a winner settlement step: " + step);
        }
        perOutcome.get(outcome).increment();
    }
}
