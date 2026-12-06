package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalClosureService;
import ar.edu.utn.frc.tup.p4.services.GoalSettlementService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Transport-agnostic handler for Accounting's answer to the collective
 * charge of a goal (US-9474 T02; DEC-029 D17, D25):
 * {@code COLLECTIVE_PURCHASE_CONFIRMED} and
 * {@code COLLECTIVE_PURCHASE_REJECTED}. The only entry point of both
 * answers, shared by {@link AccountingHoldKafkaListener} and the mock
 * bank's loopback.
 *
 * <p>The goal is resolved by {@code order_id = goal_ref} (D19). An unknown
 * {@code order_id}, or one of another course, is acked with no dedupe row.
 * Otherwise one transaction writes the dedupe row, locks the goal and
 * applies the answer by its status: {@code SETTLING} through
 * {@link GoalSettlementService}, {@code FORFEITING} through
 * {@link GoalClosureService} (US-9475). Any other status is logged. A
 * duplicate {@code event_id} changes nothing.</p>
 */
@Component
@RequiredArgsConstructor
public class AccountingCollectivePurchaseEventHandler {

    /**
     * Envelope {@code eventType} of a confirmed collective charge.
     */
    public static final String EVENT_TYPE_CONFIRMED = "COLLECTIVE_PURCHASE_CONFIRMED";

    /**
     * Envelope {@code eventType} of a rejected collective charge.
     */
    public static final String EVENT_TYPE_REJECTED = "COLLECTIVE_PURCHASE_REJECTED";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingCollectivePurchaseEventHandler.class);

    /**
     * Event types this handler consumes.
     */
    private static final Set<String> CONSUMED_EVENT_TYPES = Set.of(EVENT_TYPE_CONFIRMED, EVENT_TYPE_REJECTED);

    /**
     * Idempotent-consumption dedupe check.
     */
    private final ProcessedEventService processedEventService;

    /**
     * Resolves the goal by {@code goal_ref} and locks it.
     */
    private final GoalRepository goalRepository;

    /**
     * Applies the answer to a reached goal's charge.
     */
    private final GoalSettlementService goalSettlementService;

    /**
     * Applies the answer to a forfeit charge (US-9475).
     */
    private final GoalClosureService goalClosureService;

    /**
     * Short-transaction boundary for the dedupe row, the lock and the seam call.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Tells whether this handler consumes the given event type.
     *
     * @param eventType the envelope's {@code eventType}
     * @return {@code true} for a collective charge answer
     */
    public static boolean consumes(String eventType) {
        return eventType != null && CONSUMED_EVENT_TYPES.contains(eventType);
    }

    /**
     * Handles one collective charge answer.
     *
     * @param envelope the parsed envelope
     */
    public void handle(EventEnvelope<CollectivePurchaseEventDto> envelope) {
        if (envelope == null || !consumes(envelope.eventType()) || envelope.payload() == null) {
            LOGGER.warn("Ignoring invalid or unhandled collective purchase event: envelope={}", envelope);
            return;
        }
        CollectivePurchaseEventDto payload = envelope.payload();
        GoalEntity goal = goalOf(payload.orderId()).orElse(null);
        if (goal == null || !Objects.equals(goal.getCourseId(), payload.courseId())) {
            envelope.requireOrganizationId();
            LOGGER.warn("Unknown order_id for {} event, acking with no dedupe row: eventId={}, orderId={}, "
                    + "courseId={}", envelope.eventType(), envelope.eventId(), payload.orderId(), payload.courseId());
            return;
        }
        UUID organizationId = envelope.requireOrganizationId(goal.getOrganizationId());
        transactionTemplate.executeWithoutResult(status -> {
            if (!processedEventService.markProcessed(organizationId,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType())) {
                LOGGER.info("Duplicate {} event, no-op: eventId={}, organizationId={}", envelope.eventType(),
                        envelope.eventId(), organizationId);
                return;
            }
            goalRepository.findByIdForUpdate(goal.getId())
                    .filter(locked -> Objects.equals(locked.getOrganizationId(), organizationId))
                    .ifPresent(locked -> apply(locked, envelope.eventType(), payload.reason()));
        });
    }

    /**
     * Applies one answer to the locked goal by its status.
     *
     * @param goal the locked goal
     * @param eventType the answer's event type
     * @param reason the rejection code, null if confirmed
     */
    private void apply(GoalEntity goal, String eventType, String reason) {
        boolean confirmed = EVENT_TYPE_CONFIRMED.equals(eventType);
        if (goal.getStatus() == GoalStatus.SETTLING) {
            if (confirmed) {
                goalSettlementService.onCollectiveChargeConfirmed(goal);
            } else {
                goalSettlementService.onCollectiveChargeRejected(goal, reason);
            }
        } else if (goal.getStatus() == GoalStatus.FORFEITING) {
            if (confirmed) {
                goalClosureService.applyForfeitConfirmed(goal.getGoalRef());
            } else {
                goalClosureService.applyForfeitRejected(goal.getGoalRef(), reason);
            }
        } else {
            LOGGER.warn("Ignoring {} for a goal that is neither SETTLING nor FORFEITING: goalId={}, status={}",
                    eventType, goal.getId(), goal.getStatus());
        }
    }

    /**
     * Finds the goal whose {@code goal_ref} is the answer's {@code order_id}.
     *
     * @param orderId the answer's {@code order_id}
     * @return the goal, or empty when the id is missing, not a UUID or unknown
     */
    private Optional<GoalEntity> goalOf(String orderId) {
        if (orderId == null) {
            return Optional.empty();
        }
        try {
            return goalRepository.findByGoalRef(UUID.fromString(orderId));
        } catch (IllegalArgumentException notUuid) {
            return Optional.empty();
        }
    }
}
