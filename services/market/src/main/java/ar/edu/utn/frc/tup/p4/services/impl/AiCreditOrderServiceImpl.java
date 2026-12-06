package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureConstants;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link AiCreditOrderService} integrating LLM service.
 * No LLM call runs inside a database transaction: callers that hold one use
 * the {@code schedule*} methods and
 * {@link ar.edu.utn.frc.tup.p4.job.AiCreditDeliveryJob}
 * makes the call after the commit.
 */
@Service
public class AiCreditOrderServiceImpl implements AiCreditOrderService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AiCreditOrderServiceImpl.class);

    /**
     * Maximum exponential backoff bit shift power.
     */
    private static final int MAX_BACKOFF_POWER = 10;

    /** Error code for already delivered orders. */
    private static final String CODE_ALREADY_DELIVERED = "already_delivered";

    /** Error code when cancellation finds payment already committed. */
    private static final String CODE_PAYMENT_COMMITTED = "payment_committed";

    /** Error code when payment state cannot be immediately verified. */
    private static final String CODE_PAYMENT_UNVERIFIABLE = "payment_unverifiable";

    /** Error code when hold is not yet confirmed in Accounting. */
    private static final String CODE_PAYMENT_HELD = "payment_held";

    /** Error code when delivery is temporarily blocked in LLM market. */
    private static final String CODE_DELIVERY_BLOCKED = "delivery_blocked";

    /** Error code when pool is closed. */
    private static final String CODE_POOL_CLOSED = "capacity_pool_closed";

    /** Error code when pool is not found. */
    private static final String CODE_POOL_NOT_FOUND = "capacity_pool_not_found";

    /** Error code when student identifier is not a valid UUID. */
    private static final String CODE_INVALID_STUDENT_ID = "invalid_student_id";

    /** Error code when LLM does not know the order, so nothing was reserved. */
    private static final String CODE_ORDER_NOT_FOUND = "order_not_found";

    /** Error code when Mercado has no service token to call LLM. */
    private static final String CODE_SERVICE_TOKEN_UNAVAILABLE = "service_token_unavailable";

    /** Message of a missing order reference. */
    private static final String LLM_ORDER_ID_REQUIRED = "llmOrderId must not be null";

    /**
     * Repository managing AI credit order entities.
     */
    private final AiCreditOrderRepository aiCreditOrderRepository;

    /**
     * HTTP client communicating with LLM credit market.
     */
    private final LlmCreditMarketClient llmClient;

    /**
     * Configuration properties for AI credits.
     */
    private final AiCreditsProperties properties;

    /**
     * Programmatic transaction template.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Refund service to trigger refunds upon closure.
     */
    private final AiCreditRefundService refundService;

    /**
     * Full constructor for Spring injection.
     *
     * @param repository AI credit order repository
     * @param client LLM client
     * @param aiCreditsProperties configuration properties
     * @param txTemplate transaction template
     * @param aiCreditRefundService optional refund service
     */
    @Autowired
    public AiCreditOrderServiceImpl(AiCreditOrderRepository repository,
                                    LlmCreditMarketClient client,
                                    AiCreditsProperties aiCreditsProperties,
                                    TransactionTemplate txTemplate,
                                    @Autowired(required = false) AiCreditRefundService aiCreditRefundService) {
        this.aiCreditOrderRepository = repository;
        this.llmClient = client;
        this.properties = aiCreditsProperties;
        this.transactionTemplate = txTemplate;
        this.refundService = aiCreditRefundService;
    }

    /**
     * 4-arg constructor without refund service.
     *
     * @param repository AI credit order repository
     * @param client LLM client
     * @param aiCreditsProperties configuration properties
     * @param txTemplate transaction template
     */
    public AiCreditOrderServiceImpl(AiCreditOrderRepository repository,
                                    LlmCreditMarketClient client,
                                    AiCreditsProperties aiCreditsProperties,
                                    TransactionTemplate txTemplate) {
        this(repository, client, aiCreditsProperties, txTemplate, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public AiCreditOrderEntity reserve(AiCreditReservationCommand cmd) {
        Objects.requireNonNull(cmd, "cmd must not be null");

        AiCreditOrderEntity entity = transactionTemplate.execute(status -> {
            Optional<AiCreditOrderEntity> existing = aiCreditOrderRepository.findByLlmOrderId(cmd.llmOrderId());
            if (existing.isPresent()) {
                return existing.get();
            }
            AiCreditOrderEntity created = AiCreditOrderEntity.builder()
                    .organizationId(cmd.organizationId())
                    .courseId(cmd.courseId())
                    .studentId(cmd.studentId())
                    .llmOrderId(cmd.llmOrderId())
                    .sourceType(cmd.sourceType())
                    .sourceId(cmd.sourceId())
                    .offerRef(cmd.offerRef())
                    .capacityPoolId(cmd.capacityPoolId())
                    .creditsQuantity(cmd.creditsQuantity())
                    .reservationStatus(AiCreditReservationStatus.PENDING)
                    .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                    .attempts(0)
                    .build();
            return aiCreditOrderRepository.save(created);
        });

        if (entity == null) {
            throw new IllegalStateException("Failed to persist initial reservation attempt");
        }

        if (entity.getReservationStatus() == AiCreditReservationStatus.RESERVED) {
            return entity;
        }

        UUID studentUuid;
        try {
            studentUuid = UUID.fromString(cmd.studentId());
        } catch (IllegalArgumentException | NullPointerException ex) {
            return applyReservationOutcome(entity.getId(), null,
                    AiCreditReservationStatus.REJECTED, CODE_INVALID_STUDENT_ID);
        }

        LlmReserveRequestDto request = new LlmReserveRequestDto(
                cmd.organizationId(),
                cmd.courseId(),
                cmd.offerRef(),
                cmd.capacityPoolId(),
                studentUuid,
                cmd.creditsQuantity()
        );

        try {
            LlmOrderDto response = llmClient.reserve(cmd.llmOrderId(), request);
            AiCreditReservationStatus status = toReservationStatus(response.reservationStatus());
            return applyReservationOutcome(entity.getId(), response.reservationId(), status, response.rejectionCode());
        } catch (LlmCreditMarketException ex) {
            return handleReservationException(entity.getId(), cmd, request, ex);
        } catch (ServiceTokenUnavailableException ex) {
            // No request left Mercado, so nothing was reserved.
            return applyReservationOutcome(entity.getId(), null,
                    AiCreditReservationStatus.REJECTED, CODE_SERVICE_TOKEN_UNAVAILABLE);
        }
    }

    /**
     * Handles exceptions from reservation calls.
     *
     * @param id internal entity database identifier
     * @param cmd reservation command containing context details
     * @param req original reservation request DTO sent
     * @param ex caught exception from LLM service
     * @return updated entity with resolved reservation status
     */
    private AiCreditOrderEntity handleReservationException(Long id, AiCreditReservationCommand cmd,
                                                           LlmReserveRequestDto req, LlmCreditMarketException ex) {
        String code = ex.getCode();
        if (CODE_POOL_CLOSED.equals(code) || CODE_POOL_NOT_FOUND.equals(code)) {
            return applyReservationOutcome(id, null, AiCreditReservationStatus.REJECTED, code);
        }

        if (ex.isOutcomeUnknown()) {
            return handleOutcomeUnknownReservation(id, cmd, req);
        }

        return applyReservationOutcome(id, null, AiCreditReservationStatus.REJECTED, code);
    }

    /**
     * Resolves unknown reservation outcome via query and idempotent retry.
     *
     * @param id internal entity database identifier
     * @param cmd reservation command containing context details
     * @param req original reservation request DTO sent
     * @return updated entity with resolved reservation status
     */
    private AiCreditOrderEntity handleOutcomeUnknownReservation(Long id, AiCreditReservationCommand cmd,
                                                                LlmReserveRequestDto req) {
        try {
            Optional<LlmOrderDto> queried = llmClient.getOrder(
                    cmd.organizationId(), cmd.courseId(), cmd.llmOrderId());
            if (queried.isPresent()) {
                LlmOrderDto orderDto = queried.get();
                return applyReservationOutcome(id, orderDto.reservationId(),
                        toReservationStatus(orderDto.reservationStatus()), orderDto.rejectionCode());
            }
            // Contract §5: after 404 order_not_found, safe to repeat the same PUT
            LlmOrderDto retried = llmClient.reserve(cmd.llmOrderId(), req);
            return applyReservationOutcome(id, retried.reservationId(),
                    toReservationStatus(retried.reservationStatus()), retried.rejectionCode());
        } catch (LlmCreditMarketException retryEx) {
            if (retryEx.isOutcomeUnknown()) {
                LOGGER.warn("Reservation outcome still unknown for llmOrderId={}, error={}; left PENDING",
                        cmd.llmOrderId(), retryEx.getCode());
                return applyReservationOutcome(id, null,
                        AiCreditReservationStatus.PENDING, retryEx.getCode());
            }
            return applyReservationOutcome(id, null,
                    AiCreditReservationStatus.REJECTED, retryEx.getCode());
        }
    }

    /**
     * Maps LLM reservation status string to domain enum. An unknown or
     * missing status is kept as {@code PENDING}, never taken as reserved.
     *
     * @param status raw status string from LLM response
     * @return corresponding {@link AiCreditReservationStatus}
     */
    private static AiCreditReservationStatus toReservationStatus(String status) {
        if (status == null) {
            return AiCreditReservationStatus.PENDING;
        }
        try {
            return AiCreditReservationStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Unknown LLM reservation status {}; kept as PENDING", status);
            return AiCreditReservationStatus.PENDING;
        }
    }

    /**
     * Persists reservation result in a dedicated transaction. A purchase
     * whose reservation stays {@code PENDING} was already rejected, so the
     * job is scheduled to find out what LLM did and cancel it.
     *
     * @param id internal entity database identifier
     * @param reservationId remote reservation UUID if assigned
     * @param status outcome reservation status
     * @param errorCode error code if rejected or failed
     * @return persisted entity reflecting the outcome
     */
    private AiCreditOrderEntity applyReservationOutcome(Long id, UUID reservationId,
                                                        AiCreditReservationStatus status, String errorCode) {
        return transactionTemplate.execute(txStatus -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findById(id).orElseThrow();
            if (reservationId != null) {
                e.setReservationId(reservationId);
            }
            e.setReservationStatus(status);
            e.setLastErrorCode(errorCode);
            e.setNextAttemptAt(status == AiCreditReservationStatus.PENDING
                    && e.getSourceType() == AiCreditSourceType.ORDER
                    ? LocalDateTime.now().plus(properties.getRetry().getInitialDelay()) : null);
            return aiCreditOrderRepository.save(e);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isDeliverable(AiCreditOrderEntity order) {
        return checkDeliverable(order).orElse(false);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Boolean> checkDeliverable(AiCreditOrderEntity order) {
        if (order == null || order.getCapacityPoolId() == null) {
            return Optional.of(false);
        }

        try {
            LlmPoolDto pool = llmClient.getPool(
                    order.getOrganizationId(),
                    order.getCourseId(),
                    order.getCapacityPoolId()
            );

            if (pool == null) {
                LOGGER.warn("Capacity pool not found for poolId={}", order.getCapacityPoolId());
                return Optional.of(false);
            }

            boolean notClosed = !"CLOSED".equalsIgnoreCase(pool.state());
            Long restricted = pool.restrictedCredits();
            boolean deliverable = notClosed && (restricted == null || restricted == 0L);

            if (!deliverable) {
                LOGGER.warn("Pool {} not deliverable: state={}, restricted={}",
                        order.getCapacityPoolId(), pool.state(), pool.restrictedCredits());
            }
            return Optional.of(deliverable);
        } catch (LlmCreditMarketException | ServiceTokenUnavailableException ex) {
            LOGGER.warn("Failed to check pool deliverability for poolId={}: {}",
                    order.getCapacityPoolId(), ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestDelivery(UUID llmOrderId, String holdId) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_REQUIRED);

        Long entityId = transactionTemplate.execute(status -> {
            AiCreditOrderEntity entity = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElse(null);
            if (entity == null) {
                LOGGER.warn("No AiCreditOrder found for llmOrderId={}", llmOrderId);
                return null;
            }
            if (entity.isRefundInProgressOrDone()) {
                LOGGER.warn("Delivery skipped for llmOrderId={}: refund is {}", llmOrderId, entity.getRefundStatus());
                return null;
            }
            if (holdId != null && !holdId.isBlank()) {
                entity.setHoldId(holdId);
            }
            entity.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
            // Lease: if the process dies before the call, the job picks the delivery up again.
            entity.setNextAttemptAt(LocalDateTime.now().plus(properties.getRetry().getInitialDelay()));
            aiCreditOrderRepository.save(entity);
            return entity.getId();
        });

        if (entityId != null) {
            executeDeliveryAttempt(entityId);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void scheduleDelivery(UUID llmOrderId, String holdId, AiCreditCharge charge) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_REQUIRED);
        AiCreditOrderEntity entity = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElse(null);
        if (entity == null) {
            LOGGER.warn("No AiCreditOrder found to schedule delivery for llmOrderId={}", llmOrderId);
            return;
        }
        if (entity.getDeliveryStatus() == AiCreditDeliveryStatus.DELIVERED || entity.isRefundInProgressOrDone()) {
            return;
        }
        if (holdId != null && !holdId.isBlank()) {
            entity.setHoldId(holdId);
        }
        if (charge != null) {
            entity.setHoldOrderId(charge.holdOrderId());
            entity.setChargedAmount(charge.amount());
        }
        entity.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
        entity.setNextAttemptAt(LocalDateTime.now());
        aiCreditOrderRepository.save(entity);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void scheduleCancellation(UUID llmOrderId, String holdId) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_REQUIRED);
        AiCreditOrderEntity entity = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElse(null);
        if (entity == null || entity.getReservationStatus() != AiCreditReservationStatus.RESERVED
                || entity.getDeliveryStatus() != AiCreditDeliveryStatus.NOT_REQUESTED) {
            return;
        }
        if (holdId != null && !holdId.isBlank()) {
            entity.setHoldId(holdId);
        }
        entity.setNextAttemptAt(LocalDateTime.now());
        aiCreditOrderRepository.save(entity);
    }

    /**
     * Executes a delivery attempt against the LLM service outside DB tx.
     *
     * @param id internal entity database identifier
     */
    private void executeDeliveryAttempt(Long id) {
        AiCreditOrderEntity current = aiCreditOrderRepository.findById(id).orElse(null);
        if (current == null || current.getDeliveryStatus() == AiCreditDeliveryStatus.DELIVERED
                || current.isRefundInProgressOrDone()) {
            return;
        }

        try {
            llmClient.deliver(
                    current.getOrganizationId(),
                    current.getCourseId(),
                    current.getLlmOrderId(),
                    current.getReservationId(),
                    current.getHoldId()
            );

            transactionTemplate.executeWithoutResult(status -> {
                AiCreditOrderEntity e = aiCreditOrderRepository.findById(id).orElseThrow();
                markDelivered(e);
                aiCreditOrderRepository.save(e);
            });
            LOGGER.info("AI credits successfully delivered for llmOrderId={}", current.getLlmOrderId());
        } catch (LlmCreditMarketException ex) {
            handleDeliveryException(id, ex.getCode(),
                    ex.isRetryable() || ex.isOutcomeUnknown(), ex.getMessage());
        } catch (ServiceTokenUnavailableException ex) {
            handleDeliveryException(id, CODE_SERVICE_TOKEN_UNAVAILABLE, true, ex.getMessage());
        }
    }

    /**
     * Handles a failed delivery call. {@code delivery_blocked} waits its own
     * window and does not count as an attempt (tpi-accounting#435); a
     * definitive failure, or a blocked window that ran out, gives up and marks
     * the order {@code CLOSURE_REQUIRED}. Other retryable failures retry until
     * {@code maxAttempts} and then wait for manual reconciliation. A closure
     * mark never refunds by itself: only LLM's closure does (tpi-llm#434).
     *
     * @param id internal entity database identifier
     * @param code error code of the failure
     * @param transientFailure whether the failure itself is retryable
     * @param message failure message, for the log
     */
    private void handleDeliveryException(Long id, String code, boolean transientFailure, String message) {
        transactionTemplate.executeWithoutResult(status -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findById(id).orElseThrow();
            if (CODE_ALREADY_DELIVERED.equals(code)) {
                markDelivered(e);
                aiCreditOrderRepository.save(e);
                return;
            }
            e.setLastErrorCode(code);
            if (CODE_DELIVERY_BLOCKED.equals(code)) {
                handleBlockedDelivery(e, message);
                aiCreditOrderRepository.save(e);
                return;
            }

            int attempts = (e.getAttempts() == null ? 0 : e.getAttempts()) + 1;
            e.setAttempts(attempts);

            int maxAttempts = properties.getRetry().getMaxAttempts();
            boolean retryable = transientFailure
                    || CODE_PAYMENT_HELD.equals(code)
                    || CODE_PAYMENT_UNVERIFIABLE.equals(code);

            if (retryable && attempts < maxAttempts) {
                Duration initialDelay = properties.getRetry().getInitialDelay();
                // shortcut: backoff clamped at 1024; when needed, add jitter.
                long factor = 1L << Math.min(attempts - 1, MAX_BACKOFF_POWER);
                Duration delay = initialDelay.multipliedBy(factor);
                e.setNextAttemptAt(LocalDateTime.now().plus(delay));
                e.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
                LOGGER.warn("Delivery retry scheduled for llmOrderId={}, attempt={}/{}, nextAttemptAt={}: {}",
                        e.getLlmOrderId(), attempts, maxAttempts, e.getNextAttemptAt(), message);
            } else if (retryable) {
                e.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
                e.setNextAttemptAt(null);
                LOGGER.error("manual reconciliation required: delivery failed for llmOrderId={}, error={}, attempts={}",
                        e.getLlmOrderId(), code, attempts);
            } else {
                giveUpDelivery(e, "definitive LLM error");
            }
            aiCreditOrderRepository.save(e);
        });
    }

    /**
     * Retries a {@code delivery_blocked} order inside its window. The gap
     * between attempts grows with the time already blocked (between the
     * initial delay and {@code deliveryBlockedMaxDelay}), and the last
     * attempt lands right at the end of the window.
     *
     * @param e order being delivered, inside the caller's transaction
     * @param message failure message, for the log
     */
    private void handleBlockedDelivery(AiCreditOrderEntity e, String message) {
        LocalDateTime now = LocalDateTime.now();
        if (e.getDeliveryBlockedSince() == null) {
            e.setDeliveryBlockedSince(now);
        }
        AiCreditsProperties.Retry retry = properties.getRetry();
        LocalDateTime windowEnd = e.getDeliveryBlockedSince().plus(retry.getDeliveryBlockedWindow());
        if (!now.isBefore(windowEnd)) {
            giveUpDelivery(e, "delivery_blocked window ran out");
            return;
        }
        Duration blockedFor = Duration.between(e.getDeliveryBlockedSince(), now);
        Duration delay = longest(retry.getInitialDelay(), shortest(blockedFor, retry.getDeliveryBlockedMaxDelay()));
        LocalDateTime next = now.plus(delay);
        e.setNextAttemptAt(next.isAfter(windowEnd) ? windowEnd : next);
        e.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
        LOGGER.warn("Delivery blocked for llmOrderId={} since {}; next attempt at {}, window ends at {}: {}",
                e.getLlmOrderId(), e.getDeliveryBlockedSince(), e.getNextAttemptAt(), windowEnd, message);
    }

    /**
     * Stops delivering a charged order and leaves it for LLM's definitive
     * closure, the only condition under which its coins may be refunded.
     *
     * @param e order given up on, inside the caller's transaction
     * @param why reason, for the log
     */
    private static void giveUpDelivery(AiCreditOrderEntity e, String why) {
        e.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        e.setNextAttemptAt(null);
        if (e.getRefundStatus() == null) {
            e.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        }
        LOGGER.error("manual reconciliation required: delivery given up for llmOrderId={} ({}), error={}; "
                        + "coins are refunded only after LLM closes the order without delivery",
                e.getLlmOrderId(), why, e.getLastErrorCode());
    }

    /**
     * Marks an order delivered. A closure that was still pending no longer
     * applies: the student got the credits.
     *
     * @param e delivered order, inside the caller's transaction
     */
    private static void markDelivered(AiCreditOrderEntity e) {
        e.setDeliveryStatus(AiCreditDeliveryStatus.DELIVERED);
        e.setReservationStatus(AiCreditReservationStatus.DELIVERED);
        e.setLastErrorCode(null);
        e.setNextAttemptAt(null);
        if (e.getRefundStatus() == AiCreditRefundStatus.CLOSURE_REQUIRED) {
            e.setRefundStatus(null);
        }
    }

    /**
     * Returns the shorter of two durations.
     *
     * @param a first duration
     * @param b second duration
     * @return the shorter one
     */
    private static Duration shortest(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /**
     * Returns the longer of two durations.
     *
     * @param a first duration
     * @param b second duration
     * @return the longer one
     */
    private static Duration longest(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void requestCancellation(UUID llmOrderId, String holdId) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_REQUIRED);

        AiCreditOrderEntity entity = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElse(null);
        if (entity == null) {
            LOGGER.warn("Cannot cancel non-existent AI credit order llmOrderId={}", llmOrderId);
            return;
        }

        if (entity.getReservationStatus() == AiCreditReservationStatus.PENDING) {
            entity = resolvePendingReservation(entity);
            if (entity == null) {
                return;
            }
        }

        if (entity.getReservationId() == null
                || entity.getReservationStatus() != AiCreditReservationStatus.RESERVED) {
            LOGGER.debug("Skipping cancellation for llmOrderId={}: reservationId is null or status is {}",
                    llmOrderId, entity.getReservationStatus());
            return;
        }

        String effectiveHoldId = (holdId != null && !holdId.isBlank()) ? holdId : entity.getHoldId();

        try {
            llmClient.cancel(
                    entity.getOrganizationId(),
                    entity.getCourseId(),
                    llmOrderId,
                    entity.getReservationId(),
                    effectiveHoldId
            );
            transactionTemplate.executeWithoutResult(status -> {
                AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
                e.setReservationStatus(AiCreditReservationStatus.CANCELLED);
                e.setLastErrorCode(null);
                e.setNextAttemptAt(null);
                aiCreditOrderRepository.save(e);
            });
            LOGGER.info("AI credit reservation cancelled for llmOrderId={}", llmOrderId);
        } catch (LlmCreditMarketException ex) {
            handleCancellationException(llmOrderId, effectiveHoldId, ex.getCode(),
                    ex.isRetryable() || ex.isOutcomeUnknown());
        } catch (ServiceTokenUnavailableException ex) {
            handleCancellationException(llmOrderId, effectiveHoldId, CODE_SERVICE_TOKEN_UNAVAILABLE, true);
        }
    }

    /**
     * Handles a failed cancellation call. Retryable failures are retried by
     * the job until the configured attempts run out; then, like any other
     * failure, the reservation is left for manual reconciliation.
     *
     * @param llmOrderId remote order identifier
     * @param holdId bank hold identifier if present
     * @param code error code of the failure
     * @param transientFailure whether the failure itself is retryable
     */
    private void handleCancellationException(UUID llmOrderId, String holdId, String code, boolean transientFailure) {
        if (CODE_PAYMENT_COMMITTED.equals(code)) {
            LOGGER.info("Cancellation returned payment_committed for llmOrderId={}; switching to delivery", llmOrderId);
            requestDelivery(llmOrderId, holdId);
            return;
        }

        if (CODE_ALREADY_DELIVERED.equals(code)) {
            transactionTemplate.executeWithoutResult(status -> {
                AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
                markDelivered(e);
                aiCreditOrderRepository.save(e);
            });
            return;
        }

        boolean retryable = transientFailure
                || CODE_PAYMENT_UNVERIFIABLE.equals(code)
                || CODE_PAYMENT_HELD.equals(code);
        transactionTemplate.executeWithoutResult(status -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
            e.setLastErrorCode(code);
            if (CODE_ORDER_NOT_FOUND.equals(code)) {
                e.setReservationStatus(AiCreditReservationStatus.CANCELLED);
                e.setNextAttemptAt(null);
            } else if (retryable) {
                scheduleRetryOrGiveUp(e, "cancellation");
            } else {
                giveUp(e, "cancellation");
            }
            aiCreditOrderRepository.save(e);
        });
    }

    /**
     * Finds out what LLM did with a reservation whose outcome was unknown.
     * Only purchases leave a reservation pending for the job (the order was
     * already rejected), so a reservation that did happen is then cancelled.
     *
     * @param entity order whose reservation is {@code PENDING}
     * @return the updated order, or {@code null} when nothing is left to cancel
     */
    private AiCreditOrderEntity resolvePendingReservation(AiCreditOrderEntity entity) {
        Long id = entity.getId();
        String code;
        try {
            Optional<LlmOrderDto> remote = llmClient.getOrder(
                    entity.getOrganizationId(), entity.getCourseId(), entity.getLlmOrderId());
            if (remote.isEmpty()) {
                applyReservationOutcome(id, null, AiCreditReservationStatus.REJECTED, CODE_ORDER_NOT_FOUND);
                return null;
            }
            LlmOrderDto dto = remote.get();
            AiCreditOrderEntity resolved = applyReservationOutcome(id, dto.reservationId(),
                    toReservationStatus(dto.reservationStatus()), dto.rejectionCode());
            return resolved.getReservationStatus() == AiCreditReservationStatus.PENDING ? null : resolved;
        } catch (LlmCreditMarketException ex) {
            code = ex.getCode();
        } catch (ServiceTokenUnavailableException ex) {
            code = CODE_SERVICE_TOKEN_UNAVAILABLE;
        }
        String failure = code;
        transactionTemplate.executeWithoutResult(status -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findById(id).orElseThrow();
            e.setLastErrorCode(failure);
            scheduleRetryOrGiveUp(e, "reservation lookup");
            aiCreditOrderRepository.save(e);
        });
        return null;
    }

    /**
     * Schedules the next attempt with exponential backoff, or gives up once
     * the configured attempts ran out.
     *
     * @param e order being retried, inside the caller's transaction
     * @param what operation name, for the log
     */
    private void scheduleRetryOrGiveUp(AiCreditOrderEntity e, String what) {
        int attempts = (e.getAttempts() == null ? 0 : e.getAttempts()) + 1;
        e.setAttempts(attempts);
        if (attempts >= properties.getRetry().getMaxAttempts()) {
            giveUp(e, what);
            return;
        }
        Duration delay = properties.getRetry().getInitialDelay()
                .multipliedBy(1L << Math.min(attempts - 1, MAX_BACKOFF_POWER));
        e.setNextAttemptAt(LocalDateTime.now().plus(delay));
    }

    /**
     * Leaves the reservation for manual reconciliation; the job no longer
     * picks it up.
     *
     * @param e order given up on, inside the caller's transaction
     * @param what operation name, for the log
     */
    private static void giveUp(AiCreditOrderEntity e, String what) {
        e.setReservationStatus(AiCreditReservationStatus.RECONCILIATION_REQUIRED);
        e.setNextAttemptAt(null);
        LOGGER.error("manual reconciliation required: {} failed for llmOrderId={}, error={}, attempts={}",
                what, e.getLlmOrderId(), e.getLastErrorCode(), e.getAttempts());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<AiCreditOrderEntity> findByLlmOrderId(UUID llmOrderId) {
        return aiCreditOrderRepository.findByLlmOrderId(llmOrderId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closeOrder(UUID llmOrderId) {
        Objects.requireNonNull(llmOrderId, LLM_ORDER_ID_REQUIRED);
        if (!properties.isClosureEnabled()) {
            LOGGER.debug("Closure skipped for llmOrderId={}: market.ai-credits.closure.enabled is off", llmOrderId);
            return;
        }

        AiCreditOrderEntity entity = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElse(null);
        if (entity == null) {
            LOGGER.warn("No AiCreditOrder found for llmOrderId={}", llmOrderId);
            return;
        }

        if (entity.getRefundStatus() != AiCreditRefundStatus.CLOSURE_REQUIRED) {
            LOGGER.debug("Closure skipped for llmOrderId={}: refundStatus is {}", llmOrderId, entity.getRefundStatus());
            return;
        }

        if (entity.getReservationStatus() == AiCreditReservationStatus.RECONCILIATION_REQUIRED) {
            LOGGER.debug("Closure skipped for llmOrderId={}: reservationStatus is RECONCILIATION_REQUIRED", llmOrderId);
            return;
        }

        if (entity.getDeliveryStatus() == AiCreditDeliveryStatus.DELIVERED
                || entity.getReservationStatus() == AiCreditReservationStatus.DELIVERED) {
            LOGGER.debug("Closure skipped for llmOrderId={}: order is already delivered", llmOrderId);
            return;
        }

        if (entity.getLlmOrderStatus() != null) {
            LOGGER.info("Order llmOrderId={} was already closed in LLM ({}); triggering refund if enabled",
                    llmOrderId, entity.getLlmOrderStatus());
            if (refundService != null && properties.isRefundEnabled()) {
                AiCreditClosureEvidence evidence = new AiCreditClosureEvidence(
                        entity.getLlmOrderStatus(), entity.getLlmClosedAt());
                refundService.requestRefund(llmOrderId, evidence);
            }
            return;
        }

        String holdId = entity.getHoldId();
        String reason = LlmOrderClosureConstants.REASON_DELIVERY_BLOCKED_TIMEOUT;
        LlmOrderClosureRequestDto request = new LlmOrderClosureRequestDto(
                LlmOrderClosureConstants.DEFAULT_CONTRACT_VERSION, holdId, reason);

        try {
            LlmOrderClosureResponseDto response = llmClient.closeOrder(
                    entity.getOrganizationId(), entity.getLlmOrderId(), request);
            handleClosureSuccess(llmOrderId, response);
        } catch (LlmCreditMarketException ex) {
            handleClosureException(llmOrderId, ex);
        } catch (ServiceTokenUnavailableException ex) {
            handleClosureException(llmOrderId, new LlmCreditMarketException(
                    ex.getMessage(), CODE_SERVICE_TOKEN_UNAVAILABLE, null, true, true, null, ex));
        }
    }

    private void handleClosureSuccess(UUID llmOrderId, LlmOrderClosureResponseDto response) {
        AiCreditOrderEntity order = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
        if (response == null
                || !llmOrderId.equals(response.orderId())
                || response.reservationId() == null
                || !Objects.equals(order.getReservationId(), response.reservationId())
                || !LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED.equals(response.state())
                || response.closedAt() == null) {
            handleClosureException(llmOrderId, new LlmCreditMarketException(
                    "LLM returned an invalid order closure response",
                    LlmOrderClosureConstants.CODE_INVALID_CLOSURE_RESPONSE, HttpStatus.OK.value(), false, false));
            return;
        }

        AiCreditClosureEvidence evidence = new AiCreditClosureEvidence(
                response.state(), response.closedAtAsLocalDateTime());

        transactionTemplate.executeWithoutResult(status -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
            e.setLlmOrderStatus(evidence.llmOrderStatus());
            e.setLlmClosedAt(evidence.closedAt());
            e.setLastErrorCode(null);
            aiCreditOrderRepository.save(e);
        });

        if (refundService != null) {
            refundService.requestRefund(llmOrderId, evidence);
        }
    }

    private void handleClosureException(UUID llmOrderId, LlmCreditMarketException ex) {
        String code = ex.getCode();
        if (LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED.equals(code)) {
            transactionTemplate.executeWithoutResult(status -> {
                AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
                markDelivered(e);
                aiCreditOrderRepository.save(e);
            });
            LOGGER.info("Order llmOrderId={} was already delivered in LLM; marked delivered without refund", llmOrderId);
            return;
        }

        boolean retryable = ex.isRetryable() || ex.isOutcomeUnknown();
        transactionTemplate.executeWithoutResult(status -> {
            AiCreditOrderEntity e = aiCreditOrderRepository.findByLlmOrderId(llmOrderId).orElseThrow();
            e.setLastErrorCode(code);
            if (retryable) {
                LOGGER.warn("Order closure for llmOrderId={} failed with retryable error (code={}); leaving for next tick",
                        llmOrderId, code);
            } else {
                giveUp(e, "closure");
            }
            aiCreditOrderRepository.save(e);
        });
    }
}
