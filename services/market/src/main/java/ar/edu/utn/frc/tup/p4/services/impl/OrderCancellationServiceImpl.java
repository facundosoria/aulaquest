package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OrderCancellationService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.OptimisticLockException;
import java.util.UUID;

/**
 * Implementation of {@link OrderCancellationService} (US-9733 T04).
 * Handles student-requested cancellation of in-progress orders with
 * state-dependent compensation, pessimistic/optimistic concurrency control,
 * and idempotent replay.
 */
@Service
@RequiredArgsConstructor
public class OrderCancellationServiceImpl implements OrderCancellationService {

    /**
     * Error message used when an order does not exist or belongs to another student.
     */
    private static final String ORDER_NOT_FOUND_MESSAGE =
            "La orden solicitada no existe o no pertenece al alumno.";

    /**
     * Repository used to lock and persist orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Client writing {@code HOLD_RELEASE_REQUESTED} outbox commands.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Rollback service used for orders at {@code ITEM_PROVISION_REQUESTED}.
     */
    private final PurchaseRollbackService purchaseRollbackService;

    /**
     * Side effects component releasing reserved stock units.
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Mapper building the student-facing response detail DTO.
     */
    private final OrderMapper orderMapper;

    /**
     * Repository used to resolve offer custom display names.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Drawn prize of a chest order, never visible once cancelled (US-12004 T04).
     */
    private final ChestOrderPrizeView chestPrizeView;

    /**
     * Gate requiring an enabled course market and a student of the order's course,
     * checked before the row lock so the Cursos call never holds it.
     */
    private final StudentOrderAccessGate accessGate;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public OrderDetailDto cancelOrder(UUID organizationId, Long orderId, String studentId) {
        try {
            return doCancelOrder(organizationId, orderId, studentId);
        } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
            throw new OrderNotCancellableException(
                    String.format("La orden %d no pudo cancelarse debido a una actualización concurrente.", orderId),
                    ex);
        }
    }

    /**
     * Internal implementation running within the transactional boundary.
     *
     * @param organizationId organization of the caller
     * @param orderId order identifier
     * @param studentId authenticated student identifier
     * @return updated order detail DTO
     */
    private OrderDetailDto doCancelOrder(UUID organizationId, Long orderId, String studentId) {
        String courseId = orderRepository.findCourseIdByIdAndStudentId(organizationId, orderId, studentId)
                .orElseThrow(() -> new OrderNotFoundException(ORDER_NOT_FOUND_MESSAGE));
        accessGate.require(courseId, studentId);

        OrderEntity order = orderRepository
                .findByIdAndStudentIdAndDeletedFalseForUpdate(organizationId, orderId, studentId)
                .orElseThrow(() -> new OrderNotFoundException(ORDER_NOT_FOUND_MESSAGE));

        OrderStatus status = order.getStatus();

        if (status == OrderStatus.CANCELLED) {
            if (order.getCancellationReason() == OrderCancellationReason.CANCELLED_BY_STUDENT) {
                return toDetailDto(order);
            }
            throw new OrderNotCancellableException(orderId, status);
        }

        switch (status) {
            case CREATED -> {
                order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);
                orderClosureEffects.closeUnsuccessfully(order);
                order = orderRepository.saveAndFlush(order);
            }
            case HOLD_REQUESTED -> {
                order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);
                orderClosureEffects.closeUnsuccessfully(order);
                order = orderRepository.saveAndFlush(order);
            }
            case HOLD_GRANTED -> {
                String holdId = order.getHoldId();
                order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);
                orderClosureEffects.closeUnsuccessfully(order);
                if (holdId != null) {
                    bankHoldClient.releaseHold(
                            new SagaRouting(order.getId(), order.getStudentId(), order.getOrganizationId()),
                            new BankHoldReleaseRequestDto(null, holdId, BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
                }
                order = orderRepository.saveAndFlush(order);
            }
            case ITEM_PROVISION_REQUESTED -> {
                if (order.getOrderKind() == OrderKind.CHEST) {
                    // US-12004 T04: the item may already be in the inventory; a
                    // cancel here would let the student see the prize and re-draw.
                    throw new OrderNotCancellableException(orderId, status);
                }
                purchaseRollbackService.rollback(order.getId(), OrderCancellationReason.CANCELLED_BY_STUDENT);
                order = orderRepository
                        .findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(organizationId, orderId, studentId)
                        .orElseThrow(() -> new OrderNotFoundException(ORDER_NOT_FOUND_MESSAGE));
                if (order.getStatus() != OrderStatus.CANCELLED
                        || order.getCancellationReason() != OrderCancellationReason.CANCELLED_BY_STUDENT) {
                    throw new OrderNotCancellableException(orderId, order.getStatus());
                }
            }
            default -> throw new OrderNotCancellableException(orderId, status);
        }

        return toDetailDto(order);
    }

    /**
     * Maps the order entity to {@link OrderDetailDto}, resolving the offer's
     * custom display name.
     *
     * @param order the cancelled order entity
     * @return populated detail DTO
     */
    private OrderDetailDto toDetailDto(OrderEntity order) {
        if (order.getOrderKind() == OrderKind.CHEST) {
            return orderMapper.toDetailDto(order, order.getOfferName(), chestPrizeView.visiblePrize(order, false));
        }
        String customName = offerRepository.findIncludingLegacyByIdAndCourseId(
                        order.getOrganizationId(), order.getOfferId(), order.getCourseId())
                .map(CourseCatalogOfferEntity::getCustomName)
                .orElse(null);
        return orderMapper.toDetailDto(order, customName);
    }
}
