package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.OrderConfirmationPublishSettings;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.dtos.events.ChestRewardCreditPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ChestXpCreditPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link OrderConfirmationService} (US-138 T05, the pivot
 * step of the purchase saga; US-138 T07, design D1/KD12). {@link #confirmOrder}
 * is now a single transaction: it guards the order at
 * {@code ITEM_PROVISIONED} and writes the fire-and-forget
 * {@code HOLD_CONFIRM_REQUESTED} outbox command, in the same transaction.
 * The in-thread bounded retry, backoff, and {@code attemptConfirm} are
 * removed entirely (design "Drop the retry, backoff and attemptConfirm"):
 * the outbox relay's own retry/redelivery replaces them (proposal §3.3).
 * {@link #reconcileHoldStatus(Long)} is the new public seam
 * {@code AccountingHoldEventHandler} calls as a post-commit action when
 * Banco answers {@code HOLD_REJECTED} to a confirm command, for any reason
 * (KD12 revised).
 *
 * <p>Collaborators are bundled behind {@link OrderConfirmationPublishSettings}
 * (US-138 T07 Slice S4) to stay under Checkstyle's 7-parameter cap. The
 * bundle also carries the purchase notice service (US-1051 T02).</p>
 */
@Service
public class OrderConfirmationServiceImpl implements OrderConfirmationService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OrderConfirmationServiceImpl.class);

    /**
     * Producing service identifier for outbound domain envelopes (DEC-008,
     * US-5193 T04).
     */
    private static final String PRODUCER = "market-service";

    /**
     * Domain event type published when a life purchase is confirmed (US-5899).
     */
    private static final String LIFE_PURCHASE_CONFIRMED_EVENT_TYPE = "LIFE_PURCHASE_CONFIRMED";

    /**
     * Event type asking Accounting to credit the coins a chest order drew
     * (DEC-034; provisional name until Accounting implements it).
     */
    static final String CHEST_REWARD_CREDIT_EVENT_TYPE = "CHEST_REWARD_CREDIT";

    /**
     * Event type asking Roadmap to credit the XP a chest order drew as the
     * {@code MARKET_CHEST} XP source (DEC-033; provisional name until Roadmap
     * implements it).
     */
    static final String CHEST_XP_CREDIT_EVENT_TYPE = "CHEST_XP_CREDIT";

    /**
     * Log of a chest credit skipped because its stored draw has no valid
     * amount: event type, order, draw, amount field and its value.
     */
    private static final String INVALID_DRAW_AMOUNT_LOG =
            "Skipping {} publish for orderId={}: drawId={} has invalid {}={}; manual reconciliation required";

    /**
     * Repository used to reload and persist the order across every transaction.
     */
    private final OrderRepository orderRepository;

    /**
     * Client used to issue the confirm command to Banco, as an outbox write
     * inside the guard-pass transaction (US-138 T07, D1).
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Client used for the single post-rejection status query, with no active
     * transaction and no retry of its own (D6, CD10).
     */
    private final PurchaseReconciliationSupport reconciliationSupport;

    /**
     * Port used to publish {@code LIFE_PURCHASE_CONFIRMED} for life purchases
     * inside the same transaction as the {@code CONFIRMED} transition. The
     * {@code PURCHASE_CONFIRMED} notice goes through the bundled
     * {@code PurchaseNoticeService} (US-1051 T02).
     */
    private final OrderEventPublisher orderEventPublisher;

    /**
     * Repository used to read the purchased offer's catalog fields.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Programmatic transaction boundary: a distinct transaction per
     * {@code execute}/{@code executeWithoutResult} call.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Bundles the externalized topic configuration, life purchase metrics
     * and purchase notice service into a single constructor parameter
     * (US-138 T07 Slice S4, US-1051 T02), keeping this class under
     * Checkstyle's 7-parameter cap; see {@link OrderConfirmationPublishSettings}.
     */
    private final OrderConfirmationPublishSettings publishSettings;

    /**
     * Builds the service with its collaborators and the bundled publish
     * settings.
     *
     * @param repository repository used to reload and persist the order
     * @param holdClient client used to issue the confirm command to Banco
     * @param queryClient client used for the single post-rejection status
     *                    query
     * @param eventPublisher port used to publish
     *                       {@code LIFE_PURCHASE_CONFIRMED}
     * @param catalogOfferRepository repository used to read the purchased
     *                               offer's catalog fields
     * @param template programmatic transaction boundary
     * @param settings bundled topic configuration and life purchase metrics
     */
    public OrderConfirmationServiceImpl(OrderRepository repository,
            BankHoldClient holdClient,
            PurchaseReconciliationSupport queryClient,
            OrderEventPublisher eventPublisher,
            CourseCatalogOfferRepository catalogOfferRepository,
            TransactionTemplate template,
            OrderConfirmationPublishSettings settings) {
        this.orderRepository = repository;
        this.bankHoldClient = holdClient;
        this.reconciliationSupport = queryClient;
        this.orderEventPublisher = eventPublisher;
        this.offerRepository = catalogOfferRepository;
        this.transactionTemplate = template;
        this.publishSettings = settings;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void confirmOrder(Long orderId) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.ITEM_PROVISIONED) {
            return;
        }

        if (order.getItemType() == ItemType.AI_CREDITS
                && publishSettings.getAiCreditOrderService() != null
                && publishSettings.getAiCreditOrderRepository() != null) {
            var aiCreditOrder = publishSettings.getAiCreditOrderRepository()
                    .findByLlmOrderId(order.getOrderRef()).orElse(null);
            if (aiCreditOrder != null && !publishSettings.getAiCreditOrderService().isDeliverable(aiCreditOrder)) {
                LOGGER.warn("AI credit order capacity pool is restricted or closed; cancelling orderId={}", orderId);
                reconciliationSupport.rollback(orderId);
                publishSettings.getAiCreditOrderService().requestCancellation(order.getOrderRef(), order.getHoldId());
                return;
            }
        }

        if (publishSettings != null && publishSettings.getSyncSupport() != null
                && publishSettings.getSyncSupport().isSync()) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("confirmOrder called while a transaction is active for orderId="
                        + orderId + "; with a synchronous hold transport it must run after commit");
            }
            confirmOrderSync(orderId);
            return;
        }

        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity guarded = loadGuarded(orderId, OrderStatus.ITEM_PROVISIONED);
            if (guarded == null) {
                return;
            }
            BankHoldConfirmRequestDto request = new BankHoldConfirmRequestDto(null, guarded.getHoldId());
            bankHoldClient.confirmHold(new SagaRouting(orderId, guarded.getStudentId(), guarded.getOrganizationId()), request);
        });
    }

    /**
     * Confirms the hold synchronously (HTTP or mock transport)
     * outside of any database transaction.
     *
     * @param orderId persisted order identifier
     */
    private void confirmOrderSync(Long orderId) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.ITEM_PROVISIONED) {
            return;
        }

        if (order.getOrderRef() == null) {
            UUID orderRef = UUID.randomUUID();
            orderRepository.assignMissingOrderRef(orderId, orderRef);
            order.setOrderRef(orderRef);
        }

        UUID requestId = publishSettings.getSyncSupport().getIdempotencyKeyGenerator()
                .deriveConfirmRequestId(order.getOrderRef());

        UUID holdUuid;
        try {
            holdUuid = UUID.fromString(order.getHoldId());
        } catch (IllegalArgumentException | NullPointerException ex) {
            LOGGER.warn("Order holdId is not a valid UUID: orderId={}, holdId={}; triggering status reconciliation",
                    orderId, order.getHoldId());
            reconcileHoldStatus(orderId);
            return;
        }

        OrderHoldConfirmRequest request = new OrderHoldConfirmRequest(
                order.getOrganizationId(),
                holdUuid,
                requestId,
                null);

        OrderHoldResult result = publishSettings.getSyncSupport().getClient().confirmHold(request);

        if (result instanceof OrderHoldResult.Confirmed confirmed) {
            applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(confirmed.amount()));
        } else if (result instanceof OrderHoldResult.Rejected rejected) {
            if (!"INVALID_HOLD_STATE".equals(rejected.reason())) {
                LOGGER.warn("HOLD_REJECTED answering a confirm command with an unexpected reason: "
                        + "orderId={}, reason={}", orderId, rejected.reason());
            }
            reconcileHoldStatus(orderId);
        } else if (result instanceof OrderHoldResult.Unknown) {
            LOGGER.warn("Order hold confirmation resulted in UNKNOWN outcome for orderId={}; "
                    + "triggering status reconciliation", orderId);
            reconcileHoldStatus(orderId);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Always writes the {@code PURCHASE_CONFIRMED} notice (US-1051 T02,
     * amount taken from the order's applied price; a different amount
     * debited by Accounting is logged as {@code WARN} for reconciliation),
     * then at most one item event in this same transaction:</p>
     * <ul>
     *   <li>LIFE (US-5899): {@code LIFE_PURCHASE_CONFIRMED} on
     *   {@code market.events}; never {@code ITEM_CONFIRMED}.</li>
     *   <li>Other item types (US-7697 T01): nothing more here; their
     *   {@code ITEM_CONFIRMED} was published after {@code HOLD_CREATED}.</li>
     *   <li>Skipped: a missing offer, or a life offer with a null or
     *   non-positive {@code livesGranted}, still confirms the order, logs an
     *   {@code ERROR} and increments the {@link LifePurchaseMetrics} counter.</li>
     * </ul>
     * <p>The offer is only read when a path may need it (issue #81).</p>
     */
    @Override
    public void applyConfirmResult(Long orderId, BankHoldConfirmResultDto result) {
        if (!(result instanceof BankHoldConfirmResultDto.Confirmed confirmed)) {
            LOGGER.warn("Ignoring non-Confirmed result for orderId={}: {}", orderId, result);
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISIONED);
            if (order == null) {
                return;
            }
            order.transitionTo(OrderStatus.CONFIRMED);
            if (order.getOrderKind() != OrderKind.CHEST
                    && offerRepository.incrementUnitsSold(order.getOfferId()) == 0) {
                LOGGER.warn("Confirmed order {} but no offer {} was updated; reconcile its sales counter",
                        orderId, order.getOfferId());
            }
            warnIfDebitDiffers(order, confirmed);
            publishSettings.getPurchaseNoticeService().noticeConfirmed(order);
            if (mayPublishItemEvent(order)) {
                publishItemEvent(order);
            }
        });

        OrderEntity confirmedOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (confirmedOrder != null && confirmedOrder.getItemType() == ItemType.AI_CREDITS
                && confirmedOrder.getStatus() == OrderStatus.CONFIRMED
                && publishSettings.getAiCreditOrderService() != null) {
            // Scheduled, not delivered inline: this runs on the Kafka
            // listener thread, where the LLM call would stall every other
            // accounting event; AiCreditDeliveryJob delivers it next tick.
            publishSettings.getAiCreditOrderService().scheduleDelivery(
                    confirmedOrder.getOrderRef(), confirmedOrder.getHoldId(),
                    chargeOf(confirmedOrder, confirmed));
        }
    }

    /**
     * What Accounting charged for a confirmed AI credits order
     * (tpi-market#375): the hold {@code order_id} and the debit Accounting
     * reported, or the applied price when the confirmation carries none.
     *
     * @param order the confirmed order
     * @param confirmed Accounting's confirmed answer
     * @return the charge, or {@code null} when no positive amount is known
     */
    static AiCreditCharge chargeOf(OrderEntity order, BankHoldConfirmResultDto.Confirmed confirmed) {
        BigDecimal debited = confirmed == null ? null : confirmed.amountDebited();
        BigDecimal amount = debited != null && debited.signum() > 0 ? debited : order.getAppliedPrice();
        if (amount == null || amount.signum() <= 0) {
            LOGGER.warn("AI credits order {} confirmed without a positive charge; a refund would need it",
                    order.getId());
            return null;
        }
        return new AiCreditCharge(order.bankOrderId(), amount);
    }

    /**
     * Logs a {@code WARN} when Accounting reports a debited amount that
     * differs from the order's applied price (US-1051 T02): the purchase
     * notice always reports the applied price, so a mismatch is left for
     * manual reconciliation instead of changing the notice. A missing
     * amount (a reconciled confirmation may not carry one) is not compared.
     *
     * @param order the order that just transitioned to {@code CONFIRMED}
     * @param confirmed Accounting's confirmed answer
     */
    private void warnIfDebitDiffers(OrderEntity order, BankHoldConfirmResultDto.Confirmed confirmed) {
        BigDecimal debited = confirmed.amountDebited();
        if (debited != null && debited.compareTo(order.getAppliedPrice()) != 0) {
            LOGGER.warn("Accounting debited {} for orderId={} but its applied price is {}; "
                    + "the purchase notice reports the applied price, reconcile manually",
                    debited, order.getId(), order.getAppliedPrice());
        }
    }

    /**
     * Tells whether the order may need an item event, and therefore the
     * offer (issue #81). Only a known non-life item type is certain to
     * publish nothing; an order without an item type snapshot (created
     * before the column existed) is resolved by reading the offer, and a
     * chest order without one drew coins and publishes their credit.
     *
     * @param order the order that just transitioned to {@code CONFIRMED}
     * @return {@code false} when no item event can be published
     */
    private boolean mayPublishItemEvent(OrderEntity order) {
        ItemType itemType = order.getItemType();
        return itemType == null || itemType == ItemType.LIFE;
    }

    /**
     * Reads the purchased offer and publishes the matching item event:
     * {@code LIFE_PURCHASE_CONFIRMED} for a life, or nothing (logged and counted)
     * when the offer no longer exists. Non-life item provisioning is handled
     * during the provision step (Proposal C, US-5193 T05).
     *
     * @param order the order that just transitioned to {@code CONFIRMED}
     */
    private void publishItemEvent(OrderEntity order) {
        if (order.getOrderKind() == OrderKind.CHEST) {
            publishChestPrizeEvent(order);
            return;
        }
        Optional<CourseCatalogOfferEntity> offer = offerRepository.findById(order.getOfferId());
        if (offer.isEmpty()) {
            LOGGER.error("Skipping item event publish for orderId={}: offerId={} not found; "
                    + "manual reconciliation required", order.getId(), order.getOfferId());
            publishSettings.getLifePurchaseMetrics().recordOfferNotFound();
        } else if (offer.get().getItemType() == ItemType.LIFE) {
            OrderOfferGuard.requireSameOrganization(order, offer.get());
            publishLifePurchaseConfirmed(order, offer.get().getLivesGranted(), "offerId=" + offer.get().getId());
        }
    }

    /**
     * Publishes the item event of a chest order from its stored draw
     * (US-12004 T04, DEC-007, DEC-033, DEC-034): {@code CHEST_REWARD_CREDIT}
     * with the amount for a coins prize, {@code CHEST_XP_CREDIT} with the
     * amount for an XP prize, {@code LIFE_PURCHASE_CONFIRMED} with the lives
     * of the copy for a life prize, and nothing for equipment, already
     * delivered before the charge. A missing draw is logged and counted, as
     * a missing offer.
     *
     * @param order the chest order that just transitioned to {@code CONFIRMED}
     */
    private void publishChestPrizeEvent(OrderEntity order) {
        Optional<ChestOrderDrawEntity> draw = publishSettings.getChestOrderPrizes().drawOf(order);
        if (draw.isEmpty()) {
            LOGGER.error("Skipping item event publish for orderId={}: chest draw not found; "
                    + "manual reconciliation required", order.getId());
            publishSettings.getLifePurchaseMetrics().recordOfferNotFound();
        } else if (draw.get().isCoins()) {
            publishChestRewardCredit(order, draw.get());
        } else if (draw.get().isXp()) {
            publishChestXpCredit(order, draw.get());
        } else if (draw.get().getItemSnapshot().getItemType() == ItemType.LIFE) {
            publishLifePurchaseConfirmed(order, draw.get().getItemSnapshot().getLivesGranted(),
                    "drawId=" + draw.get().getId());
        }
    }

    /**
     * Builds and publishes the {@code LIFE_PURCHASE_CONFIRMED} payload for the
     * just-confirmed life order (US-5899). Only called when the purchased
     * offer's item type is {@link ItemType#LIFE}, inside the active
     * transaction that transitioned the order to {@code CONFIRMED} (only
     * after {@code HOLD_CONFIRMED}). {@code orderId} and {@code courseId} are
     * the ones its {@code HOLD_CREATE_REQUESTED} carried (US-6268 T03).
     *
     * <p>The bank has already committed the debit when this runs, so an
     * invalid {@code livesGranted} (offers are validated on creation, so only
     * corrupted data) must not roll the transaction back: the order is still
     * confirmed, the event is skipped, an error with the {@code orderId} is
     * logged for manual reconciliation and the
     * {@link LifePurchaseMetrics#EVENT_SKIPPED_METRIC} counter is incremented
     * after commit, so an alert fires.</p>
     *
     * @param order the order that just transitioned to {@code CONFIRMED}
     * @param quantity lives of the purchased offer or of the chest prize copy
     * @param source what the lives came from, for the log
     */
    private void publishLifePurchaseConfirmed(OrderEntity order, Integer quantity, String source) {
        if (quantity == null || quantity < 1) {
            LOGGER.error("Skipping LIFE_PURCHASE_CONFIRMED publish for orderId={}: {} has invalid "
                    + "livesGranted={}; manual reconciliation required", order.getId(), source, quantity);
            publishSettings.getLifePurchaseMetrics().recordInvalidLivesGranted();
            return;
        }
        LifePurchaseConfirmedPayloadDto payload = new LifePurchaseConfirmedPayloadDto(
                order.getStudentId(),
                order.getCourseId(),
                order.bankOrderId(),
                quantity,
                order.getId());
        EventEnvelope<LifePurchaseConfirmedPayloadDto> envelope =
                EventEnvelope.of(LIFE_PURCHASE_CONFIRMED_EVENT_TYPE, resolveProducer(), payload);
        orderEventPublisher.publishForOrder(publishSettings.getMessagingProperties().getTopics().getMarketEvents(),
                order.getOrganizationId(), envelope);
    }

    /**
     * Builds and publishes {@code CHEST_REWARD_CREDIT} for a chest order that
     * drew coins (DEC-034), inside the transaction that moved it to
     * {@code CONFIRMED}, so only after {@code HOLD_CONFIRMED} debited the
     * chest price. Market never waits for Accounting's answer. A draw whose
     * amount is missing or out of range (only data written by hand) is not
     * published and is logged for manual reconciliation, like a life with an
     * invalid {@code livesGranted}.
     *
     * @param order the chest order that just transitioned to {@code CONFIRMED}
     * @param draw its stored coins draw
     */
    private void publishChestRewardCredit(OrderEntity order, ChestOrderDrawEntity draw) {
        Integer amount = draw.getCoinAmount();
        if (amount == null || amount < 1 || amount > ChestLimits.MAX_COIN_PRIZE) {
            LOGGER.error(INVALID_DRAW_AMOUNT_LOG, CHEST_REWARD_CREDIT_EVENT_TYPE, order.getId(), draw.getId(),
                    "coinAmount", amount);
            return;
        }
        ChestRewardCreditPayloadDto payload = new ChestRewardCreditPayloadDto(
                order.getStudentId(),
                order.getCourseId(),
                order.bankOrderId(),
                amount,
                order.getId());
        EventEnvelope<ChestRewardCreditPayloadDto> envelope =
                EventEnvelope.of(CHEST_REWARD_CREDIT_EVENT_TYPE, resolveProducer(), payload);
        orderEventPublisher.publishForOrder(publishSettings.getMessagingProperties().getTopics().getMarketEvents(),
                order.getOrganizationId(), envelope);
    }

    /**
     * Builds and publishes {@code CHEST_XP_CREDIT} for a chest order that
     * drew XP (DEC-033), inside the transaction that moved it to
     * {@code CONFIRMED}, so only after the chest price was debited. Market
     * never waits for Roadmap: there is no answer event. A draw whose amount
     * is missing or out of range (only data written by hand) is not published
     * and is logged for manual reconciliation, like a coins draw. So is an
     * order whose course or student is not a UUID, which Roadmap would send
     * to its DLT: the purchase already rejects it, so only an order placed
     * before that check gets here.
     *
     * @param order the chest order that just transitioned to {@code CONFIRMED}
     * @param draw its stored XP draw
     */
    private void publishChestXpCredit(OrderEntity order, ChestOrderDrawEntity draw) {
        Integer amount = draw.getXpAmount();
        if (amount == null || amount < 1 || amount > ChestLimits.MAX_XP_PRIZE) {
            LOGGER.error(INVALID_DRAW_AMOUNT_LOG, CHEST_XP_CREDIT_EVENT_TYPE, order.getId(), draw.getId(),
                    "xpAmount", amount);
            return;
        }
        if (!ExternalId.isUuid(order.getStudentId()) || !ExternalId.isUuid(order.getCourseId())) {
            LOGGER.error("Skipping {} publish for orderId={}: courseId={} or studentId={} is not a UUID; "
                            + "manual reconciliation required", CHEST_XP_CREDIT_EVENT_TYPE, order.getId(),
                    order.getCourseId(), order.getStudentId());
            return;
        }
        ChestXpCreditPayloadDto payload = new ChestXpCreditPayloadDto(
                order.getStudentId(),
                order.getCourseId(),
                order.bankOrderId(),
                amount,
                order.getId());
        EventEnvelope<ChestXpCreditPayloadDto> envelope =
                EventEnvelope.of(CHEST_XP_CREDIT_EVENT_TYPE, resolveProducer(), payload);
        orderEventPublisher.publishForOrder(publishSettings.getMessagingProperties().getTopics().getMarketEvents(),
                order.getOrganizationId(), envelope);
    }

    /**
     * Resolves the producer identity for outbound envelopes, favoring the
     * configured {@link MessagingProperties#getProducer()} and falling back
     * to {@link #PRODUCER}.
     *
     * @return the resolved producer identifier
     */
    private String resolveProducer() {
        if (publishSettings != null && publishSettings.getMessagingProperties() != null
                && publishSettings.getMessagingProperties().getProducer() != null) {
            return publishSettings.getMessagingProperties().getProducer();
        }
        return PRODUCER;
    }

    /**
     * Snapshot required to reject stale query outcomes.
     *
     * @param holdId hold identifier
     * @param expectedBankOrderId external order identifier
     * @param version persistent optimistic version
     * @param organizationId organization owning the persisted order
     */
    private record ReconcileTarget(String holdId, String expectedBankOrderId, Long version, UUID organizationId) {
    }

    /** {@inheritDoc} */
    @Override
    public void reconcileHoldStatus(Long orderId) {
        ReconcileTarget target = transactionTemplate.execute(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISIONED);
            if (order == null || order.getReviewReason() != null) {
                return null;
            }
            return new ReconcileTarget(order.getHoldId(), order.bankOrderId(), order.getVersion(),
                    order.getOrganizationId());
        });
        if (target == null) {
            return;
        }
        BankHoldStatusResponseDto response = reconciliationSupport.query(target.holdId(), target.organizationId());
        transactionTemplate.executeWithoutResult(status -> applyReconciliation(orderId, target, response));
    }

    /**
     * Applies only an outcome matching the original guarded snapshot.
     *
     * @param orderId persisted order identifier
     * @param target snapshot read before the network call
     * @param response Accounting response, possibly unresolved
     */
    private void applyReconciliation(Long orderId, ReconcileTarget target, BankHoldStatusResponseDto response) {
        OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISIONED);
        if (order == null || order.getReviewReason() != null
                || !Objects.equals(target.version(), order.getVersion())
                || !Objects.equals(target.holdId(), order.getHoldId())
                || !target.expectedBankOrderId().equals(order.bankOrderId())) {
            return;
        }
        if (response == null || response.status() == null
                || !Objects.equals(target.holdId(), response.holdId())
                || !target.expectedBankOrderId().equals(response.orderId())) {
            LOGGER.warn("Unresolved hold status or identity mismatch for orderId={}, holdId={}",
                    orderId, target.holdId());
            reconciliationSupport.unresolved(order);
            return;
        }
        if (isLifePurchase(order)) {
            applyLifeReconciliation(order, response);
            return;
        }
        Runnable outcome = switch (response.status()) {
            case COMMITTED -> () -> applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(response.amount()));
            case PENDING, RELEASED -> () -> reconciliationSupport.rollback(orderId);
            case UNKNOWN -> () -> reconciliationSupport.unresolved(order);
        };
        outcome.run();
    }

    /**
     * Resolves legacy item snapshots without changing the LIFE saga. A chest
     * order always has the snapshot, or none because it drew coins: it has
     * no offer to read, and coins follow the item reconciliation, whose
     * rollback revokes nothing for them.
     *
     * @param order guarded purchase
     * @return true only for a life offer or snapshot
     */
    private boolean isLifePurchase(OrderEntity order) {
        if (order.getItemType() != null || order.getOrderKind() == OrderKind.CHEST) {
            return order.getItemType() == ItemType.LIFE;
        }
        return offerRepository.findById(order.getOfferId())
                .map(offer -> offer.getItemType() == ItemType.LIFE).orElse(false);
    }

    /**
     * Preserves the existing LIFE reconciliation until its separate task.
     *
     * @param order freshly guarded order
     * @param response matched Accounting outcome
     */
    private void applyLifeReconciliation(OrderEntity order, BankHoldStatusResponseDto response) {
        Runnable outcome = switch (response.status()) {
            case COMMITTED -> () -> applyConfirmResult(order.getId(), new BankHoldConfirmResultDto.Confirmed(response.amount()));
            case RELEASED -> () -> {
                order.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
                LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error(
                        "LIFE hold released; legacy HOLD_NOT_SETTLED requires review: orderId={}", order.getId()));
            };
            case PENDING, UNKNOWN -> () -> reconciliationSupport.unresolved(order);
        };
        outcome.run();
    }

    /**
     * Reloads the order and applies the guard: a missing order, or one not
     * currently at {@code expected}, is logged and ignored rather than
     * thrown, keeping every seam idempotent against late or duplicate calls.
     *
     * @param orderId persisted order identifier
     * @param expected the state the order must currently be at
     * @return the reloaded order when the guard passes, or {@code null}
     *     when the caller must no-op
     */
    private OrderEntity loadGuarded(Long orderId, OrderStatus expected) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null) {
            LOGGER.warn("Ignoring confirmation operation for orderId={}: order not found", orderId);
            return null;
        }
        if (order.getStatus() != expected) {
            LOGGER.warn("Ignoring confirmation operation for orderId={}: order is at {} instead of {}",
                    orderId, order.getStatus(), expected);
            return null;
        }
        return order;
    }
}
