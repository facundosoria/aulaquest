package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.sales.FailureCountDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OrderSalesView;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rules shared by the course and the platform sales summaries (US-1053,
 * issue #272), so both count closed orders, periods and failures the same
 * way and the platform total stays the sum of the course totals. Periods
 * are Argentine days ({@link BusinessDays}).
 */
final class SalesSummaryRows {

    /**
     * Statuses of a closed purchase; in-flight orders are left out.
     */
    static final List<OrderStatus> CLOSED_STATUSES = List.of(OrderStatus.CONFIRMED,
            OrderStatus.REJECTED_INSUFFICIENT_FUNDS, OrderStatus.REJECTED,
            OrderStatus.CANCELLED, OrderStatus.EXPIRED);

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(SalesSummaryRows.class);

    /**
     * Roles that see every course.
     */
    private static final Set<UserRole> ADMINISTRATIVE_ROLES = Set.copyOf(EnumSet.of(UserRole.ADMIN, UserRole.GESTOR));

    /**
     * Lower bound of an open period. The query takes no null bounds, which
     * some databases cannot type.
     */
    private static final LocalDateTime OPEN_START = LocalDateTime.of(1970, 1, 1, 0, 0);

    /**
     * Upper bound of an open period.
     */
    private static final LocalDateTime OPEN_END = LocalDateTime.of(9999, 1, 1, 0, 0);

    /**
     * Not instantiable.
     */
    private SalesSummaryRows() {
    }

    /**
     * Refuses a request without the Gateway user id (fail closed).
     *
     * @param courseId course cohort identifier
     * @param userId requesting user ID
     */
    static void requireUserId(String courseId, String userId) {
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Access denied: no user id to read the sales of course {}", courseId);
            throw new ProfessorNotAssignedToCourseException(
                    "No se recibió el identificador del usuario para consultar las ventas del curso " + courseId,
                    MarketException.params("courseId", courseId));
        }
    }

    /**
     * Lets ADMIN and GESTOR through, and a professor only when they teach the
     * course with read access (US-7373). Roles come from the authenticated
     * principal (US-5214 T05). Any other role is refused (fail closed).
     *
     * @param memberships Cursos membership authorization
     * @param courseId course cohort identifier
     * @param userId requesting user ID
     * @param roles roles of the authenticated principal
     */
    static void requireCourseReader(CourseMembershipService memberships, String courseId, String userId,
            Set<UserRole> roles) {
        if (UserRole.hasAny(roles, ADMINISTRATIVE_ROLES)) {
            return;
        }
        if (!roles.contains(UserRole.PROFESSOR)) {
            LOGGER.warn("Access denied to the sales of {} for user {} with roles {}", courseId, userId, roles);
            throw new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + courseId,
                    MarketException.params("courseId", courseId));
        }
        memberships.requireProfessor(courseId, userId, CourseAccessLevel.READ);
    }

    /**
     * Rejects a period whose first day is after its last day.
     *
     * @param from first day of the period, or null
     * @param to last day of the period, or null
     * @throws InvalidRequestException when {@code from} is after {@code to}
     */
    static void requireValidPeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidRequestException("from", "La fecha 'from' no puede ser posterior a 'to'.",
                    MarketErrorCode.MARKET_DATE_RANGE_INVALID,
                    MarketException.params("from", from.toString(), "to", to.toString()));
        }
    }

    /**
     * First instant of the period: 00:00 of {@code from} in Argentina, in the
     * zone of the clock, whatever the zone of the server.
     *
     * @param from first day of the period, or null for no lower bound
     * @param clock application clock, in the zone timestamps are stored in
     * @return the inclusive lower bound of the query
     */
    static LocalDateTime windowStart(LocalDate from, Clock clock) {
        return from == null ? OPEN_START : BusinessDays.startOf(from, clock);
    }

    /**
     * First instant after the period: 00:00 of the day after {@code to} in
     * Argentina, in the zone of the clock.
     *
     * @param to last day of the period, or null for no upper bound
     * @param clock application clock, in the zone timestamps are stored in
     * @return the exclusive upper bound of the query
     */
    static LocalDateTime windowEnd(LocalDate to, Clock clock) {
        return to == null ? OPEN_END : BusinessDays.startOf(to.plusDays(1), clock);
    }

    /**
     * Names an offer by its custom name, falling back to its item type.
     *
     * @param offer the offer, or null when it no longer exists
     * @return the display name, or null when there is nothing to show
     */
    static String offerName(CourseCatalogOfferEntity offer) {
        if (offer == null) {
            return null;
        }
        if (offer.getCustomName() != null && !offer.getCustomName().isBlank()) {
            return offer.getCustomName();
        }
        return offer.getItemType() == null ? null : offer.getItemType().name();
    }

    /**
     * Counts the failed orders per reason, most frequent first.
     *
     * @param rows grouped order rows
     * @return one entry per failure reason
     */
    static List<FailureCountDto> failureCounts(List<? extends OrderSalesView> rows) {
        Map<String, Long> countByReason = new HashMap<>();
        rows.stream()
                .filter(row -> row.getStatus() != OrderStatus.CONFIRMED)
                .forEach(row -> countByReason.merge(failureReason(row), row.getOrders(), Long::sum));
        return countByReason.entrySet().stream()
                .map(entry -> FailureCountDto.builder().reason(entry.getKey()).count(entry.getValue()).build())
                .sorted(Comparator.comparingLong(FailureCountDto::getCount).reversed()
                        .thenComparing(FailureCountDto::getReason))
                .toList();
    }

    /**
     * Derives the failure reason from the closed status. A legacy cancelled
     * order without a reason counts as a provisioning failure, as the order
     * entity documents.
     *
     * @param row grouped order row that did not end confirmed
     * @return the failure reason name
     */
    private static String failureReason(OrderSalesView row) {
        return switch (row.getStatus()) {
            case REJECTED_INSUFFICIENT_FUNDS -> OrderRejectionReason.INSUFFICIENT_FUNDS.name();
            case CANCELLED -> (row.getCancellationReason() == null
                    ? OrderCancellationReason.ITEM_PROVISION_FAILED
                    : row.getCancellationReason()).name();
            default -> row.getStatus().name();
        };
    }
}
