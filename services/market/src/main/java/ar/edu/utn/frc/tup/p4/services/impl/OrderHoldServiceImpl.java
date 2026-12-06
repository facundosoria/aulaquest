package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link OrderHoldService} (HD2-HD7; US-138 T07, design
 * D1/D3). {@link #requestHold} is now a single transaction (design "File
 * Changes S3"): it transitions the order to {@code HOLD_REQUESTED} and
 * writes the fire-and-forget hold command to the outbox, in the same
 * transaction. Banco's answer arrives later, asynchronously, through
 * {@code AccountingHoldEventHandler}, which calls {@link #applyHoldResult},
 * {@link #expireHold}, or {@link #expireGrantedHold} directly — none of
 * which relies on a Spring AOP proxy, since {@link #applyHoldResult} was
 * always its own public seam. The {@code Granted -> requestProvision} D2
 * hop, previously triggered from this class, now lives only in
 * {@code AccountingHoldEventHandler} (design D2).
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CognitiveComplexity"})
public class OrderHoldServiceImpl implements OrderHoldService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OrderHoldServiceImpl.class);

    /**
     * Wire value for {@code orderType} on a direct-purchase hold request
     * (proposal Q1 — confirmed against the Grupo 08/Accounting handoff
     * document: {@code orderType} ENUM {@code 'DIRECT_PURCHASE'} /
     * {@code 'AUCTION_BID'}; direct-purchase orders use this literal).
     */
    static final String ORDER_TYPE = "DIRECT_PURCHASE";

    /**
     * Repository used to reload and persist the order.
     */
    private final OrderRepository orderRepository;

    /**
     * Client used to issue the hold command to Banco, as an outbox write
     * inside the same transaction as the transition (D1).
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Programmatic transaction boundary: a distinct transaction per
     * {@code execute}/{@code executeWithoutResult} call.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Collaborators bundled behind {@link OrderHoldSettings}.
     */
    private final OrderHoldSettings settings;

    /**
     * Constructs the service with its direct dependencies and the collaborator bundle.
     *
     * @param repository repository used to reload and persist the order
     * @param holdClient client used to issue the hold command to Banco via outbox
     * @param template programmatic transaction boundary
     * @param holdSettings collaborator bundle
     */
    @Autowired
    public OrderHoldServiceImpl(
            OrderRepository repository,
            BankHoldClient holdClient,
            TransactionTemplate template,
            OrderHoldSettings holdSettings) {
        this.orderRepository = repository;
        this.bankHoldClient = holdClient;
        this.transactionTemplate = template;
        this.settings = Objects.requireNonNull(holdSettings, "holdSettings");
    }

    /**
     * Legacy constructor for existing tests constructing this service directly.
     *
     * @param repository repository used to reload and persist the order
     * @param holdClient client used to issue the hold command to Banco
     * @param template programmatic transaction boundary
     * @param closureEffects effects for unsuccessful order closure
     * @param rollbackService atomic purchase rollback service
     * @param catalogOfferRepository repository for course catalog offers
     * @param aiCreditService domain service for AI credits
     */
    public OrderHoldServiceImpl(
            OrderRepository repository,
            BankHoldClient holdClient,
            TransactionTemplate template,
            OrderClosureEffects closureEffects,
            PurchaseRollbackService rollbackService,
            CourseCatalogOfferRepository catalogOfferRepository,
            AiCreditOrderService aiCreditService) {
        this(repository, holdClient, template,
                new OrderHoldSettings(closureEffects, rollbackService, catalogOfferRepository, aiCreditService));
    }

    private OrderClosureEffects closureEffects() {
        return settings.getOrderClosureEffects();
    }

    private PurchaseRollbackService rollbackService() {
        return settings.getPurchaseRollbackService();
    }

    private CourseCatalogOfferRepository offerRepo() {
        return settings.getOfferRepository();
    }

    private AiCreditOrderService aiCreditService() {
        return settings.getAiCreditOrderService();
    }

    private OrderHoldSyncSupport syncSupport() {
        return settings.getSyncSupport();
    }

    private OrderItemProvisionService provisionService() {
        return settings.getOrderItemProvisionService();
    }

    private OrderProvisionTrigger provisionTrigger() {
        return settings.getOrderProvisionTrigger();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Legacy compatibility note: If the order lacks an {@code orderRef}
     * (e.g., created prior to the UUID migration), this method lazily
     * assigns a UUID so Accounting always receives a valid canonical
     * reference compliant with RFC 4122. It is persisted with an explicit
     * update, since the column is not updatable through the entity, so the
     * later {@code LIFE_PURCHASE_CONFIRMED} carries the same {@code orderId}
     * (US-6268 T03).</p>
     */
    @Override
    public void requestHold(Long orderId) {
        if (syncSupport() != null && syncSupport().isSync()) {
            requestHoldSync(orderId);
            return;
        }
        requestHoldKafka(orderId);
    }

    /**
     * Kafka path: creates the hold command in the outbox in the same transaction
     * as the {@code HOLD_REQUESTED} transition.
     *
     * @param orderId persisted order identifier
     */
    private void requestHoldKafka(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId)
                    .orElseThrow(() -> new OrderNotFoundException(
                            String.format("No existe una orden con id '%s'.", orderId),
                            MarketException.params("orderId", orderId)));

            order.transitionTo(OrderStatus.HOLD_REQUESTED);

            if (order.getOrderRef() == null) {
                UUID orderRef = UUID.randomUUID();
                orderRepository.assignMissingOrderRef(orderId, orderRef);
                order.setOrderRef(orderRef);
            }

            String holdOrderId = order.bankOrderId();

            BankHoldRequestDto request = order.getItemType() == ItemType.AI_CREDITS
                    ? aiCreditsHoldRequest(order, holdOrderId)
                    : new BankHoldRequestDto(holdOrderId, order.getStudentId(), order.getCourseId(), ORDER_TYPE,
                            order.getAppliedPrice(), null);
            bankHoldClient.requestHold(new SagaRouting(orderId, order.getStudentId(), order.getOrganizationId()), request);
        });
    }

    /**
     * Synchronous path (HTTP or mock): commits {@code HOLD_REQUESTED} in TX 1 without
     * writing to the outbox, invokes {@code createHold} outside of any transaction,
     * and applies the outcome in a subsequent transaction.
     *
     * @param orderId persisted order identifier
     */
    private void requestHoldSync(Long orderId) {
        OrderHoldCreateRequest createRequest = transactionTemplate.execute(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId)
                    .orElseThrow(() -> new OrderNotFoundException(
                            String.format("No existe una orden con id '%s'.", orderId),
                            MarketException.params("orderId", orderId)));

            order.transitionTo(OrderStatus.HOLD_REQUESTED);

            if (order.getOrderRef() == null) {
                UUID orderRef = UUID.randomUUID();
                orderRepository.assignMissingOrderRef(orderId, orderRef);
                order.setOrderRef(orderRef);
            }

            UUID requestId = syncSupport().getIdempotencyKeyGenerator()
                    .deriveCreateRequestId(order.getOrderRef());

            String offerRef = null;
            Integer creditsQuantity = null;
            if (order.getItemType() == ItemType.AI_CREDITS) {
                AiCreditOrderEntity aiCreditOrder = Optional.ofNullable(aiCreditService())
                        .flatMap(service -> service.findByLlmOrderId(order.getOrderRef()))
                        .orElseThrow(() -> new IllegalStateException(
                                "AI credits order " + order.getId() + " has no persisted AI credit order"));
                offerRef = aiCreditOrder.getOfferRef();
                creditsQuantity = aiCreditOrder.getCreditsQuantity();
            }

            return new OrderHoldCreateRequest(
                    order.getOrganizationId(),
                    order.getCourseId(),
                    requestId,
                    order.getStudentId(),
                    order.getOrderRef(),
                    ORDER_TYPE,
                    order.getAppliedPrice(),
                    offerRef,
                    creditsQuantity);
        });

        OrderHoldResult result = syncSupport().getClient().createHold(createRequest);

        if (result instanceof OrderHoldResult.Granted granted) {
            // The provisioning hop (and confirmHold for lives and AI credits) runs off the
            // request thread, so the purchase POST only waits for createHold.
            applyHoldResult(orderId,
                    new BankHoldResultDto.Granted(null, granted.holdId().toString(), granted.expiresAt()));
            provisionTrigger().requestProvision(orderId);
        } else if (result instanceof OrderHoldResult.Rejected rejected) {
            applyHoldResult(orderId, new BankHoldResultDto.Rejected(rejected.reason(), rejected.message()));
        } else if (result instanceof OrderHoldResult.Unknown) {
            LOGGER.warn("Order hold creation resulted in UNKNOWN outcome for orderId={}; "
                    + "leaving order in HOLD_REQUESTED", orderId);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldGranted(Long orderId, String correlationId, String holdId, Instant expiresAt) {
        applyHoldResult(orderId, new BankHoldResultDto.Granted(correlationId, holdId, expiresAt));
        provisionService().requestProvision(orderId);
    }

    /**
     * Builds the hold of an AI credits order (store purchase or chest prize)
     * with its purchase reference (B8, tpi-llm#416 option B): {@code offer_id}
     * and {@code credits_quantity} come from the persisted AI credit order,
     * the same terms reserved in LLM, never recomputed from the editable
     * offer. Fails closed when that order is missing, so no unverifiable AI
     * credits hold is ever requested.
     *
     * @param order the AI credits order
     * @param holdOrderId external order identifier of the hold
     * @return the hold request carrying the purchase reference
     * @throws IllegalStateException if the AI credit order is not persisted
     */
    private BankHoldRequestDto aiCreditsHoldRequest(OrderEntity order, String holdOrderId) {
        AiCreditOrderEntity aiCreditOrder = Optional.ofNullable(aiCreditService())
                .flatMap(service -> service.findByLlmOrderId(order.getOrderRef()))
                .orElseThrow(() -> new IllegalStateException(
                        "AI credits order " + order.getId() + " has no persisted AI credit order"));
        return new BankHoldRequestDto(holdOrderId, order.getStudentId(), order.getCourseId(), ORDER_TYPE,
                order.getAppliedPrice(), null, aiCreditOrder.getOfferRef(), aiCreditOrder.getCreditsQuantity());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldResult(Long orderId, BankHoldResultDto result) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId)
                    .orElse(null);
            if (order == null) {
                LOGGER.warn("Ignoring hold result/expiry for orderId={}: order not found", orderId);
                return;
            }
            if (order.getStatus() == OrderStatus.CANCELLED
                    && order.getCancellationReason() == OrderCancellationReason.CANCELLED_BY_STUDENT) {
                handleLateHoldResultOnStudentCancelled(orderId, order, result);
                return;
            }
            if (order.getStatus() == OrderStatus.EXPIRED) {
                handleLateHoldResultOnExpired(orderId, order, result);
                return;
            }
            if (order.getStatus() != OrderStatus.HOLD_REQUESTED) {
                LOGGER.warn("Ignoring hold result/expiry for orderId={}: order is at {} instead of {}",
                        orderId, order.getStatus(), OrderStatus.HOLD_REQUESTED);
                return;
            }

            applyHoldRequestedResult(orderId, order, result);
        });
    }

    /**
     * Applies the Banco hold result to an order confirmed to be at
     * {@code HOLD_REQUESTED}.
     *
     * @param orderId persisted order identifier
     * @param order persisted order entity
     * @param result Banco hold answer
     */
    private void applyHoldRequestedResult(Long orderId, OrderEntity order, BankHoldResultDto result) {
        if (result instanceof BankHoldResultDto.Granted granted) {
            order.setHoldId(granted.holdId());
            order.setHoldExpiresAt(granted.expiresAt() == null
                    ? null
                    : LocalDateTime.ofInstant(granted.expiresAt(), ZoneOffset.UTC));
            order.setHoldGrantedAt(LocalDateTime.now());
            order.transitionTo(OrderStatus.HOLD_GRANTED);
        } else if (result instanceof BankHoldResultDto.Rejected rejected) {
            applyRejection(orderId, order, rejected);
        }
    }

    /**
     * Handles late Banco hold results on an order that was cancelled
     * by the student while in {@code HOLD_REQUESTED} (US-9733 T06).
     *
     * @param orderId persisted order identifier
     * @param order persisted order entity
     * @param result Banco hold answer
     */
    private void handleLateHoldResultOnStudentCancelled(
            Long orderId, OrderEntity order, BankHoldResultDto result) {
        if (result instanceof BankHoldResultDto.Granted granted) {
            if (order.getHoldId() == null) {
                recordAndReleaseLateHold(orderId, order, granted);
                LOGGER.info("Order was cancelled by student while in HOLD_REQUESTED; "
                        + "releasing late hold: orderId={}, holdId={}",
                        orderId, granted.holdId());
            } else {
                LOGGER.info("Ignoring duplicate late HOLD_GRANTED for student-cancelled "
                        + "orderId={}; holdId={} already recorded",
                        orderId, order.getHoldId());
            }
        } else {
            LOGGER.info("Ignoring late hold rejection for student-cancelled orderId={}", orderId);
        }
    }

    /**
     * Records a hold Banco granted after the order stopped waiting for it and
     * asks Banco to release it, since the purchase will not complete.
     *
     * @param orderId persisted order identifier
     * @param order persisted order entity, still without a hold
     * @param granted late Banco grant
     */
    private void recordAndReleaseLateHold(Long orderId, OrderEntity order, BankHoldResultDto.Granted granted) {
        order.setHoldId(granted.holdId());
        if (granted.expiresAt() != null) {
            order.setHoldExpiresAt(LocalDateTime.ofInstant(
                    granted.expiresAt(), ZoneOffset.UTC));
        }
        bankHoldClient.releaseHold(
                new SagaRouting(orderId, order.getStudentId(), order.getOrganizationId()),
                new BankHoldReleaseRequestDto(null, granted.holdId(),
                        BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
    }

    /**
     * Handles late Banco hold results on an order that expired
     * while in {@code HOLD_REQUESTED} (US-10510).
     *
     * @param orderId persisted order identifier
     * @param order persisted order entity
     * @param result Banco hold answer
     */
    private void handleLateHoldResultOnExpired(
            Long orderId, OrderEntity order, BankHoldResultDto result) {
        if (result instanceof BankHoldResultDto.Granted granted) {
            if (order.getHoldId() == null) {
                recordAndReleaseLateHold(orderId, order, granted);
                LOGGER.info("Order was expired while in HOLD_REQUESTED; "
                        + "releasing late hold: orderId={}, holdId={}",
                        orderId, granted.holdId());
            } else {
                LOGGER.info("Ignoring duplicate late HOLD_GRANTED for expired "
                        + "orderId={}; holdId={} already recorded",
                        orderId, order.getHoldId());
            }
        } else {
            LOGGER.info("Ignoring late hold rejection for expired orderId={}", orderId);
        }
    }

    /**
     * Applies a {@code Rejected} Banco answer (HD4/HD5, DEC-009, US-5193 T07):
     * only {@code INSUFFICIENT_FUNDS} (wire code {@code INSUFFICIENT_BALANCE})
     * transitions to {@code REJECTED_INSUFFICIENT_FUNDS}; every other reason
     * transitions to {@code REJECTED} and records its typed cause on the order.
     * An unrecognized, null, or blank wire code falls back to
     * {@link OrderRejectionReason#PROVISION_FAILED} with a warning log.
     *
     * @param orderId persisted order identifier, for logging
     * @param order the reloaded order, guarded to be at {@code HOLD_REQUESTED}
     * @param rejected Banco's rejection answer
     */
    private void applyRejection(Long orderId, OrderEntity order, BankHoldResultDto.Rejected rejected) {
        String reason = rejected.reason();
        OrderRejectionReason typedReason = OrderRejectionReason.fromWireCode(reason);
        if (typedReason == OrderRejectionReason.PROVISION_FAILED) {
            LOGGER.warn("Unrecognized or missing Banco rejection reason='{}' for orderId={}; "
                    + "falling back to PROVISION_FAILED", reason, orderId);
        }
        order.reject(typedReason);
        closureEffects().closeUnsuccessfully(order);
        if (order.getItemType() == ItemType.AI_CREDITS && aiCreditService() != null) {
            aiCreditService().scheduleCancellation(order.getOrderRef(), order.getHoldId());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void expireHold(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.HOLD_REQUESTED);
            if (order == null) {
                return;
            }
            order.transitionTo(OrderStatus.EXPIRED);
            closureEffects().closeUnsuccessfully(order);
            if (order.getItemType() == ItemType.AI_CREDITS && aiCreditService() != null) {
                aiCreditService().scheduleCancellation(order.getOrderRef(), order.getHoldId());
            }
            LOGGER.info("Order expired while in HOLD_REQUESTED: orderId={}", orderId);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void expireGrantedHold(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.HOLD_GRANTED);
            if (order == null) {
                return;
            }
            order.transitionTo(OrderStatus.EXPIRED);
            closureEffects().closeUnsuccessfully(order);
            if (order.getItemType() == ItemType.AI_CREDITS && aiCreditService() != null) {
                aiCreditService().scheduleCancellation(order.getOrderRef(), order.getHoldId());
            }
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void applyHoldExpired(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
            if (order != null && isActiveItemPurchase(order)) {
                rollbackService().rollbackAfterHoldRelease(orderId,
                        OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                return;
            }
            expireHold(orderId);
            expireGrantedHold(orderId);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void cancelReleasedHold(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
            if (order == null) {
                LOGGER.warn("Ignoring hold release for orderId={}: order not found", orderId);
                return;
            }
            if (isActiveItemPurchase(order)) {
                rollbackService().rollbackAfterHoldRelease(orderId,
                        OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                return;
            }
            OrderStatus currentStatus = order.getStatus();
            switch (currentStatus) {
                case HOLD_GRANTED -> {
                    order.transitionTo(OrderStatus.EXPIRED);
                    closureEffects().closeUnsuccessfully(order);
                    if (order.getItemType() == ItemType.AI_CREDITS && aiCreditService() != null) {
                        aiCreditService().scheduleCancellation(order.getOrderRef(), order.getHoldId());
                    }
                    LOGGER.info("Order expired after hold release in HOLD_GRANTED: orderId={}, holdId={}",
                            orderId, order.getHoldId());
                }
                case ITEM_PROVISION_REQUESTED -> {
                    order.cancel(OrderCancellationReason.ITEM_PROVISION_FAILED);
                    closureEffects().closeUnsuccessfully(order);
                    if (order.getItemType() == ItemType.AI_CREDITS && aiCreditService() != null) {
                        aiCreditService().scheduleCancellation(order.getOrderRef(), order.getHoldId());
                    }
                    LOGGER.info("Order cancelled after hold release in ITEM_PROVISION_REQUESTED: orderId={}, holdId={}",
                            orderId, order.getHoldId());
                }
                case ITEM_PROVISIONED -> {
                    LOGGER.warn("Hold released while order in ITEM_PROVISIONED; "
                            + "leaving confirmation and reconciliation to resolve: "
                            + "orderId={}, holdId={}", orderId, order.getHoldId());
                }
                default -> LOGGER.info("Ignoring hold release for orderId={}: order is already in state {}",
                        orderId, currentStatus);
            }
        });
    }

    /**
     * Identifies the two compensatable item states, excluding LIFE and a
     * chest order that drew coins: neither delivers anything before the
     * charge (DEC-007, DEC-034), and the coins order has no offer to read.
     *
     * @param order guarded persisted order
     * @return whether full item compensation applies
     */
    private boolean isActiveItemPurchase(OrderEntity order) {
        if (order.isChestPostChargePrize()) {
            return false;
        }
        // Lives, AI credits and robot skins have no Accounting item.
        boolean confirmedWithoutAccountingItem = order.getItemType() == ItemType.LIFE
                || order.getItemType() == ItemType.ROBOT_SKIN
                || order.getItemType() == ItemType.AI_CREDITS
                || (order.getItemType() == null
                && offerRepo().findById(order.getOfferId())
                .map(offer -> offer.getItemType() == ItemType.LIFE
                        || offer.getItemType() == ItemType.ROBOT_SKIN
                        || offer.getItemType() == ItemType.AI_CREDITS).orElse(false));
        return !confirmedWithoutAccountingItem
                && (order.getStatus() == OrderStatus.ITEM_PROVISION_REQUESTED
                || order.getStatus() == OrderStatus.ITEM_PROVISIONED);
    }

    /**
     * Reloads the order and applies the HD4 guard, generalized to an
     * arbitrary expected status (change 4, mirroring
     * {@code OrderItemProvisionServiceImpl.loadGuarded}): a missing order,
     * or one not currently at {@code expected}, is logged and ignored
     * rather than thrown, keeping every caller idempotent against late or
     * duplicate results.
     *
     * @param orderId persisted order identifier
     * @param expected the state the order must currently be at
     * @return the reloaded order when the guard passes, or {@code null}
     *     when the caller must no-op
     */
    private OrderEntity loadGuarded(Long orderId, OrderStatus expected) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null) {
            LOGGER.warn("Ignoring hold result/expiry for orderId={}: order not found", orderId);
            return null;
        }
        if (order.getStatus() != expected) {
            LOGGER.warn("Ignoring hold result/expiry for orderId={}: order is at {} instead of {}",
                    orderId, order.getStatus(), expected);
            return null;
        }
        return order;
    }
}
