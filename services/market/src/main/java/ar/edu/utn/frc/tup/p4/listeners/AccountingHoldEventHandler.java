package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.HoldOwnerResolver;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementLog;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

/**
 * Transport-agnostic handler for {@code accounting.holds.events} (US-138
 * T07, design KD9-KD13; bank-hold, order-confirmation specs). Shared by
 * {@code AccountingHoldKafkaListener} and, under the {@code mock} transport,
 * {@code MockBankHoldClient}'s loopback. Owns the D2
 * {@code Granted -> requestProvision} hop, inside the same transaction as
 * {@code applyHoldResult}, and nowhere else (design D2, S2 note). Answers
 * are dispatched by the correlated aggregate type (US-9472 T04, US-9477 T01,
 * US-11436 T03): {@code ORDER} to the order seams, {@code GOAL_CONTRIBUTION} to
 * {@link GoalHoldEventHandler}, {@code GOAL} to
 * {@link GoalHoldExpiryExtensionHandler}, {@code AUCTION_BID} to
 * {@link AuctionBidHoldEventHandler}, any other type is acked without effect.
 *
 * <p>Transaction layout (KD9): an unknown {@code correlationId} is acked
 * with a {@code WARN} log and no dedupe row, except {@code HOLD_EXPIRED}
 * and {@code HOLD_RELEASED}, resolved instead via their persisted
 * {@code holdId} on any hold owner, orders, goal contributions and auction
 * bids alike (US-9472 T05, US-11436 T04). Otherwise, one {@code REQUIRED} transaction runs
 * {@code markProcessed} plus the mapped seam call(s); a duplicate
 * {@code eventId} short-circuits before any seam call. {@code HOLD_REJECTED}
 * answering an order's {@code HOLD_CONFIRM_REQUESTED} (KD12) is the only
 * case returning a post-commit action:
 * {@link OrderConfirmationService#reconcileHoldStatus(Long)}.</p>
 *
 * <p>Organization (identity adoption, B3): before any effect or dedupe row, the
 * event's {@code organization_id} is checked against the organization of the row
 * it resolves to (the correlated outbox row, or the owner of the {@code holdId}).
 * An event without an organization is retried and dead-lettered.</p>
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AccountingHoldEventHandler {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingHoldEventHandler.class);

    /**
     * Envelope {@code eventType} for a granted hold.
     */
    static final String EVENT_TYPE_HOLD_CREATED = "HOLD_CREATED";

    /**
     * Envelope {@code eventType} for a rejected hold/confirm/release answer.
     */
    static final String EVENT_TYPE_HOLD_REJECTED = "HOLD_REJECTED";

    /**
     * Envelope {@code eventType} for an expired hold.
     */
    static final String EVENT_TYPE_HOLD_EXPIRED = "HOLD_EXPIRED";

    /**
     * Envelope {@code eventType} for a confirmed debit.
     */
    static final String EVENT_TYPE_HOLD_CONFIRMED = "HOLD_CONFIRMED";

    /**
     * Envelope {@code eventType} for an acknowledged release.
     */
    static final String EVENT_TYPE_HOLD_RELEASED = "HOLD_RELEASED";

    /**
     * Envelope {@code eventType} for an increased hold (US-9472 T02).
     */
    static final String EVENT_TYPE_HOLD_INCREASED = "HOLD_INCREASED";

    /**
     * Originating command type for a hold-create command (KD10 disambiguation).
     */
    static final String COMMAND_TYPE_CREATE = "HOLD_CREATE_REQUESTED";

    /**
     * Originating command type for a confirm command (KD10 disambiguation).
     */
    static final String COMMAND_TYPE_CONFIRM = "HOLD_CONFIRM_REQUESTED";

    /**
     * Originating command type for a release command (KD10 disambiguation).
     */
    static final String COMMAND_TYPE_RELEASE = "HOLD_RELEASE_REQUESTED";

    /**
     * Originating command type for an increase command (KD10 disambiguation,
     * US-9472 T02).
     */
    static final String COMMAND_TYPE_INCREASE = "HOLD_INCREASE_REQUESTED";

    /**
     * Originating command type for an expiry extension command (KD10 disambiguation,
     * US-9477 T01 / Task-9551).
     */
    static final String COMMAND_TYPE_EXTEND = "HOLD_EXPIRY_EXTEND_REQUESTED";

    /**
     * Envelope {@code eventType} for an extended holds expiry reply
     * (US-9477 T01 / Task-9551).
     */
    static final String EVENT_TYPE_HOLDS_EXPIRY_EXTENDED = "HOLDS_EXPIRY_EXTENDED";

    /**
     * Allowed event types consumed by this handler (whitelist for shared
     * topic support, US-5193).
     */
    private static final Set<String> CONSUMED_EVENT_TYPES = Set.of(
            EVENT_TYPE_HOLD_CREATED,
            EVENT_TYPE_HOLD_REJECTED,
            EVENT_TYPE_HOLD_EXPIRED,
            EVENT_TYPE_HOLD_CONFIRMED,
            EVENT_TYPE_HOLD_RELEASED,
            EVENT_TYPE_HOLD_INCREASED
    );

    /**
     * Banco rejection reason expected to answer an exhausted confirm command
     * without an extra {@code WARN} log (KD12).
     */
    static final String REASON_INVALID_HOLD_STATE = "INVALID_HOLD_STATE";

    /**
     * Resolves {@code correlationId} to {@code orderId} and the originating
     * command's type (KD10, D5).
     */
    private final SagaCorrelationService sagaCorrelationService;

    /**
     * Repository used to check that a correlated order's
     * {@code HOLD_RELEASED}/{@code HOLD_EXPIRED} carries the order's own
     * {@code holdId} ({@link #matchesAuthoritativeHold}).
     */
    private final OrderRepository orderRepository;

    /**
     * Resolves the owner of a {@code HOLD_EXPIRED}/{@code HOLD_RELEASED}
     * arriving with no {@code correlationId}, via its persisted
     * {@code holdId} (US-138 T07, Issue #114, US-9472 T05): Accounting's
     * expiry scheduler and its account deactivation answer no command, so
     * {@link SagaCorrelationService} cannot resolve them.
     */
    private final HoldOwnerResolver holdOwnerResolver;

    /**
     * Idempotent-consumption dedupe check (KD7).
     */
    private final ProcessedEventService processedEventService;

    /**
     * Seam this handler applies every hold-create/expiry outcome through,
     * and the entry point for the D2 chain-trigger hop.
     */
    private final OrderHoldService orderHoldService;

    /**
     * Seam this handler applies every confirm outcome through, and the D6
     * post-commit reconciliation entry point.
     */
    private final OrderConfirmationService orderConfirmationService;

    /**
     * Saga step 2 (D2): triggered, inside the same transaction, immediately
     * after a {@code HOLD_CREATED} event is applied via
     * {@link OrderHoldService#applyHoldResult}.
     */
    private final OrderItemProvisionService orderItemProvisionService;

    /**
     * Seam this handler applies every answer correlated to a
     * {@code GOAL_CONTRIBUTION} command through (US-9472 T02, T04), and every
     * uncorrelated expiry or release of a contribution's hold (T05): the id
     * is a goal contribution's, so no order seam is ever called for them.
     */
    private final GoalHoldEventHandler goalHoldEventHandler;

    /**
     * Seam this handler applies every expiry extension answer correlated to a
     * {@code GOAL} command through (US-9477 T01 / Task-9551).
     */
    private final GoalHoldExpiryExtensionHandler goalHoldExpiryExtensionHandler;

    /**
     * Seam this handler applies every answer correlated to an
     * {@code AUCTION_BID} command through (US-11436 T03, DEC-038): the id is
     * the bid's, so no order or goal seam is ever called for them.
     */
    private final AuctionBidHoldEventHandler auctionBidHoldEventHandler;

    /**
     * Collaborator that applies the release answers of an {@code AUCTION_BID}
     * to the bid's loser release settlement step (US #8397, Task #8419). It
     * needs the answer's event id, which {@link AuctionBidHoldEventHandler}
     * does not receive, and it is separate from that port so the bidding
     * task (#8412) can change the port's implementation freely.
     */
    private final AuctionLoserReleaseAnswerHandler loserReleaseAnswerHandler;

    /**
     * Collaborator that applies the confirm, rejection and hold end answers
     * of an {@code AUCTION_BID} to the winner settlement of its auction (US
     * #8397, Task #8418). Like {@link #loserReleaseAnswerHandler} it needs the
     * answer's event id and is separate from {@link AuctionBidHoldEventHandler}.
     * It ignores every bid that is not the winner of its auction.
     */
    private final AuctionWinnerSettlementAnswerHandler winnerSettlementAnswerHandler;

    /**
     * Collaborator that applies the confirm, rejection and hold end answers
     * of an {@code AUCTION_BID} to its losing bid charge (DEC-048, design D5).
     * It ignores every bid that has no charge.
     */
    private final AuctionLoserChargeAnswerHandler loserChargeAnswerHandler;

    /**
     * Short-transaction boundary used for {@code markProcessed} plus every
     * mapped seam call (KD9).
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Tells whether this handler consumes the given event type, so a
     * listener on the shared {@code accounting.events} topic can skip other
     * Accounting events before parsing them as {@link HoldEventDto}
     * (US-6268 T04).
     *
     * @param eventType the envelope's {@code eventType}
     * @return {@code true} for a hold event type
     */
    static boolean consumes(String eventType) {
        return CONSUMED_EVENT_TYPES.contains(eventType);
    }

    /**
     * Handles one {@code accounting.holds.events} envelope: resolves
     * correlation, dedupes by {@code eventId}, then applies the mapped
     * outcome via the matching seam. Duplicate/unknown handling and the
     * post-commit D6 reconciliation follow KD9-KD13 exactly.
     *
     * @param envelope the parsed envelope, valid per {@code SagaEventParser}
     */
    public void handle(EventEnvelope<HoldEventDto> envelope) {
        if (envelope == null) {
            return;
        }
        if (!CONSUMED_EVENT_TYPES.contains(envelope.eventType())) {
            LOGGER.debug("Ignoring unhandled event on shared topic: eventId={}, eventType={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }

        HoldEventDto payload = envelope.payload();
        if (payload == null) {
            LOGGER.warn("Accounting hold event envelope missing payload: eventId={}, eventType={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }
        SagaCorrelationService.Correlation correlation = sagaCorrelationService.resolve(payload.correlationId());
        if (correlation == null) {
            if (EVENT_TYPE_HOLD_EXPIRED.equals(envelope.eventType())
                    || EVENT_TYPE_HOLD_RELEASED.equals(envelope.eventType())) {
                handleByHoldId(envelope, payload);
                return;
            }
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown correlationId for accounting hold event, acking with no dedupe row: "
                            + "eventId={}, eventType={}, correlationId={}",
                    envelope.eventId(), envelope.eventType(), payload.correlationId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(correlation.organizationId());
        if (!isDispatchable(correlation.aggregateType())) {
            LOGGER.warn("Unsupported aggregate type for accounting hold event, acking with no dedupe row: "
                            + "eventId={}, eventType={}, aggregateType={}, aggregateId={}",
                    envelope.eventId(), envelope.eventType(), correlation.aggregateType(),
                    correlation.aggregateId());
            return;
        }

        Runnable postCommit = transactionTemplate.execute(
                status -> applyInTransaction(envelope, correlation, organizationId));
        if (postCommit != null) {
            postCommit.run();
        }
    }

    /**
     * Handles one {@code HOLDS_EXPIRY_EXTENDED} event envelope: resolves
     * correlation, dedupes by {@code eventId}, then applies the outcome
     * via {@link GoalHoldExpiryExtensionHandler#applyExtended}
     * (US-9477 T01 / Task-9551).
     *
     * @param envelope the parsed envelope
     */
    public void handleHoldsExpiryExtended(EventEnvelope<HoldsExpiryExtendedDto> envelope) {
        if (envelope == null) {
            return;
        }
        if (!EVENT_TYPE_HOLDS_EXPIRY_EXTENDED.equals(envelope.eventType())) {
            LOGGER.debug("Ignoring unhandled event type in handleHoldsExpiryExtended: eventId={}, eventType={}",
                    envelope.eventId(), envelope.eventType());
            return;
        }
        HoldsExpiryExtendedDto payload = envelope.payload();
        if (payload == null) {
            LOGGER.warn("Holds expiry extended event envelope missing payload: eventId={}",
                    envelope.eventId());
            return;
        }
        SagaCorrelationService.Correlation correlation = sagaCorrelationService.resolve(payload.correlationId());
        if (correlation == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown correlationId for HOLDS_EXPIRY_EXTENDED event, acking with no dedupe row: "
                            + "eventId={}, correlationId={}",
                    envelope.eventId(), payload.correlationId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(correlation.organizationId());
        if (OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(correlation.aggregateType())) {
            LOGGER.info("HOLDS_EXPIRY_EXTENDED answering an auction winner settlement, acked with no dedupe row: "
                            + "eventId={}, bidId={}", envelope.eventId(), correlation.aggregateId());
            return;
        }
        if (!OutboxEventEntity.AGGREGATE_GOAL.equals(correlation.aggregateType())) {
            LOGGER.warn("Unexpected aggregate type for HOLDS_EXPIRY_EXTENDED event, acking with no dedupe row: "
                            + "eventId={}, aggregateType={}, aggregateId={}",
                    envelope.eventId(), correlation.aggregateType(), correlation.aggregateId());
            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate accounting hold event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }
            goalHoldExpiryExtensionHandler.applyExtended(correlation.aggregateId(), payload);
        });
    }

    /**
     * Resolves and applies a {@code HOLD_EXPIRED} or {@code HOLD_RELEASED}
     * event via its persisted {@code holdId} rather than
     * {@code correlationId}: Accounting's expiry scheduler (US-138 T07) and
     * its account deactivation or course archiving (Issue #114) answer no
     * command, so {@link SagaCorrelationService} cannot resolve them. The
     * owner may be an order, a goal contribution (US-9472 T05) or an auction
     * bid (US-11436 T04). This path
     * is only reached once the usual correlation lookup already missed.
     *
     * @param envelope the parsed {@code HOLD_EXPIRED}/{@code HOLD_RELEASED} envelope
     * @param payload the wire payload, expected to carry {@code holdId}
     */
    private void handleByHoldId(EventEnvelope<HoldEventDto> envelope, HoldEventDto payload) {
        String holdId = payload.holdId();
        HoldOwnerResolver.HoldOwner owner = holdOwnerResolver.resolve(holdId).orElse(null);
        if (owner == null) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown holdId for {} event, acking with no dedupe row: eventId={}, eventType={}, holdId={}",
                    envelope.eventType(), envelope.eventId(), envelope.eventType(), holdId);
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(owner.organizationId());
        boolean expired = EVENT_TYPE_HOLD_EXPIRED.equals(envelope.eventType());
        transactionTemplate.executeWithoutResult(status -> {
            boolean firstTime = processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
            if (!firstTime) {
                LOGGER.info("Duplicate accounting hold event, no-op: eventId={}, eventType={}, organizationId={}",
                        envelope.eventId(), envelope.eventType(), organizationId);
                return;
            }
            switch (owner) {
                case HoldOwnerResolver.HoldOwner.Order order -> applyOrderHoldEnd(order.orderId(), expired);
                case HoldOwnerResolver.HoldOwner.GoalContribution contribution ->
                        applyGoalContributionHoldEnd(contribution.contributionId(), holdId, expired);
                case HoldOwnerResolver.HoldOwner.AuctionBid bid ->
                        applyAuctionBidHoldEnd(organizationId, bid.bidId(), holdId, expired, envelope.eventId(),
                                envelope.payload().reason());
            }
        });
    }

    /**
     * Applies an order's hold expiry or release resolved by {@code holdId}
     * through {@link OrderHoldService} (US-138 T07, Issue #114).
     *
     * @param orderId the order holding the hold
     * @param expired {@code true} for {@code HOLD_EXPIRED}, {@code false} for
     *     {@code HOLD_RELEASED}
     */
    private void applyOrderHoldEnd(Long orderId, boolean expired) {
        if (expired) {
            orderHoldService.applyHoldExpired(orderId);
        } else {
            orderHoldService.cancelReleasedHold(orderId);
        }
    }

    /**
     * Applies a goal contribution's hold expiry or release resolved by
     * {@code holdId} through {@link GoalHoldEventHandler} (US-9472 T05), e.g.
     * a contributor's account deactivation (DEC-029 D21). Never calls an
     * order seam.
     *
     * @param contributionId the goal contribution holding the hold
     * @param holdId the expired or released hold
     * @param expired {@code true} for {@code HOLD_EXPIRED}, {@code false} for
     *     {@code HOLD_RELEASED}
     */
    private void applyGoalContributionHoldEnd(Long contributionId, String holdId, boolean expired) {
        if (expired) {
            goalHoldEventHandler.applyHoldExpired(contributionId, holdId);
        } else {
            goalHoldEventHandler.applyHoldReleased(contributionId, holdId);
        }
    }

    /**
     * Applies an auction bid's hold expiry or release resolved by
     * {@code holdId} through {@link AuctionBidHoldEventHandler} (US-11436
     * T04), with the same calls as a correlated bid answer. Never calls an
     * order or goal seam. For a losing bid an expiry counts as a release and
     * also confirms its loser release step, or fails its pending charge; an
     * expired winner hold fails the winner settlement while its charge is
     * unconfirmed. The correlated expiry and release take the same path.
     *
     * @param organizationId the organization the event is processed under
     * @param bidId the auction bid holding the hold
     * @param holdId the expired or released hold
     * @param expired {@code true} for {@code HOLD_EXPIRED}, {@code false} for
     *     {@code HOLD_RELEASED}
     * @param eventId the answer's envelope {@code eventId}
     * @param reason the answer's {@code reason}, or {@code null}
     */
    private void applyAuctionBidHoldEnd(UUID organizationId, Long bidId, String holdId, boolean expired,
            UUID eventId, String reason) {
        // Lock the bid, record the observation and move the steps before changing the @Versioned
        // bid; the lock query may auto-flush pending entity changes, so the reverse order can use a
        // stale bid version.
        String eventType = expired ? EVENT_TYPE_HOLD_EXPIRED : EVENT_TYPE_HOLD_RELEASED;
        if (expired) {
            loserReleaseAnswerHandler.applyExpired(organizationId, bidId, holdId, eventId);
        } else {
            loserReleaseAnswerHandler.applyReleased(organizationId, bidId, holdId, eventId, reason);
        }
        loserChargeAnswerHandler.applyHoldEnded(organizationId, bidId, holdId, eventId, eventType);
        if (expired) {
            auctionBidHoldEventHandler.applyHoldExpired(bidId, holdId);
        } else {
            auctionBidHoldEventHandler.applyHoldReleased(bidId, holdId);
        }
        winnerSettlementAnswerHandler.applyHoldEnded(organizationId, bidId, holdId, eventId, eventType);
    }

    /**
     * Tells whether this handler dispatches answers correlated to the given
     * aggregate type (US-9472 T04, US-9477 T01, US-11436 T03): orders, goal
     * contributions, collective goals and auction bids.
     *
     * @param aggregateType the correlated outbox row's {@code aggregate_type}
     * @return {@code true} for {@code ORDER}, {@code GOAL_CONTRIBUTION},
     *     {@code GOAL} and {@code AUCTION_BID}
     */
    private static boolean isDispatchable(String aggregateType) {
        return OutboxEventEntity.AGGREGATE_ORDER.equals(aggregateType)
                || OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(aggregateType)
                || OutboxEventEntity.AGGREGATE_GOAL.equals(aggregateType)
                || OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(aggregateType);
    }

    /**
     * Runs inside the {@code REQUIRED} transaction (KD9): marks the event
     * processed, no-ops on a duplicate, and dispatches by the correlated
     * aggregate type (US-9472 T04, US-9477 T01, US-11436 T03), then by {@code eventType} (and, for
     * {@code HOLD_REJECTED}, the originating command type). Only an order
     * answer is checked against the order's own hold first.
     *
     * @param envelope the parsed envelope
     * @param correlation the resolved correlation, of a dispatchable type
     * @param organizationId the organization the event is processed under
     * @return a post-commit, transaction-free action to run after this
     *     transaction commits, or {@code null} when nothing further is needed
     */
    private Runnable applyInTransaction(EventEnvelope<HoldEventDto> envelope,
            SagaCorrelationService.Correlation correlation, UUID organizationId) {
        boolean order = OutboxEventEntity.AGGREGATE_ORDER.equals(correlation.aggregateType());
        if (order && !matchesAuthoritativeHold(envelope, organizationId, correlation.aggregateId())) {
            return null;
        }
        boolean firstTime = processedEventService.markProcessed(organizationId,
                ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        if (!firstTime) {
            LOGGER.info("Duplicate accounting hold event, no-op: eventId={}, eventType={}, organizationId={}",
                    envelope.eventId(), envelope.eventType(), organizationId);
            return null;
        }
        if (OutboxEventEntity.AGGREGATE_GOAL.equals(correlation.aggregateType())) {
            applyGoalEvent(envelope.eventType(), correlation, envelope.payload());
            return null;
        }
        if (OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(correlation.aggregateType())) {
            applyAuctionBidEvent(envelope, correlation, organizationId);
            return null;
        }
        if (!order) {
            applyGoalContributionEvent(envelope.eventType(), correlation, envelope.payload());
            return null;
        }
        return applyOrderEvent(envelope.eventType(), correlation, envelope.payload());
    }

    /**
     * Applies an answer correlated to an order command through the order
     * seams: the direct purchase flow (US-138 T07, KD9-KD13).
     *
     * @param eventType the envelope's {@code eventType}
     * @param correlation the resolved {@code ORDER} correlation
     * @param payload the wire payload
     * @return the D6 post-commit action, or {@code null}
     */
    private Runnable applyOrderEvent(String eventType, SagaCorrelationService.Correlation correlation,
            HoldEventDto payload) {
        Long orderId = correlation.aggregateId();
        return switch (eventType) {
            case EVENT_TYPE_HOLD_CREATED -> {
                applyGranted(orderId, payload);
                yield null;
            }
            case EVENT_TYPE_HOLD_REJECTED -> applyRejected(orderId, correlation.commandType(), payload);
            case EVENT_TYPE_HOLD_EXPIRED -> {
                orderHoldService.applyHoldExpired(orderId);
                yield null;
            }
            case EVENT_TYPE_HOLD_CONFIRMED -> {
                orderConfirmationService.applyConfirmResult(orderId,
                        new BankHoldConfirmResultDto.Confirmed(payload.amount()));
                yield null;
            }
            case EVENT_TYPE_HOLD_RELEASED -> {
                orderHoldService.cancelReleasedHold(orderId);
                LOGGER.info("Hold released, acknowledged: orderId={}, holdId={}", orderId, payload.holdId());
                yield null;
            }
            default -> {
                LOGGER.warn("Unrecognized accounting hold event type: eventType={}, orderId={}",
                        eventType, orderId);
                yield null;
            }
        };
    }

    /**
     * Applies an answer correlated to a goal contribution command through
     * {@link GoalHoldEventHandler} (US-9472 T04). It never calls an order
     * seam nor requests item provisioning, and returns no post-commit
     * action. A contribution is never confirmed on its own, so a
     * {@code HOLD_CONFIRMED} is unexpected.
     *
     * @param eventType the envelope's {@code eventType}
     * @param correlation the resolved {@code GOAL_CONTRIBUTION} correlation
     * @param payload the wire payload
     */
    private void applyGoalContributionEvent(String eventType, SagaCorrelationService.Correlation correlation,
            HoldEventDto payload) {
        Long contributionId = correlation.aggregateId();
        switch (eventType) {
            case EVENT_TYPE_HOLD_CREATED -> goalHoldEventHandler.applyHoldResult(contributionId,
                    new BankHoldResultDto.Granted(payload.correlationId(), payload.holdId(), payload.expiresAt()));
            case EVENT_TYPE_HOLD_INCREASED -> goalHoldEventHandler.applyIncreaseResult(contributionId,
                    new BankHoldIncreaseResultDto.Increased(payload.holdId(), payload.amount()));
            case EVENT_TYPE_HOLD_RELEASED -> goalHoldEventHandler.applyHoldReleased(contributionId,
                    payload.holdId());
            case EVENT_TYPE_HOLD_EXPIRED -> goalHoldEventHandler.applyHoldExpired(contributionId,
                    payload.holdId());
            case EVENT_TYPE_HOLD_REJECTED -> applyGoalRejected(contributionId, correlation.commandType(), payload);
            default -> LOGGER.warn("Unexpected {} for a goal contribution, ignored: contributionId={}, holdId={}",
                    eventType, contributionId, payload.holdId());
        }
    }

    /**
     * Maps a {@code HOLD_REJECTED} answering a goal contribution command per
     * the originating command type (KD10, US-9472 T04): a create or an
     * increase rejection is applied through {@link GoalHoldEventHandler}; a
     * release rejection is logged {@code ERROR} and never treated as
     * released, as for an order, unless it only means Accounting had already
     * released the hold of a cancelled goal (GitHub #357, Task #14266); any
     * other command is logged {@code WARN}.
     *
     * @param contributionId resolved goal contribution identifier
     * @param commandType the originating command's type (KD10)
     * @param payload the wire payload carrying {@code reason}/{@code message}
     */
    private void applyGoalRejected(Long contributionId, String commandType, HoldEventDto payload) {
        if (COMMAND_TYPE_CREATE.equals(commandType)) {
            goalHoldEventHandler.applyHoldResult(contributionId,
                    new BankHoldResultDto.Rejected(payload.reason(), payload.message()));
        } else if (COMMAND_TYPE_INCREASE.equals(commandType)) {
            goalHoldEventHandler.applyIncreaseResult(contributionId,
                    new BankHoldIncreaseResultDto.Rejected(payload.reason(), payload.message()));
        } else if (COMMAND_TYPE_RELEASE.equals(commandType)) {
            if (goalHoldEventHandler.applyReleaseRejected(contributionId, payload.holdId(), payload.reason())) {
                LOGGER.info("Goal contribution hold already released by Accounting, applied as released: "
                        + "contributionId={}, holdId={}", contributionId, payload.holdId());
            } else {
                LOGGER.error("Goal contribution hold release rejected by Banco, never treated as released: "
                        + "contributionId={}, holdId={}, reason={}, message={}",
                        contributionId, payload.holdId(), payload.reason(), payload.message());
            }
        } else {
            LOGGER.warn("HOLD_REJECTED answering an unexpected command type for a goal contribution: "
                    + "contributionId={}, commandType={}, reason={}", contributionId, commandType, payload.reason());
        }
    }

    /**
     * Applies an answer correlated to an auction bid command through
     * {@link AuctionBidHoldEventHandler} (US-11436 T03, DEC-038), with the
     * correlated aggregate id as the bid id. It never calls an order or goal
     * seam and returns no post-commit action.
     *
     * @param envelope the parsed envelope
     * @param correlation the resolved {@code AUCTION_BID} correlation
     * @param organizationId the organization the event is processed under
     */
    private void applyAuctionBidEvent(EventEnvelope<HoldEventDto> envelope,
            SagaCorrelationService.Correlation correlation, UUID organizationId) {
        String eventType = envelope.eventType();
        HoldEventDto payload = envelope.payload();
        Long bidId = correlation.aggregateId();
        switch (eventType) {
            case EVENT_TYPE_HOLD_CREATED -> auctionBidHoldEventHandler.applyHoldResult(bidId,
                    new BankHoldResultDto.Granted(payload.correlationId(), payload.holdId(), payload.expiresAt()));
            case EVENT_TYPE_HOLD_INCREASED -> auctionBidHoldEventHandler.applyIncreaseResult(bidId,
                    new BankHoldIncreaseResultDto.Increased(payload.holdId(), payload.amount()));
            case EVENT_TYPE_HOLD_CONFIRMED -> {
                if (!COMMAND_TYPE_CONFIRM.equals(correlation.commandType())) {
                    LOGGER.warn("Ignoring HOLD_CONFIRMED answering {} for bid {}", correlation.commandType(), bidId);
                    return;
                }
                // Steps first, then the @Versioned bid (see applyAuctionBidHoldEnd).
                loserChargeAnswerHandler.applyHoldConfirmed(organizationId, bidId, payload.holdId(),
                        envelope.eventId(), payload.correlationId());
                winnerSettlementAnswerHandler.applyHoldConfirmed(organizationId, bidId, payload.holdId(),
                        envelope.eventId(), payload.correlationId());
                auctionBidHoldEventHandler.applyConfirmResult(organizationId, bidId,
                        new BankHoldConfirmResultDto.Confirmed(payload.amount()));
            }
            case EVENT_TYPE_HOLD_RELEASED, EVENT_TYPE_HOLD_EXPIRED -> applyAuctionBidHoldEnd(organizationId, bidId,
                    payload.holdId(), EVENT_TYPE_HOLD_EXPIRED.equals(eventType), envelope.eventId(),
                    payload.reason());
            case EVENT_TYPE_HOLD_REJECTED -> applyAuctionBidRejected(organizationId, bidId,
                    correlation.commandType(), envelope.eventId(), payload);
            default -> LOGGER.warn("Unexpected {} for an auction bid, ignored: bidId={}, holdId={}",
                    eventType, bidId, payload.holdId());
        }
    }

    /**
     * Maps a {@code HOLD_REJECTED} answering an auction bid command per the
     * originating command type (KD10, US-11436 T03): a create, increase or
     * confirm rejection is applied through {@link AuctionBidHoldEventHandler};
     * a release rejection is logged {@code ERROR} and never treated as
     * released, as for an order, unless it only means Accounting had already
     * released the hold of a cancelled auction (GitHub #357, Task #14266); any
     * other command is logged {@code WARN}.
     *
     * @param organizationId the organization the event is processed under
     * @param bidId resolved auction bid identifier
     * @param commandType the originating command's type (KD10)
     * @param eventId the rejection's envelope {@code eventId}
     * @param payload the wire payload carrying {@code reason}/{@code message}
     */
    private void applyAuctionBidRejected(UUID organizationId, Long bidId, String commandType, UUID eventId,
            HoldEventDto payload) {
        if (COMMAND_TYPE_CREATE.equals(commandType)) {
            auctionBidHoldEventHandler.applyHoldResult(bidId,
                    new BankHoldResultDto.Rejected(payload.reason(), payload.message()));
        } else if (COMMAND_TYPE_INCREASE.equals(commandType)) {
            auctionBidHoldEventHandler.applyIncreaseResult(bidId,
                    new BankHoldIncreaseResultDto.Rejected(payload.reason(), payload.message()));
        } else if (COMMAND_TYPE_CONFIRM.equals(commandType)) {
            loserChargeAnswerHandler.applyConfirmRejected(organizationId, bidId, eventId, payload.correlationId(),
                    payload.reason(), payload.message());
            winnerSettlementAnswerHandler.applyConfirmRejected(organizationId, bidId, eventId, payload.correlationId(),
                    payload.reason(), payload.message());
            auctionBidHoldEventHandler.applyConfirmResult(organizationId, bidId,
                    new BankHoldConfirmResultDto.Failed(payload.reason(), payload.message()));
        } else if (COMMAND_TYPE_RELEASE.equals(commandType)) {
            if (auctionBidHoldEventHandler.applyReleaseRejected(bidId, payload.holdId(), payload.reason())) {
                LOGGER.info("Auction bid hold already released by Accounting, applied as released: "
                        + "bidId={}, correlation_id={}", bidId, payload.correlationId());
            } else {
                LOGGER.error("Auction bid hold release rejected by Banco, never treated as released: "
                        + "bidId={}, correlation_id={}, reason={}", bidId, payload.correlationId(),
                        AuctionSettlementLog.code(payload.reason()));
            }
            loserReleaseAnswerHandler.applyRejected(organizationId, bidId, eventId, payload.correlationId(),
                    payload.reason(), payload.message());
        } else {
            LOGGER.warn("HOLD_REJECTED answering an unexpected command type for an auction bid: "
                    + "bidId={}, commandType={}, reason={}", bidId, commandType, payload.reason());
        }
    }

    /**
     * Applies an answer correlated to a goal command (e.g. hold expiry extension)
     * through {@link GoalHoldExpiryExtensionHandler} (US-9477 T01 / Task-9551).
     *
     * @param eventType the envelope's {@code eventType}
     * @param correlation the resolved {@code GOAL} correlation
     * @param payload the wire payload
     */
    private void applyGoalEvent(String eventType, SagaCorrelationService.Correlation correlation,
            HoldEventDto payload) {
        Long goalId = correlation.aggregateId();
        if (EVENT_TYPE_HOLD_REJECTED.equals(eventType)) {
            if (COMMAND_TYPE_EXTEND.equals(correlation.commandType())) {
                goalHoldExpiryExtensionHandler.applyRejected(goalId, payload.reason());
            } else {
                LOGGER.warn("HOLD_REJECTED answering an unexpected command type for a goal: "
                        + "goalId={}, commandType={}, reason={}", goalId, correlation.commandType(), payload.reason());
            }
            return;
        }
        LOGGER.warn("Unexpected {} for a goal, ignored: goalId={}, correlationId={}",
                eventType, goalId, payload.correlationId());
    }

    /**
     * Rejects contradictory release/expiry evidence before consuming it.
     * Replies without a hold ID still use their order correlation.
     *
     * @param envelope parsed hold event
     * @param organizationId organization the event is processed under; the order is read
     *     inside it, so an order of another organization is never matched
     * @param orderId correlated order identifier
     * @return whether this event can be applied to the order
     */
    private boolean matchesAuthoritativeHold(EventEnvelope<HoldEventDto> envelope, UUID organizationId,
            Long orderId) {
        if (!EVENT_TYPE_HOLD_RELEASED.equals(envelope.eventType())
                && !EVENT_TYPE_HOLD_EXPIRED.equals(envelope.eventType())) {
            return true;
        }
        OrderEntity order = orderRepository.findByOrganizationIdAndIdAndDeletedFalse(organizationId, orderId)
                .orElse(null);
        String holdId = envelope.payload().holdId();
        if (order == null || (holdId != null && !holdId.equals(order.getHoldId()))) {
            LOGGER.warn("Ignoring contradictory hold evidence: orderId={}, eventType={}, holdId={}",
                    orderId, envelope.eventType(), holdId);
            return false;
        }
        return true;
    }

    /**
     * Applies a {@code HOLD_CREATED} answer via
     * {@link OrderHoldService#applyHoldResult}, then triggers the D2 hop:
     * {@link OrderItemProvisionService#requestProvision(Long)}, as this same
     * handler invocation's own orchestration step, inside the same
     * transaction (bank-hold "Listener triggers requestProvision after a
     * granted hold (D2)").
     *
     * @param orderId resolved order identifier
     * @param payload the wire payload carrying {@code holdId}/{@code expiresAt}
     */
    private void applyGranted(Long orderId, HoldEventDto payload) {
        orderHoldService.applyHoldResult(orderId,
                new BankHoldResultDto.Granted(payload.correlationId(), payload.holdId(), payload.expiresAt()));
        orderItemProvisionService.requestProvision(orderId);
    }

    /**
     * Maps a {@code HOLD_REJECTED} answer per the originating command type
     * (KD10): a create-command rejection applies via
     * {@link OrderHoldService#applyHoldResult} (never triggering the D2 hop);
     * a confirm-command rejection marks the event processed only and returns
     * the D6 post-commit reconciliation action, logging {@code WARN} when the
     * reason is not {@link #REASON_INVALID_HOLD_STATE} (KD12, "any reason");
     * a release-command rejection is logged {@code ERROR} and never treated
     * like {@code HOLD_RELEASED}. An order never sends an increase, so its
     * rejection is an unrecognized command type (US-9472 T04).
     *
     * @param orderId resolved order identifier
     * @param commandType the originating command's type (KD10)
     * @param payload the wire payload carrying {@code reason}/{@code message}
     * @return the D6 post-commit action for a confirm-command rejection, or
     *     {@code null} for every other command type
     */
    private Runnable applyRejected(Long orderId, String commandType, HoldEventDto payload) {
        if (COMMAND_TYPE_CREATE.equals(commandType)) {
            orderHoldService.applyHoldResult(orderId,
                    new BankHoldResultDto.Rejected(payload.reason(), payload.message()));
            return null;
        }
        if (COMMAND_TYPE_CONFIRM.equals(commandType)) {
            if (!REASON_INVALID_HOLD_STATE.equals(payload.reason())) {
                LOGGER.warn("HOLD_REJECTED answering a confirm command with an unexpected reason: "
                        + "orderId={}, reason={}", orderId, payload.reason());
            }
            return () -> orderConfirmationService.reconcileHoldStatus(orderId);
        }
        if (COMMAND_TYPE_RELEASE.equals(commandType)) {
            LOGGER.error("Hold release rejected by Banco, never treated as released: "
                    + "orderId={}, holdId={}, reason={}, message={}",
                    orderId, payload.holdId(), payload.reason(), payload.message());
            return null;
        }
        LOGGER.warn("HOLD_REJECTED answering an unrecognized command type: orderId={}, commandType={}",
                orderId, commandType);
        return null;
    }
}
