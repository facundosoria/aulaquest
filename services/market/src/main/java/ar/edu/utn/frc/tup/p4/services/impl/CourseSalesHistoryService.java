package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto.PageMetadataDto;
import ar.edu.utn.frc.tup.p4.dtos.common.WireTimestamps;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto.Facets;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto.ItemFacet;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto.Order;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto.StudentFacet;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto.Totals;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Purchase history of a course for its staff: one row per confirmed order,
 * direct and chest purchases, with the totals and the buyer and item facets of
 * the filtered set. Same access, market gate and period (Argentine days, Task
 * #14342) as the sales summary.
 *
 * <p>An {@code order_ref} filter (issue #437) narrows the base set itself: the
 * page, the totals and both facets only see the requested orders, read by
 * reference in SQL. The other filters combine with it as usual.</p>
 *
 * <p>shortcut: the confirmed orders of the period are filtered, totalled and
 * paged in memory; move paging and aggregates to SQL if a course reaches tens
 * of thousands of confirmed orders.</p>
 */
@Service
@RequiredArgsConstructor
public class CourseSalesHistoryService {

    /** Largest page served; a bigger request is clamped. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Smallest page served. */
    private static final int MIN_PAGE_SIZE = 1;

    /** Default ordering, newest purchase first. */
    private static final String DEFAULT_SORT = "purchased_at,desc";

    /** Ascending orderings by wire name; the order id breaks ties alike. */
    private static final Map<String, Comparator<OrderEntity>> ASCENDING = Map.of(
            "purchased_at", Comparator.comparing(OrderEntity::getCreatedAt).thenComparing(OrderEntity::getId),
            "coins_spent", Comparator.comparing(OrderEntity::getAppliedPrice).thenComparing(OrderEntity::getId));

    /** Message of every rejected query parameter. */
    private static final String INVALID_QUERY = "El pedido del historial de ventas no es válido.";

    /** Repository holding the purchase orders. */
    private final OrderRepository orderRepository;

    /** Professor membership with read access (US-7373). */
    private final CourseMembershipService courseMembershipService;

    /** Market availability gate (US-7362). */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /** Display names of the course roster. */
    private final CohortStudentNames studentNames;

    /**
     * Application clock: the period is Argentine days in its zone (Task
     * #14342), and {@code purchased_at} leaves as an instant read in its
     * zone (Task #14349).
     */
    private final Clock clock;

    /**
     * Reads one page of the purchase history of a course.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param filter optional filters, ordering and page
     * @param userId requesting user ID
     * @param roles roles of the authenticated principal
     * @return the page with the totals and facets of the filtered set
     */
    @Transactional(readOnly = true)
    public CourseSalesHistoryDto history(UUID organizationId, String courseId, SalesHistoryFilter filter,
            String userId, Set<UserRole> roles) {
        SalesSummaryRows.requireUserId(courseId, userId);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        SalesSummaryRows.requireValidPeriod(filter.from(), filter.to());
        SalesSummaryRows.requireCourseReader(courseMembershipService, courseId, userId, roles);
        if (filter.page() < 0) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        if (filter.size() < MIN_PAGE_SIZE) {
            throw invalid("size", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        Comparator<OrderEntity> ordering = ordering(filter.sort());
        int size = Math.min(filter.size(), MAX_PAGE_SIZE);
        Set<UUID> orderRefs = OrderRefFilter.normalize(filter.orderRefs());

        LocalDateTime windowStart = SalesSummaryRows.windowStart(filter.from(), clock);
        LocalDateTime windowEnd = SalesSummaryRows.windowEnd(filter.to(), clock);
        List<OrderEntity> period = orderRefs.isEmpty()
                ? orderRepository.findConfirmedInWindow(organizationId, courseId, windowStart, windowEnd)
                : orderRepository.findConfirmedInWindowByOrderRefIn(organizationId, courseId, windowStart, windowEnd,
                        orderRefs);
        Predicate<OrderEntity> byStudent = order -> filter.studentId() == null
                || filter.studentId().equals(order.getStudentId());
        Predicate<OrderEntity> byItem = order -> (filter.offerId() == null
                || order.getOrderKind() == OrderKind.DIRECT && filter.offerId().equals(order.getOfferId()))
                && (filter.chestId() == null
                || order.getOrderKind() == OrderKind.CHEST && filter.chestId().equals(order.getChestId()));
        List<OrderEntity> filtered = period.stream().filter(byStudent.and(byItem)).sorted(ordering).toList();
        Map<String, String> names = period.isEmpty() ? Map.of() : studentNames.of(organizationId, courseId);

        List<Order> content = filtered.stream()
                .skip((long) filter.page() * size).limit(size)
                .map(order -> toRow(order, names, clock))
                .toList();
        int totalPages = (filtered.size() + size - 1) / size;
        return new CourseSalesHistoryDto(content,
                new PageMetadataDto(size, filter.page(), filtered.size(), totalPages),
                totals(filtered),
                new Facets(studentFacets(period.stream().filter(byItem).toList(), names),
                        itemFacets(period.stream().filter(byStudent).toList())));
    }

    /**
     * Resolves the wire ordering.
     *
     * @param sort {@code field,direction}, or {@code null} for the default
     * @return the comparator of the ordering
     */
    private static Comparator<OrderEntity> ordering(String sort) {
        String[] parts = (sort == null ? DEFAULT_SORT : sort).split(",", -1);
        Comparator<OrderEntity> ascending = parts.length == 2 ? ASCENDING.get(parts[0].trim()) : null;
        String direction = parts.length == 2 ? parts[1].trim() : "";
        if (ascending == null || !"asc".equals(direction) && !"desc".equals(direction)) {
            throw invalid("sort", MarketErrorCode.VALIDATION_INVALID_VALUE);
        }
        return "asc".equals(direction) ? ascending : ascending.reversed();
    }

    /**
     * Maps an order to its history row.
     *
     * @param order confirmed order
     * @param names display names by student id
     * @param clock application clock, the zone the order is stored in
     * @return the row
     */
    private static Order toRow(OrderEntity order, Map<String, String> names, Clock clock) {
        return new Order(order.getId(), order.getOrderRef(), order.getStudentId(), names.get(order.getStudentId()),
                order.getOrderKind(), order.getOfferId(), order.getChestId(), itemName(order), order.getItemType(),
                units(order), order.getAppliedPrice(), WireTimestamps.of(order.getCreatedAt(), clock));
    }

    /**
     * Name stored on the order, falling back to its item type for an older
     * direct order without a custom name.
     *
     * @param order confirmed order
     * @return the item name, or {@code null}
     */
    private static String itemName(OrderEntity order) {
        if (order.getOfferName() != null && !order.getOfferName().isBlank()) {
            return order.getOfferName();
        }
        return order.getItemType() == null ? null : order.getItemType().name();
    }

    /**
     * Units bought by an order; an order without the snapshot counts one.
     *
     * @param order confirmed order
     * @return units bought
     */
    private static long units(OrderEntity order) {
        return order.getQuantity() == null ? 1L : order.getQuantity();
    }

    /**
     * Totals a set of orders.
     *
     * @param orders the orders
     * @return their count, units and coins
     */
    private static Totals totals(List<OrderEntity> orders) {
        return new Totals(orders.size(), orders.stream().mapToLong(CourseSalesHistoryService::units).sum(),
                orders.stream().map(OrderEntity::getAppliedPrice).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /**
     * Totals the orders per buyer, biggest spender first.
     *
     * @param orders orders of the period with the item filters applied
     * @param names display names by student id
     * @return one entry per buyer
     */
    private static List<StudentFacet> studentFacets(List<OrderEntity> orders, Map<String, String> names) {
        return group(orders, OrderEntity::getStudentId).entrySet().stream()
                .map(entry -> {
                    Totals totals = totals(entry.getValue());
                    return new StudentFacet(entry.getKey(), names.get(entry.getKey()), totals.orders(),
                            totals.units(), totals.coinsSpent());
                })
                .sorted(Comparator.comparing(StudentFacet::coinsSpent).reversed()
                        .thenComparing(StudentFacet::studentId))
                .toList();
    }

    /**
     * Totals the orders per offer or chest, biggest seller first. The name is
     * the one of the latest order of the item.
     *
     * @param orders orders of the period with the student filter applied
     * @return one entry per item
     */
    private static List<ItemFacet> itemFacets(List<OrderEntity> orders) {
        return group(orders, order -> order.getOrderKind() + ":"
                + Objects.requireNonNullElse(order.getOrderKind() == OrderKind.CHEST
                        ? order.getChestId() : order.getOfferId(), "")).values().stream()
                .map(group -> {
                    OrderEntity latest = group.stream().max(ASCENDING.get("purchased_at")).orElseThrow();
                    Totals totals = totals(group);
                    return new ItemFacet(latest.getOrderKind(), latest.getOfferId(), latest.getChestId(),
                            itemName(latest), totals.orders(), totals.units(), totals.coinsSpent());
                })
                .sorted(Comparator.comparing(ItemFacet::coinsSpent).reversed()
                        .thenComparing(ItemFacet::orderKind)
                        .thenComparing(facet -> Objects.requireNonNullElse(
                                facet.offerId() == null ? facet.chestId() : facet.offerId(), 0L)))
                .toList();
    }

    /**
     * Groups orders by a key, keeping the first-seen order of the keys.
     *
     * @param orders the orders
     * @param key the grouping key
     * @return the orders by key
     */
    private static Map<String, List<OrderEntity>> group(List<OrderEntity> orders,
            Function<OrderEntity, String> key) {
        return orders.stream().collect(Collectors.groupingBy(key, LinkedHashMap::new, Collectors.toList()));
    }

    /**
     * Builds the error of a rejected query parameter.
     *
     * @param field offending parameter
     * @param code error code
     * @return the exception to throw
     */
    private static InvalidRequestException invalid(String field, MarketErrorCode code) {
        return new InvalidRequestException(field, INVALID_QUERY, code, Map.of());
    }

    /**
     * Filters, ordering and page of a history request.
     *
     * @param studentId only this buyer, or {@code null}
     * @param offerId only this direct offer, or {@code null}
     * @param chestId only this chest, or {@code null}
     * @param from first day of the period (inclusive), or {@code null}
     * @param to last day of the period (inclusive), or {@code null}
     * @param sort {@code field,direction}, or {@code null} for the default
     * @param page zero-based page index
     * @param size requested page size
     * @param orderRefs only these orders (issue #437), or {@code null} or
     *     empty for no filter; repeats and blanks are dropped and more than
     *     {@link OrderRefFilter#MAX_VALUES} distinct values are rejected
     */
    public record SalesHistoryFilter(String studentId, Long offerId, Long chestId, LocalDate from, LocalDate to,
            String sort, int page, int size, List<UUID> orderRefs) {
    }
}
