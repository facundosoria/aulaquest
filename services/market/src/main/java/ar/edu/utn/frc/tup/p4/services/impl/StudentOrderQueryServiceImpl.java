package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderAiCreditsDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.StudentOrderQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Implementation of StudentOrderQueryService.
 */
@Service
@RequiredArgsConstructor
public class StudentOrderQueryServiceImpl implements StudentOrderQueryService {

    /**
     * Message returned for every unresolvable order, regardless of the cause.
     */
    private static final String ORDER_NOT_FOUND_MESSAGE =
            "La orden solicitada no existe o no pertenece al alumno.";

    /**
     * Repository for purchase orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Repository for catalog offers, used only to resolve display names.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Mapper building the student-facing payloads.
     */
    private final OrderMapper orderMapper;

    /**
     * Drawn prize of a chest order, when the student may see it (US-12004 T04).
     */
    private final ChestOrderPrizeView chestPrizeView;

    /**
     * Gate requiring an enabled course market and a student of the order's course.
     */
    private final StudentOrderAccessGate accessGate;

    /**
     * Repository for AI credit orders (ai-credits-market T4).
     */
    private final AiCreditOrderRepository aiCreditOrderRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Page<OrderSummaryDto> getStudentOrders(UUID organizationId, String studentId, String courseId,
                                                  Pageable pageable) {
        Page<OrderEntity> orders = orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
                organizationId, studentId, courseId, pageable);

        Map<Long, String> namesByOfferId = orders.isEmpty()
                ? Map.of()
                : resolveOfferNames(organizationId, orders.getContent(), courseId);

        return orders.map(order -> orderMapper.toSummaryDto(order, displayName(order, namesByOfferId)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Page<OrderSummaryDto> getStudentOrders(UUID organizationId, String studentId, String courseId,
                                                  Collection<UUID> orderRefs, Pageable pageable) {
        Set<UUID> refs = OrderRefFilter.normalize(orderRefs);
        Page<OrderEntity> orders = refs.isEmpty()
                ? orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
                        organizationId, studentId, courseId, pageable)
                : orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                        organizationId, studentId, courseId, refs, pageable);

        Map<Long, String> namesByOfferId = orders.isEmpty()
                ? Map.of()
                : resolveOfferNames(organizationId, orders.getContent(), courseId);

        return orders.map(order -> orderMapper.toSummaryDto(order, displayName(order, namesByOfferId)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public OrderDetailDto getStudentOrderDetail(UUID organizationId, String orderIdentifier, String studentId) {
        OrderEntity order = resolveStudentOrder(organizationId, orderIdentifier, studentId);
        accessGate.require(order.getCourseId(), studentId);
        OrderAiCreditsDto aiCredits = resolveAiCredits(order);
        if (order.getOrderKind() == OrderKind.CHEST) {
            return orderMapper.toDetailDto(order, order.getOfferName(), chestPrizeView.visiblePrize(order, false), aiCredits);
        }

        String customName = offerRepository.findIncludingLegacyByIdAndCourseId(
                        order.getOrganizationId(), order.getOfferId(), order.getCourseId())
                .map(CourseCatalogOfferEntity::getCustomName)
                .orElse(null);

        return orderMapper.toDetailDto(order, customName, null, aiCredits);
    }

    /**
     * Resolves AI credits delivery information for the order view.
     *
     * @param order the purchase order
     * @return AI credits DTO, or null if not an AI credits order
     */
    private OrderAiCreditsDto resolveAiCredits(OrderEntity order) {
        if (order.getItemType() != ItemType.AI_CREDITS) {
            return null;
        }
        return aiCreditOrderRepository.findByLlmOrderId(order.getOrderRef())
                .map(aiOrder -> OrderAiCreditsDto.builder()
                        .creditsQuantity(aiOrder.getCreditsQuantity())
                        .deliveryStatus(aiOrder.getDeliveryStatus())
                        .build())
                .orElse(null);
    }

    /**
     * Display name of an order in the history: the stored chest name of a
     * chest order (US-12004 T04), the offer's current name otherwise.
     *
     * @param order an order of the page
     * @param namesByOfferId names of the page's offers
     * @return the display name, or {@code null} when unresolved
     */
    private static String displayName(OrderEntity order, Map<Long, String> namesByOfferId) {
        return order.getOrderKind() == OrderKind.CHEST ? order.getOfferName() : namesByOfferId.get(order.getOfferId());
    }

    /**
     * Resolves an active order owned by the student by numeric ID or
     * canonical UUID orderRef.
     *
     * @param organizationId organization of the caller
     * @param orderIdentifier numeric ID or canonical UUID string
     * @param studentId identifier of the student
     * @return matching active order entity
     * @throws OrderNotFoundException when the order cannot be found or
     *     does not belong to the student
     */
    private OrderEntity resolveStudentOrder(UUID organizationId, String orderIdentifier, String studentId) {
        if (orderIdentifier == null || orderIdentifier.isBlank()) {
            throw new OrderNotFoundException(ORDER_NOT_FOUND_MESSAGE,
                    MarketException.params("orderIdentifier", orderIdentifier));
        }

        String trimmed = orderIdentifier.trim();

        // 1. Try parsing as Long numeric ID
        try {
            Long numericId = Long.parseLong(trimmed);
            Optional<OrderEntity> byId = orderRepository
                    .findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(organizationId, numericId, studentId);
            if (byId.isPresent()) {
                return byId.get();
            }
        } catch (NumberFormatException ignored) {
            // Not a numeric ID, fall through to UUID check
        }

        // 2. Try parsing as UUID orderRef
        try {
            UUID uuid = UUID.fromString(trimmed);
            Optional<OrderEntity> byRef = orderRepository
                    .findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(organizationId, uuid, studentId);
            if (byRef.isPresent()) {
                return byRef.get();
            }
        } catch (IllegalArgumentException ignored) {
            // Not a valid UUID either
        }

        throw new OrderNotFoundException(ORDER_NOT_FOUND_MESSAGE,
                MarketException.params("orderId", orderIdentifier));
    }

    /**
     * Resolves the display names of every offer referenced by a page of orders
     * in a single repository call. Soft-deleted offers still resolve: the row
     * survives (RF-NFR-01) and the student is entitled to the name of what they
     * bought. Offers without a name are skipped because
     * {@code Collectors.toMap} rejects null values.
     *
     * @param organizationId organization of the caller
     * @param orders the orders of the current page
     * @param courseId course of the listing; an offer of another course is skipped
     * @return display name indexed by offer identifier
     */
    private Map<Long, String> resolveOfferNames(UUID organizationId, List<OrderEntity> orders,
            String courseId) {
        Set<Long> offerIds = orders.stream()
                .map(OrderEntity::getOfferId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (offerIds.isEmpty()) {
            return Map.of();
        }

        return offerRepository.findByOrganizationIdAndIdInAndCourseId(organizationId, offerIds, courseId).stream()
                .filter(offer -> offer.getCustomName() != null)
                .collect(Collectors.toMap(
                        CourseCatalogOfferEntity::getId,
                        CourseCatalogOfferEntity::getCustomName));
    }
}
