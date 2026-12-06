package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderAccessDeniedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.OrderStatusEventMapper;
import ar.edu.utn.frc.tup.p4.mappers.PurchaseOrderMapper;
import ar.edu.utn.frc.tup.p4.models.AiCreditOfferRef;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.OfferStockService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.PurchaseIdempotencyService;
import ar.edu.utn.frc.tup.p4.services.PurchaseOrderService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException;
import ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.services.RobotSkinService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link PurchaseOrderService}. Runs enrollment
 * validation (US-1036) with no active database transaction, then opens one
 * transaction, via {@link #transactionTemplate}, that gates the catalog
 * offer (AD4), snapshots the price (AD6/N3), and persists the order
 * (item 5 / FD4, reverses AD7): the remote enrollment call never holds a
 * pooled DB connection.
 */
@Service
@RequiredArgsConstructor
public class PurchaseOrderServiceImpl implements PurchaseOrderService {

    /**
     * Service performing pre-purchase enrollment validation.
     */
    private final PurchaseValidationService purchaseValidationService;

    /**
     * Repository used to resolve and gate the catalog offer.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Repository used to persist and look up orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Mapper owning the entity-to-response-DTO conversion.
     */
    private final PurchaseOrderMapper mapper;

    /**
     * Programmatic transaction boundary (item 5 / FD4, reverses AD7):
     * self-invocation-safe, unlike a {@code @Transactional} proxy method
     * called from within the same class.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Clock used to evaluate publication expiry deterministically.
     */
    private final Clock clock;

    /**
     * Runs the purchase at most once per idempotency key: replays a
     * matching retry, rejects a conflicting reuse (US-139 / Task-986).
     */
    private final PurchaseIdempotencyService purchaseIdempotencyService;

    /**
     * Saga step 1 (US-138 T03, HD2/HD3): requests the coin hold from Banco
     * for the just-persisted order and applies its answer.
     */
    private final OrderHoldService orderHoldService;

    /**
     * Mapper owning the SSE frame's rejection/expiry enrichment (US-138 T03
     * Slice 2, HD8). Used only by {@link #findOwnedOrder} and
     * {@link #findOrder}; {@link #createOrder}'s {@code 202} DTO keeps using
     * {@link #mapper} unchanged (D4).
     */
    private final OrderStatusEventMapper eventMapper;

    /**
     * Service reserving/releasing stock for finite-stock offers
     * (`sdd-verify` gap closure, US-138 T03 DoD). Invoked inside TX1, before
     * the order is persisted (item 8 / Phase 9).
     */
    private final OfferStockService offerStockService;

    /**
     * Rejects buying a TTL boost while its flag is off (US-7697 T01),
     * checked before any stock is reserved.
     */
    private final TtlBoostPolicy ttlBoostPolicy;

    /**
     * Current cohort cutoff (Task #9331 decision 19): one memoized
     * {@code GET /course-cohorts/{id}} per request, read before the row lock.
     */
    private final CohortCutoffResolver cohortCutoffResolver;

    /**
     * Gate requiring an enabled course market and a student of the order's
     * course before the owner reads its status stream.
     */
    private final StudentOrderAccessGate accessGate;

    /**
     * Service managing AI credit reservation and lifecycle (ai-credits-market T4).
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * Closure effects for rejected orders.
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Robot skin ownership: rejects buying a skin the student already has.
     */
    private final RobotSkinService robotSkinService;

    /**
     * Creates the robot skin offers of a course on the first purchase attempt.
     */
    private final RobotSkinOfferSeeder robotSkinOfferSeeder;

    /**
     * {@inheritDoc}
     */
    @Override
    public PurchaseOrderResponseDto createOrder(UUID organizationId, String courseId, String studentId,
                                                PurchaseOrderRequestDto request) {
        String normalizedStudentId = normalizeRequesterId(studentId);

        PurchaseIdempotencyContext ctx = new PurchaseIdempotencyContext(organizationId,
                request.getIdempotencyKey(), normalizedStudentId, courseId, request.getOfferId());

        return purchaseIdempotencyService.executeOnce(ctx,
                fingerprint -> {
                    purchaseValidationService.validateStudentCanPurchase(courseId, normalizedStudentId);
                    robotSkinOfferSeeder.ensureOffers(organizationId, courseId);
                    LocalDateTime cutoff = cohortCutoffResolver.currentCutoff(courseId);
                    validateLifeCapIfLifeOffer(organizationId, courseId, normalizedStudentId, request.getOfferId(), cutoff);
                    OrderEntity saved;
                    try {
                        saved = transactionTemplate.execute(
                                status -> placeOrder(organizationId, courseId, normalizedStudentId, request,
                                        fingerprint, cutoff));
                    } catch (RobotSkinAlreadyOwnedException owned) {
                        throw retryOfThePurchaseInFlight(organizationId, normalizedStudentId, request, owned);
                    }
                    if (saved.getItemType() == ItemType.AI_CREDITS) {
                        return handleAiCreditsPurchase(saved, organizationId, courseId, normalizedStudentId);
                    }
                    PurchaseOrderResponseDto response = mapper.toResponse(saved);
                    orderHoldService.requestHold(saved.getId());
                    return response;
                },
                mapper::toResponse);
    }

    /**
     * A skin refusal can be the same purchase seen twice: a double click or
     * a network retry with the same idempotency key finds the order of the
     * first request already in flight. Then it is not a repeated skin: the
     * idempotency service replays that order, as for any other item.
     *
     * @param organizationId organization of the caller
     * @param studentId the already-normalized requester id
     * @param request the purchase request
     * @param owned the refusal of the transaction already rolled back
     * @return the exception to throw: the key's concurrent purchase, or the refusal
     */
    private RuntimeException retryOfThePurchaseInFlight(UUID organizationId, String studentId,
            PurchaseOrderRequestDto request, RobotSkinAlreadyOwnedException owned) {
        boolean sameKey = orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(
                organizationId, request.getIdempotencyKey(), studentId).isPresent();
        return sameKey ? new ConcurrentPurchaseKeyException(request.getIdempotencyKey()) : owned;
    }

    /**
     * Handles AI credits reservation before hold is requested (ai-credits-market T4).
     *
     * @param saved order entity persisted in database
     * @param organizationId organization tenant identifier
     * @param courseId course code
     * @param studentId student identifier
     * @return response DTO for the created order
     */
    private PurchaseOrderResponseDto handleAiCreditsPurchase(OrderEntity saved, UUID organizationId,
                                                             String courseId, String studentId) {
        CourseCatalogOfferEntity offer = offerRepository.findById(saved.getOfferId()).orElse(null);
        UUID capacityPoolId = offer != null ? offer.getCapacityPoolId() : null;
        Integer creditsQty = offer != null ? offer.getCreditsQuantity() : null;

        if (capacityPoolId == null || creditsQty == null || creditsQty <= 0) {
            return rejectAiCreditsOrder(saved);
        }

        String offerRef = AiCreditOfferRef.of(saved.getOfferId());
        AiCreditReservationCommand cmd = new AiCreditReservationCommand(
                organizationId,
                courseId,
                studentId,
                saved.getOrderRef(),
                AiCreditSourceType.ORDER,
                String.valueOf(saved.getId()),
                offerRef,
                capacityPoolId,
                creditsQty
        );

        AiCreditOrderEntity aiCreditOrder = aiCreditOrderService.reserve(cmd);

        if (aiCreditOrder != null && aiCreditOrder.getReservationStatus() == AiCreditReservationStatus.RESERVED) {
            orderHoldService.requestHold(saved.getId());
            return mapper.toResponse(saved);
        }

        return rejectAiCreditsOrder(saved);
    }

    /**
     * Rejects an order due to AI credits unavailability without requesting a hold.
     *
     * @param saved order entity persisted in database
     * @return response DTO for the rejected order
     */
    private PurchaseOrderResponseDto rejectAiCreditsOrder(OrderEntity saved) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findById(saved.getId()).orElse(saved);
            order.reject(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
            orderClosureEffects.closeUnsuccessfully(order);
        });
        OrderEntity rejected = orderRepository.findById(saved.getId()).orElse(saved);
        return mapper.toResponse(rejected);
    }

    /**
     * Life-cap guard (US-6268 T02): for a life offer, checks PAR-12 against
     * Accounting before the order is persisted and the hold requested, so a
     * student at the cap is rejected with 422 and never charged. Runs with
     * no active database transaction, like the enrollment check. A missing,
     * inactive, expired or sold-out offer is left to {@link #placeOrder},
     * which answers 404/409 without calling Accounting.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param studentId the already-normalized requester id
     * @param offerId identifier of the requested offer
     * @param cutoff current cohort cutoff
     */
    private void validateLifeCapIfLifeOffer(UUID organizationId, String courseId, String studentId,
                                            Long offerId, LocalDateTime cutoff) {
        offerRepository.findIncludingLegacyByIdAndCourseId(organizationId, offerId, courseId)
                .filter(offer -> offer.getItemType() == ItemType.LIFE)
                .filter(offer -> isPurchasable(offer, cutoff))
                .ifPresent(offer -> purchaseValidationService.validateLifeCap(organizationId, courseId, studentId,
                        requestedLives(offer)));
    }

    /**
     * Tells whether an offer would pass {@link #placeOrder}'s gating, so the
     * life cap is only checked for an offer that can actually be bought.
     * Read only: the final-expiry decision is taken under the row lock.
     *
     * @param offer the offer
     * @param cutoff current cohort cutoff
     * @return {@code false} for an inactive, expired or sold-out offer
     */
    private boolean isPurchasable(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        boolean inStock = offer.getAvailableStock() == null || offer.getAvailableStock() > 0;
        return OfferPublicationAvailability.isAvailable(offer, cutoff, LocalDateTime.now(clock)) && inStock;
    }

    /**
     * Template of a robot skin offer, or {@code null} for any other type, so
     * the ownership check only looks at skins.
     *
     * @param offer the offer being bought
     * @return the template id of a skin offer, otherwise {@code null}
     */
    private static String skinTemplateOf(CourseCatalogOfferEntity offer) {
        return offer.getItemType() == ItemType.ROBOT_SKIN ? offer.getTemplateId() : null;
    }

    /**
     * Lives a life offer grants. A missing or non-positive value (only
     * corrupted data: offers are validated on creation) counts as one life.
     *
     * @param offer the life offer
     * @return the lives granted, at least 1
     */
    static int requestedLives(CourseCatalogOfferEntity offer) {
        Integer livesGranted = offer.getLivesGranted();
        return livesGranted == null || livesGranted < 1 ? 1 : livesGranted;
    }

    /**
     * Rejects (400) ids longer than Accounting's 36 characters (US-6268
     * T03), then runs the offer gating, price snapshot, and persistence
     * inside the transaction opened by {@link #transactionTemplate} (item 5 / FD4).
     * Private on purpose: it is only ever reached programmatically, never
     * through a self-invoked {@code @Transactional} proxy.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param studentId the already-normalized requester id
     * @param request validated request payload
     * @param fingerprint the purchase's SHA-256 content fingerprint (Task-986)
     * @param cutoff current cohort cutoff, read before the row lock
     * @return the persisted order entity
     */
    private OrderEntity placeOrder(UUID organizationId, String courseId, String studentId,
                                   PurchaseOrderRequestDto request, String fingerprint, LocalDateTime cutoff) {
        if (!ExternalId.fits(courseId) || !ExternalId.fits(studentId)) {
            throw new InvalidRequestException(ExternalId.fits(courseId) ? "studentId" : "courseId", String.format(
                    "El identificador del curso y el del alumno deben tener como máximo %d caracteres.",
                    ExternalId.MAX_LENGTH), MarketErrorCode.VALIDATION_TOO_LONG,
                    MarketException.params("max", ExternalId.MAX_LENGTH));
        }
        CourseCatalogOfferEntity offer = offerRepository.findForUpdate(organizationId, request.getOfferId(), courseId)
                .orElseThrow(() -> new CatalogOfferNotFoundException(
                        String.format("La oferta con id '%s' no existe en el curso '%s'.", request.getOfferId(), courseId),
                        MarketException.params("offerId", request.getOfferId(), "courseId", courseId)));

        if (!offer.isEffectivelyActive()) {
            throw new CatalogOfferInactiveException(
                    String.format("La oferta con id '%s' no está publicada actualmente.", offer.getId()),
                    MarketException.params("offerId", offer.getId()));
        }

        // Own deadline, stored or current cohort cutoff, or the final marker
        // (Task #9331), the same rule as OfferPublicationPolicy.evaluateExpiry
        // but read only: the throw rolls back (no order, stock or outbox), and
        // a successful purchase must not dirty the locked row before the
        // bulk stock update.
        if (OfferPublicationAvailability.isExpired(offer, cutoff, LocalDateTime.now(clock))) {
            throw new CatalogOfferExpiredException(
                    String.format("La oferta con id '%s' ha caducado.", offer.getId()),
                    MarketException.params("offerId", offer.getId()));
        }

        robotSkinService.requireNotOwnedNorInFlight(organizationId, studentId, skinTemplateOf(offer));
        ttlBoostPolicy.requirePurchasable(offer);

        purchaseValidationService.validateCapacityPool(offer);

        Optional<String> stockReservationId = offerStockService.reserveIfFinite(offer);

        BigDecimal appliedPrice = OrderEntity.normalizePrice(BigDecimal.valueOf(offer.getCoinPrice()));

        OrderEntity order = OrderEntity.builder()
                .organizationId(offer.getOrganizationId())
                .orderRef(UUID.randomUUID())
                .courseId(courseId)
                .studentId(studentId)
                .offerId(offer.getId())
                .itemType(offer.getItemType())
                .robotSkinTemplateId(skinTemplateOf(offer))
                .offerName(offer.getCustomName())
                .quantity(offer.unitsPerPurchase())
                .iconShape(offer.getIconShape())
                .iconVariant(offer.getIconVariant())
                .appliedPrice(appliedPrice)
                .status(OrderStatus.CREATED)
                .stockReservationId(stockReservationId.orElse(null))
                .idempotencyKey(request.getIdempotencyKey())
                .requestFingerprint(fingerprint)
                .deleted(false)
                .build();

        try {
            return orderRepository.save(order);
        } catch (DataIntegrityViolationException race) {
            // Same skin bought from two courses at once: the index wins one.
            if (order.getRobotSkinTemplateId() != null && ConstraintViolations.on(race,
                    OrderEntity.ROBOT_SKIN_PER_STUDENT_INDEX)) {
                throw new RobotSkinAlreadyOwnedException(RobotSkins
                        .skinIdOfTemplate(order.getRobotSkinTemplateId())
                        .orElse(null), race);
            }
            throw race;
        }
    }


    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public OrderStatusEventDto findOwnedOrder(UUID organizationId, Long orderId, String studentId) {
        OrderEntity order = orderRepository.findByOrganizationIdAndIdAndDeletedFalse(organizationId, orderId)
                .orElseThrow(() -> new OrderNotFoundException(
                        String.format("No existe una orden con id '%s'.", orderId),
                        MarketException.params("orderId", orderId)));

        String normalizedStudentId = normalizeRequesterId(studentId);
        if (!Objects.equals(order.getStudentId(), normalizedStudentId)) {
            throw new OrderAccessDeniedException(
                    String.format("La orden con id '%s' no pertenece al alumno solicitante.", orderId),
                    MarketException.params("orderId", orderId));
        }
        accessGate.require(order.getCourseId(), normalizedStudentId);

        return eventMapper.toEvent(order);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public OrderStatusEventDto findOrder(UUID organizationId, Long orderId) {
        OrderEntity order = orderRepository.findByOrganizationIdAndIdAndDeletedFalse(organizationId, orderId)
                .orElseThrow(() -> new OrderNotFoundException(
                        String.format("No existe una orden con id '%s'.", orderId),
                        MarketException.params("orderId", orderId)));

        return eventMapper.toEvent(order, true);
    }

    /**
     * Normalizes a requester id read from {@code X-User-Id} by trimming
     * leading/trailing whitespace (item 4 / FD3). No case folding: ids are
     * opaque, and folding case could merge two different principals into
     * one.
     *
     * @param raw the raw requester id, may be {@code null}
     * @return the trimmed id, or {@code null} when {@code raw} is
     *     {@code null}
     */
    private static String normalizeRequesterId(String raw) {
        return raw == null ? null : raw.trim();
    }
}
