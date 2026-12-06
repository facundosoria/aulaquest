package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementAdminActionType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Metrics of the settlement retries, the closing of settled auctions and the
 * administrator's actions (US #8397, Task #8419), exported through the
 * application registry. Every tag is a bounded enum: no auction, bid, student,
 * administrator or amount ever reaches a meter. Every series is registered at
 * zero. The retries of the loser releases are counted by
 * {@link AuctionLoserReleaseMetrics}, whose dispatch outcomes include the
 * retried and the exhausted ones.
 */
@Component
public class AuctionSettlementRetryMetrics {

    /** Counter of the winner step retry attempts, by step and outcome. */
    public static final String RETRIES_METRIC = "market.auctions.settlement.retries";

    /** Counter of the settled auctions closed by the closing, by outcome. */
    public static final String CLOSURES_METRIC = "market.auctions.settlement.closures";

    /** Counter of the administrator's actions, by action and outcome. */
    public static final String ADMIN_ACTIONS_METRIC = "market.auctions.settlement.admin_actions";

    /** Name of the outcome tag of every meter. */
    public static final String OUTCOME_TAG = "outcome";

    /** Name of the step tag of the retries meter. */
    public static final String STEP_TAG = "step";

    /** Name of the action tag of the administrator meter. */
    public static final String ACTION_TAG = "action";

    /** Winner steps that are retried by the winner sweep. */
    private static final List<AuctionSettlementStepType> WINNER_STEPS =
            List.of(AuctionSettlementStepType.LEDGER_CONFIRM, AuctionSettlementStepType.ITEM_CREDIT);

    /** Bounded outcome of one winner step retry attempt. */
    public enum RetryOutcome {
        /** The step was retried and its attempt recorded. */
        RETRIED,
        /** The attempts ran out; the step failed and so did the auction. */
        EXHAUSTED,
        /** The prize cannot be delivered; the step and the auction failed. */
        NOT_DELIVERABLE,
        /** The winner's hold is gone, so nothing can be charged; the auction failed. */
        HOLD_UNAVAILABLE,
        /** The step is no longer a due retry as read; nothing was sent. */
        SKIPPED,
        /** Lost the optimistic lock to a concurrent change; nothing was sent. */
        CONFLICT,
        /** Failed unexpectedly; retried on a later sweep. */
        FAILED
    }

    /** Bounded outcome of one closing attempt. */
    public enum ClosureOutcome {
        /** Every step was confirmed and the auction became {@code CLOSED}. */
        CLOSED,
        /** Every release was confirmed and the auction became {@code CANCELLED}. */
        CANCELLED,
        /** The auction is not settled yet, or not releasing losers. */
        NOT_READY,
        /** Lost the optimistic lock to a concurrent change. */
        CONFLICT,
        /** Failed unexpectedly; retried on a later sweep. */
        FAILED
    }

    /** Bounded outcome of one administrator action. */
    public enum AdminOutcome {
        /** The action changed the settlement. */
        APPLIED,
        /** The action was already in effect; nothing changed. */
        ALREADY_APPLIED,
        /** The auction is unknown or in a state the action does not apply to. */
        REJECTED
    }

    /** One counter series per winner step and retry outcome. */
    private final Map<AuctionSettlementStepType, Map<RetryOutcome, Counter>> retries =
            new EnumMap<>(AuctionSettlementStepType.class);

    /** One counter series per closing outcome. */
    private final Map<ClosureOutcome, Counter> closures = new EnumMap<>(ClosureOutcome.class);

    /** One counter series per action and outcome. */
    private final Map<AuctionSettlementAdminActionType, Map<AdminOutcome, Counter>> adminActions =
            new EnumMap<>(AuctionSettlementAdminActionType.class);

    /**
     * Registers every series at zero.
     *
     * @param registry application registry
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // Finite enum matrices, initialized once.
    public AuctionSettlementRetryMetrics(MeterRegistry registry) {
        for (AuctionSettlementStepType step : WINNER_STEPS) {
            Map<RetryOutcome, Counter> perOutcome = new EnumMap<>(RetryOutcome.class);
            for (RetryOutcome outcome : RetryOutcome.values()) {
                perOutcome.put(outcome, Counter.builder(RETRIES_METRIC)
                        .description("Winner settlement step retry attempts")
                        .tag(STEP_TAG, step.name()).tag(OUTCOME_TAG, outcome.name()).register(registry));
            }
            retries.put(step, perOutcome);
        }
        for (ClosureOutcome outcome : ClosureOutcome.values()) {
            closures.put(outcome, Counter.builder(CLOSURES_METRIC)
                    .description("Closing attempts of settled auctions")
                    .tag(OUTCOME_TAG, outcome.name()).register(registry));
        }
        for (AuctionSettlementAdminActionType action : AuctionSettlementAdminActionType.values()) {
            Map<AdminOutcome, Counter> perOutcome = new EnumMap<>(AdminOutcome.class);
            for (AdminOutcome outcome : AdminOutcome.values()) {
                perOutcome.put(outcome, Counter.builder(ADMIN_ACTIONS_METRIC)
                        .description("Administrator actions on failed auction settlements")
                        .tag(ACTION_TAG, action.name()).tag(OUTCOME_TAG, outcome.name()).register(registry));
            }
            adminActions.put(action, perOutcome);
        }
    }

    /**
     * Counts one winner step retry attempt.
     *
     * @param step winner step retried
     * @param outcome what the attempt did
     * @throws IllegalArgumentException when the step is not a winner step
     */
    public void recordRetry(AuctionSettlementStepType step, RetryOutcome outcome) {
        Map<RetryOutcome, Counter> perOutcome = retries.get(step);
        if (perOutcome == null) {
            throw new IllegalArgumentException("Not a winner settlement step: " + step);
        }
        perOutcome.get(outcome).increment();
    }

    /**
     * Counts one closing attempt.
     *
     * @param outcome what the attempt did
     */
    public void recordClosure(ClosureOutcome outcome) {
        closures.get(outcome).increment();
    }

    /**
     * Counts one administrator action.
     *
     * @param action kind of action
     * @param outcome what it did
     */
    public void recordAdminAction(AuctionSettlementAdminActionType action, AdminOutcome outcome) {
        adminActions.get(action).get(outcome).increment();
    }
}
