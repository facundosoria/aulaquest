package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.UUID;

/**
 * Read-only queries over a student's own purchase history. Order creation and
 * the purchase saga belong to US-138 and are not part of this service.
 */
public interface StudentOrderQueryService {

    /**
     * Retrieves one page of the student's non-deleted orders in a course.
     * The caller checks the course first with {@code StudentOrderAccessGate}.
     *
     * @param organizationId organization of the caller
     * @param studentId student identifier taken from the gateway identity header
     * @param courseId course cohort the orders must belong to
     * @param pageable page request carrying the fixed createdAt-descending sort
     * @return page of purchase-history entries, empty when the student bought nothing
     */
    Page<OrderSummaryDto> getStudentOrders(UUID organizationId, String studentId, String courseId,
                                           Pageable pageable);

    /**
     * Retrieves one page of the student's non-deleted orders in a course,
     * limited to the given canonical orderRefs (issue #437). Blank and repeated
     * references are dropped; no reference left means no filter. A reference
     * the student does not own in that course is simply absent from the page.
     *
     * @param organizationId organization of the caller
     * @param studentId student identifier taken from the gateway identity header
     * @param courseId course cohort the orders must belong to
     * @param orderRefs canonical order reference UUIDs, may be null or empty
     * @param pageable page request carrying the fixed createdAt-descending sort
     * @return page of purchase-history entries
     * @throws ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException when more
     *     than {@code OrderRefFilter.MAX_VALUES} distinct references are requested
     */
    Page<OrderSummaryDto> getStudentOrders(UUID organizationId, String studentId, String courseId,
                                           Collection<UUID> orderRefs, Pageable pageable);

    /**
     * Retrieves the detail of a single order owned by the student by numeric ID
     * or UUID orderRef string.
     *
     * @param organizationId organization of the caller
     * @param orderIdentifier numeric ID or canonical UUID string of the order
     * @param studentId student identifier taken from the gateway identity header
     * @return the order detail
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException when the
     *     order does not exist, belongs to another student, or is soft-deleted
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException when the
     *     student is no longer a student of the order's course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException when the
     *     market of the order's course is not enabled
     */
    OrderDetailDto getStudentOrderDetail(UUID organizationId, String orderIdentifier, String studentId);
}
