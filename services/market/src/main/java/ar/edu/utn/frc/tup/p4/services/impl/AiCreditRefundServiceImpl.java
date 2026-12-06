package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.PurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link AiCreditRefundService}. The command goes through
 * the transactional outbox, so it commits with the order's {@code REQUESTED}
 * state or not at all.
 */
@Service
@RequiredArgsConstructor
public class AiCreditRefundServiceImpl implements AiCreditRefundService {

    /** Reason stored by Accounting in the reversal entry; at most 100 characters. */
    public static final String REFUND_REASON = "AI_CREDITS_NOT_DELIVERED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AiCreditRefundServiceImpl.class);

    /** AI credit order persistence. */
    private final AiCreditOrderRepository repository;

    /** Outbox client of the refund command. */
    private final PurchaseRefundClient refundClient;

    /** AI credits settings (refund flag and reply timeout). */
    private final AiCreditsProperties properties;

    /** Programmatic transactions. */
    private final TransactionTemplate transactionTemplate;

    /**
     * {@inheritDoc}
     */
    @Override
    public AiCreditRefundOutcome requestRefund(UUID llmOrderId, AiCreditClosureEvidence evidence) {
        Objects.requireNonNull(llmOrderId, "llmOrderId must not be null");
        Objects.requireNonNull(evidence, "evidence must not be null");
        if (!properties.isRefundEnabled()) {
            LOGGER.warn("Refund not requested for llmOrderId={}: market.ai-credits.refund.enabled is off",
                    llmOrderId);
            return AiCreditRefundOutcome.DISABLED;
        }
        return transactionTemplate.execute(status -> {
            AiCreditOrderEntity order = repository.findByLlmOrderId(llmOrderId).orElse(null);
            if (order == null) {
                LOGGER.warn("Refund not requested: no AI credit order for llmOrderId={}", llmOrderId);
                return AiCreditRefundOutcome.NOT_FOUND;
            }
            if (order.getRefundStatus() == AiCreditRefundStatus.REQUESTED) {
                return AiCreditRefundOutcome.ALREADY_REQUESTED;
            }
            if (order.getRefundStatus() == AiCreditRefundStatus.REFUNDED) {
                return AiCreditRefundOutcome.ALREADY_REFUNDED;
            }
            if (isDelivered(order)) {
                LOGGER.error("Refund not requested for llmOrderId={}: the credits were delivered, "
                        + "yet a closure without delivery was reported", llmOrderId);
                return AiCreditRefundOutcome.DELIVERED;
            }
            order.setLlmOrderStatus(evidence.llmOrderStatus());
            order.setLlmClosedAt(evidence.closedAt());
            stopDelivery(order);
            Optional<PurchaseRefundRequestedPayloadDto> command = commandOf(order);
            if (command.isEmpty()) {
                if (order.getRefundStatus() == null) {
                    order.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
                }
                repository.save(order);
                LOGGER.error("manual reconciliation required: LLM closed llmOrderId={} without delivery, but the "
                        + "charge is unknown or invalid (holdOrderId={}, holdId={}, amount={}); no refund requested",
                        llmOrderId, order.getHoldOrderId(), order.getHoldId(), order.getChargedAmount());
                return AiCreditRefundOutcome.MISSING_CHARGE;
            }
            send(order, command.get(), LocalDateTime.now());
            repository.save(order);
            LOGGER.info("Refund requested for llmOrderId={}, holdOrderId={}, amount={}, eventId={}",
                    llmOrderId, order.getHoldOrderId(), order.getChargedAmount(), order.getRefundEventId());
            return AiCreditRefundOutcome.REQUESTED;
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int resendUnanswered() {
        if (!properties.isRefundEnabled()) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now().minus(properties.getRefund().getReplyTimeout());
        List<AiCreditOrderEntity> unanswered = repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(
                AiCreditRefundStatus.REQUESTED, cutoff);
        int resent = 0;
        for (AiCreditOrderEntity candidate : unanswered) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> resend(candidate.getId(), cutoff)))) {
                    resent++;
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("Refund resend failed for llmOrderId={}: {}", candidate.getLlmOrderId(),
                        ex.getMessage(), ex);
            }
        }
        return resent;
    }

    /**
     * Sends one unanswered request again, after reading it back inside the
     * transaction.
     *
     * @param id order id
     * @param cutoff latest send that counts as unanswered
     * @return {@code true} when the command was written again
     */
    private boolean resend(Long id, LocalDateTime cutoff) {
        AiCreditOrderEntity order = repository.findById(id).orElse(null);
        if (order == null || order.getRefundStatus() != AiCreditRefundStatus.REQUESTED
                || order.getRefundRequestedAt() == null || order.getRefundRequestedAt().isAfter(cutoff)) {
            return false;
        }
        Optional<PurchaseRefundRequestedPayloadDto> command = commandOf(order);
        if (command.isEmpty()) {
            LOGGER.error("manual reconciliation required: refund of llmOrderId={} can no longer be resent",
                    order.getLlmOrderId());
            return false;
        }
        UUID previous = order.getRefundEventId();
        send(order, command.get(), LocalDateTime.now());
        repository.save(order);
        LOGGER.warn("Refund request of llmOrderId={} unanswered since {}; sent again (eventId {} -> {})",
                order.getLlmOrderId(), cutoff, previous, order.getRefundEventId());
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<AiCreditOrderEntity> resolveAnswer(String correlationId, String orderId, String holdId) {
        Optional<UUID> correlation = parseUuid(correlationId);
        if (correlation.isPresent()) {
            Optional<AiCreditOrderEntity> byCorrelation = repository.findByRefundEventId(correlation.get());
            if (byCorrelation.isPresent()) {
                return byCorrelation;
            }
        }
        if (orderId == null || orderId.isBlank() || holdId == null || holdId.isBlank()) {
            return Optional.empty();
        }
        return repository.findFirstByHoldOrderIdAndHoldId(orderId.trim(), holdId.trim());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyRefunded(AiCreditOrderEntity order, PurchaseRefundedPayloadDto payload) {
        Objects.requireNonNull(order, "order must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (order.getRefundStatus() == AiCreditRefundStatus.REFUNDED) {
            LOGGER.info("[IDEMPOTENT] PURCHASE_REFUNDED again for llmOrderId={}, reversalEntryId={}",
                    order.getLlmOrderId(), payload.reversalEntryId());
            return;
        }
        if (order.getChargedAmount() != null && payload.amount() != null
                && order.getChargedAmount().compareTo(payload.amount()) != 0) {
            LOGGER.warn("Accounting refunded {} for llmOrderId={} but Mercado recorded a charge of {}",
                    payload.amount(), order.getLlmOrderId(), order.getChargedAmount());
        }
        if (order.getRefundStatus() != AiCreditRefundStatus.REQUESTED) {
            LOGGER.warn("PURCHASE_REFUNDED for llmOrderId={} while its refund was {}; the coins are back anyway",
                    order.getLlmOrderId(), order.getRefundStatus());
        }
        order.setRefundStatus(AiCreditRefundStatus.REFUNDED);
        order.setRefundReversalEntryId(payload.reversalEntryId());
        order.setRefundOriginalEntryId(payload.originalEntryId());
        order.setRefundRejectionReason(null);
        order.setRefundResolvedAt(LocalDateTime.now());
        stopDelivery(order);
        repository.save(order);
        LOGGER.info("AI credits order refunded: llmOrderId={}, amount={}, reversalEntryId={}, originalEntryId={}",
                order.getLlmOrderId(), payload.amount(), payload.reversalEntryId(), payload.originalEntryId());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyRejected(AiCreditOrderEntity order, PurchaseRefundRejectedPayloadDto payload) {
        Objects.requireNonNull(order, "order must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (order.getRefundStatus() != AiCreditRefundStatus.REQUESTED) {
            LOGGER.info("PURCHASE_REFUND_REJECTED ignored for llmOrderId={}: its refund is {}",
                    order.getLlmOrderId(), order.getRefundStatus());
            return;
        }
        order.setRefundStatus(AiCreditRefundStatus.REJECTED);
        order.setRefundRejectionReason(truncate(payload.reason()));
        order.setRefundResolvedAt(LocalDateTime.now());
        repository.save(order);
        LOGGER.error("manual reconciliation required: Accounting rejected the refund of llmOrderId={} "
                        + "(holdOrderId={}, holdId={}): {}",
                order.getLlmOrderId(), order.getHoldOrderId(), order.getHoldId(), payload.reason());
    }

    /**
     * Writes the command with a new {@code event_id} and records it.
     *
     * @param order the order, inside the caller's transaction
     * @param command validated command
     * @param now moment of the send
     */
    private void send(AiCreditOrderEntity order, PurchaseRefundRequestedPayloadDto command, LocalDateTime now) {
        UUID eventId = UUID.randomUUID();
        refundClient.requestRefund(order.getOrganizationId(), order.getId(), command, eventId);
        order.setRefundStatus(AiCreditRefundStatus.REQUESTED);
        order.setRefundEventId(eventId);
        order.setRefundRequestedAt(now);
        order.setRefundRejectionReason(null);
        order.setRefundResolvedAt(null);
    }

    /**
     * Builds the command from what Mercado recorded, or nothing when a part is
     * missing or would be rejected by Accounting.
     *
     * @param order the order
     * @return the command, when it can be built
     */
    static Optional<PurchaseRefundRequestedPayloadDto> commandOf(AiCreditOrderEntity order) {
        if (order.getHoldOrderId() == null || order.getHoldId() == null || order.getChargedAmount() == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new PurchaseRefundRequestedPayloadDto(order.getHoldOrderId(), order.getStudentId(),
                    order.getCourseId(), order.getHoldId(), order.getChargedAmount(), REFUND_REASON,
                    order.getLlmOrderStatus()));
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Refund command of llmOrderId={} cannot be built: {}", order.getLlmOrderId(),
                    ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Stops the delivery job from picking the order up again.
     *
     * @param order the order, inside the caller's transaction
     */
    private static void stopDelivery(AiCreditOrderEntity order) {
        if (order.getDeliveryStatus() == AiCreditDeliveryStatus.PENDING) {
            order.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        }
        order.setNextAttemptAt(null);
    }

    /**
     * Tells whether LLM credited the order.
     *
     * @param order the order
     * @return {@code true} when delivered
     */
    private static boolean isDelivered(AiCreditOrderEntity order) {
        return order.getDeliveryStatus() == AiCreditDeliveryStatus.DELIVERED
                || order.getReservationStatus() == AiCreditReservationStatus.DELIVERED;
    }

    /**
     * Parses a UUID, or nothing.
     *
     * @param value text to parse
     * @return the UUID, when valid
     */
    private static Optional<UUID> parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /**
     * Cuts a rejection reason to its column.
     *
     * @param reason reason from Accounting
     * @return the reason, at most 64 characters
     */
    private static String truncate(String reason) {
        if (reason == null) {
            return null;
        }
        return reason.length() <= AiCreditOrderEntity.REFUND_CODE_LENGTH ? reason
                : reason.substring(0, AiCreditOrderEntity.REFUND_CODE_LENGTH);
    }
}
