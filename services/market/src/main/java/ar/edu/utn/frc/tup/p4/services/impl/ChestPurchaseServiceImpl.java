package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.order.ChestPurchaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseTarget;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.mappers.PurchaseOrderMapper;
import ar.edu.utn.frc.tup.p4.models.AiCreditOfferRef;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.PurchaseIdempotencyService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Implementation of {@link ChestPurchaseService} (US-12004 T04): the same
 * shape as the direct purchase. Enrollment and market availability are
 * checked with no database transaction; {@link ChestOrderPlacer} runs inside
 * one; the hold for the chest price is requested after it commits. A chest
 * purchase never checks the life cap: Accounting trims it (DEC-034).
 */
@Service
@RequiredArgsConstructor
public class ChestPurchaseServiceImpl implements ChestPurchaseService {

    /**
     * Enrollment and market availability of the buyer.
     */
    private final PurchaseValidationService purchaseValidationService;

    /**
     * Runs the purchase at most once per idempotency key.
     */
    private final PurchaseIdempotencyService purchaseIdempotencyService;

    /**
     * Programmatic transaction of the order and its draw.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * What runs inside the transaction.
     */
    private final ChestOrderPlacer chestOrderPlacer;

    /**
     * Builds the {@code 202} answer.
     */
    private final PurchaseOrderMapper mapper;

    /**
     * Saga step 1: the hold for the chest price.
     */
    private final OrderHoldService orderHoldService;

    /**
     * Service managing AI credit reservations (ai-credits-market T4/T5).
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * Resolves the draw of a chest order.
     */
    private final ChestOrderPrizes chestOrderPrizes;

    /**
     * Chest reward repository to inspect source offer of the prize.
     */
    private final ChestRewardRepository rewardRepository;

    /**
     * Course catalog offer repository to inspect capacity pool of the source offer.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Order repository.
     */
    private final OrderRepository orderRepository;

    /**
     * Effects of unsuccessful order closure.
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Gate of AI credits as chest prizes ({@code market.ai-credits.chests.enabled}).
     */
    private final AiCreditsPolicy aiCreditsPolicy;

    /**
     * {@inheritDoc}
     */
    @Override
    public PurchaseOrderResponseDto createOrder(UUID organizationId, String courseId, String studentId,
                                                Long chestId, ChestPurchaseRequestDto request) {
        String student = studentId == null ? null : studentId.trim();
        PurchaseIdempotencyContext ctx = new PurchaseIdempotencyContext(organizationId,
                request.getIdempotencyKey(), student, courseId, PurchaseTarget.chest(chestId));

        return purchaseIdempotencyService.executeOnce(ctx,
                fingerprint -> {
                    purchaseValidationService.validateStudentCanPurchase(courseId, student);
                    OrderEntity saved = transactionTemplate.execute(status -> chestOrderPlacer.place(organizationId,
                            courseId, student, chestId, request.getIdempotencyKey(), fingerprint));
                    if (saved.getItemType() == ItemType.AI_CREDITS) {
                        return handleAiCreditsPurchase(saved, organizationId, courseId, student);
                    }
                    PurchaseOrderResponseDto response = mapper.toResponse(saved);
                    orderHoldService.requestHold(saved.getId());
                    return response;
                },
                mapper::toResponse);
    }

    /**
     * Handles AI credits reservation before hold is requested for chest orders
     * (ai-credits-market T5). With {@code market.ai-credits.chests.enabled}
     * off the order is rejected before any LLM call.
     *
     * @param saved order entity persisted in database
     * @param organizationId organization tenant identifier
     * @param courseId course code
     * @param studentId student identifier
     * @return response DTO for the created order
     */
    private PurchaseOrderResponseDto handleAiCreditsPurchase(OrderEntity saved, UUID organizationId,
                                                             String courseId, String studentId) {
        if (!aiCreditsPolicy.isChestsEnabled()) {
            // Chest flag off: never reserve in nor deliver to LLM, never charge.
            return rejectOrderDueToAiCredits(saved);
        }
        AiCreditReservationCommand cmd = buildReservationCommand(saved, organizationId, courseId, studentId);
        if (cmd.capacityPoolId() == null || cmd.creditsQuantity() <= 0) {
            // Like a direct purchase: nothing to reserve, so reject before calling LLM.
            return rejectOrderDueToAiCredits(saved);
        }
        AiCreditOrderEntity aiCreditOrder = aiCreditOrderService.reserve(cmd);

        if (aiCreditOrder.getReservationStatus() == AiCreditReservationStatus.RESERVED) {
            orderHoldService.requestHold(saved.getId());
            return mapper.toResponse(saved);
        }

        // REJECTED or PENDING: never charge an unreserved order.
        return rejectOrderDueToAiCredits(saved);
    }

    /**
     * Finds the course catalog offer that originated the drawn prize.
     *
     * @param saved the created chest order
     * @return the catalog offer, or {@code null} if not found
     */
    private CourseCatalogOfferEntity findSourceOffer(OrderEntity saved) {
        Long rewardId = chestOrderPrizes.drawOf(saved)
                .map(ChestOrderDrawEntity::getRewardId)
                .orElse(null);
        if (rewardId == null) {
            return null;
        }
        Long sourceOfferId = rewardRepository.findById(rewardId)
                .map(ChestRewardEntity::getSourceOfferId)
                .orElse(null);
        if (sourceOfferId == null) {
            return null;
        }
        return offerRepository.findById(sourceOfferId).orElse(null);
    }

    /**
     * Builds the reservation command for the AI credits service.
     *
     * @param saved the created chest order
     * @param organizationId tenant organization
     * @param courseId course cohort
     * @param studentId student identifier
     * @return populated reservation command
     */
    private AiCreditReservationCommand buildReservationCommand(OrderEntity saved, UUID organizationId,
                                                               String courseId, String studentId) {
        CourseCatalogOfferEntity offer = findSourceOffer(saved);
        ChestOrderDrawEntity draw = chestOrderPrizes.drawOf(saved).orElse(null);
        UUID capacityPoolId = offer != null ? offer.getCapacityPoolId() : null;
        int creditsQty = resolveCreditsQuantity(draw, offer);
        String offerRef = offer != null ? AiCreditOfferRef.of(offer.getId()) : "unknown";

        return new AiCreditReservationCommand(
                organizationId, courseId, studentId, saved.getOrderRef(),
                AiCreditSourceType.ORDER, String.valueOf(saved.getId()),
                offerRef, capacityPoolId, creditsQty
        );
    }

    /**
     * Resolves the quantity of AI credits from the draw or offer snapshot.
     *
     * @param draw drawn chest prize entity
     * @param offer source catalog offer entity
     * @return credits quantity, default 0
     */
    private static int resolveCreditsQuantity(ChestOrderDrawEntity draw, CourseCatalogOfferEntity offer) {
        if (draw != null && draw.getCreditsQuantity() != null) {
            return draw.getCreditsQuantity();
        }
        if (offer != null && offer.getCreditsQuantity() != null) {
            return offer.getCreditsQuantity();
        }
        return 0;
    }

    /**
     * Rejects the order when the AI credits reservation cannot be fulfilled.
     *
     * @param saved the created chest order
     * @return response DTO for the rejected order
     */
    private PurchaseOrderResponseDto rejectOrderDueToAiCredits(OrderEntity saved) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findById(saved.getId()).orElse(saved);
            order.reject(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
            orderClosureEffects.closeUnsuccessfully(order);
        });
        OrderEntity rejected = orderRepository.findById(saved.getId()).orElse(saved);
        return mapper.toResponse(rejected);
    }
}
