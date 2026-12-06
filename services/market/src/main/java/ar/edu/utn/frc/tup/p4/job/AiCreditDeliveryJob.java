package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Scheduled job retrying pending AI credit deliveries and cancellations.
 * Mirrors the pattern of {@link ConfirmationDeadlineJob}.
 */
@Component
@ConditionalOnProperty(name = "market.ai-credits.enabled",
        havingValue = "true")
public class AiCreditDeliveryJob {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AiCreditDeliveryJob.class);

    /**
     * Repository managing AI credit order entities.
     */
    private final AiCreditOrderRepository aiCreditOrderRepository;

    /**
     * Domain service executing delivery retries.
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * Refund service resending unanswered refund requests (tpi-market#375);
     * {@code null} skips that step.
     */
    private final AiCreditRefundService aiCreditRefundService;

    /**
     * AI credits configuration properties.
     */
    private final AiCreditsProperties properties;

    /**
     * Builds the job with repository, services and properties collaborators.
     *
     * @param repository repository managing AI credit orders
     * @param service domain service executing deliveries and cancellations
     * @param refundService refund service resending unanswered refund requests
     * @param aiCreditsProperties AI credits configuration properties
     */
    @Autowired
    public AiCreditDeliveryJob(AiCreditOrderRepository repository,
                               AiCreditOrderService service,
                               @Autowired(required = false) AiCreditRefundService refundService,
                               @Autowired(required = false) AiCreditsProperties aiCreditsProperties) {
        this.aiCreditOrderRepository = repository;
        this.aiCreditOrderService = service;
        this.aiCreditRefundService = refundService;
        this.properties = aiCreditsProperties != null ? aiCreditsProperties : new AiCreditsProperties();
    }

    /**
     * Builds the job without custom properties.
     *
     * @param repository repository managing AI credit orders
     * @param service domain service executing deliveries and cancellations
     * @param refundService refund service resending unanswered refund requests
     */
    public AiCreditDeliveryJob(AiCreditOrderRepository repository, AiCreditOrderService service,
                               AiCreditRefundService refundService) {
        this(repository, service, refundService, null);
    }

    /**
     * Builds the job without the refund resend step.
     *
     * @param repository repository managing AI credit orders
     * @param service domain service executing deliveries and cancellations
     */
    public AiCreditDeliveryJob(AiCreditOrderRepository repository, AiCreditOrderService service) {
        this(repository, service, null, null);
    }

    /**
     * Runs one sweep on a fixed delay, retrying eligible pending deliveries.
     */
    @Scheduled(fixedDelayString = "${market.ai-credits.delivery-job.interval-ms:5000}")
    public void retryPendingDeliveries() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<AiCreditOrderEntity> pending = aiCreditOrderRepository
                    .findByDeliveryStatusAndNextAttemptAtLessThanEqual(AiCreditDeliveryStatus.PENDING, now);

            for (AiCreditOrderEntity order : pending) {
                try {
                    aiCreditOrderService.requestDelivery(order.getLlmOrderId(), order.getHoldId());
                } catch (RuntimeException ex) {
                    LOGGER.warn("Delivery retry tick failed for llmOrderId={}: {}",
                            order.getLlmOrderId(), ex.getMessage(), ex);
                }
            }

            // Reserved orders to release, and purchases whose reservation outcome was unknown.
            List<AiCreditOrderEntity> pendingCancellations = new ArrayList<>(aiCreditOrderRepository
                    .findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                            AiCreditReservationStatus.RESERVED, AiCreditDeliveryStatus.NOT_REQUESTED, now));
            pendingCancellations.addAll(aiCreditOrderRepository
                    .findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                            AiCreditReservationStatus.PENDING, AiCreditDeliveryStatus.NOT_REQUESTED, now));

            for (AiCreditOrderEntity order : pendingCancellations) {
                try {
                    aiCreditOrderService.requestCancellation(order.getLlmOrderId(), order.getHoldId());
                } catch (RuntimeException ex) {
                    LOGGER.warn("Cancellation retry tick failed for llmOrderId={}: {}",
                            order.getLlmOrderId(), ex.getMessage(), ex);
                }
            }
            resendUnansweredRefunds();
            processPendingClosures();
        } catch (RuntimeException ex) {
            LOGGER.warn("AiCreditDeliveryJob tick failed: {}", ex.getMessage(), ex);
        }
    }

    /**
     * Executes order closures in LLM for orders in CLOSURE_REQUIRED state.
     */
    private void processPendingClosures() {
        if (!properties.isClosureEnabled()) {
            return;
        }
        try {
            List<AiCreditOrderEntity> pendingClosures = aiCreditOrderRepository
                    .findByRefundStatusAndReservationStatusNot(
                            AiCreditRefundStatus.CLOSURE_REQUIRED,
                            AiCreditReservationStatus.RECONCILIATION_REQUIRED);

            for (AiCreditOrderEntity order : pendingClosures) {
                try {
                    aiCreditOrderService.closeOrder(order.getLlmOrderId());
                } catch (RuntimeException ex) {
                    LOGGER.warn("Closure retry tick failed for llmOrderId={}: {}",
                            order.getLlmOrderId(), ex.getMessage(), ex);
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("AiCreditDeliveryJob closure tick failed: {}", ex.getMessage(), ex);
        }
    }

    /**
     * Sends again the refund requests Accounting left unanswered; a failure
     * here never stops the delivery sweep.
     */
    private void resendUnansweredRefunds() {
        if (aiCreditRefundService == null) {
            return;
        }
        try {
            int resent = aiCreditRefundService.resendUnanswered();
            if (resent > 0) {
                LOGGER.info("Refund requests sent again: {}", resent);
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Refund resend tick failed: {}", ex.getMessage(), ex);
        }
    }
}
