package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import java.util.UUID;

/**
 * Service orchestrating purchase order creation and the read used by the
 * SSE progress stream. Named {@code PurchaseOrder}, not {@code OrderCreation}
 * (AD1), because it also hosts {@link #findOwnedOrder(UUID, Long, String)}.
 */
public interface PurchaseOrderService {

    /**
     * Validates enrollment, resolves and gates the catalog offer, snapshots
     * the price, and persists exactly one {@code OrderEntity} row at status
     * {@code CREATED}.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier from the path
     * @param studentId requesting student id, from {@code X-User-Id}
     * @param request validated request payload
     * @return the persisted order mapped to its response DTO
     */
    PurchaseOrderResponseDto createOrder(UUID organizationId, String courseId, String studentId,
                                         PurchaseOrderRequestDto request);

    /**
     * Resolves a persisted order by id and asserts the requester owns it,
     * for the SSE progress stream. The returned DTO carries the D6
     * rejection/expiry enrichment (HD8, US-138 T03 Slice 2) and is
     * stream-only: distinct from the {@code 202} response DTO of
     * {@link #createOrder}.
     *
     * @param organizationId organization of the caller
     * @param orderId persisted order identifier
     * @param studentId requesting student id, from {@code X-User-Id}
     * @return the order mapped to its SSE frame DTO
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException
     *         when no non-deleted order of the organization matches {@code orderId}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderAccessDeniedException
     *         when the order exists but belongs to another student
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException
     *         when the requester is no longer a student of the order's course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException
     *         when the market of the order's course is not enabled
     */
    OrderStatusEventDto findOwnedOrder(UUID organizationId, Long orderId, String studentId);

    /**
     * Resolves a persisted order by id with no ownership check, for
     * privileged roles (ADMIN, GESTOR, MS) reading the SSE progress stream
     * of any order (item 1 / FD1+FD2). The returned DTO carries the D6
     * rejection/expiry enrichment (HD8, US-138 T03 Slice 2).
     *
     * @param organizationId organization of the caller
     * @param orderId persisted order identifier
     * @return the order mapped to its SSE frame DTO
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException
     *         when no non-deleted order of the organization matches {@code orderId}
     */
    OrderStatusEventDto findOrder(UUID organizationId, Long orderId);
}
