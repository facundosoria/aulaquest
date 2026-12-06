package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.FailureCountDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.OfferSalesDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderSalesView;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.CourseSalesSummaryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the course sales summary from the orders already stored, in one
 * grouped query. The professor must teach the course with read access
 * (US-7373); ADMIN and GESTOR see every course. The {@code MS} role is not
 * allowed: the summary is meant for people, and no internal service consumes
 * it. The period is in Argentine days (Task #14342).
 */
@Service
@RequiredArgsConstructor
public class CourseSalesSummaryServiceImpl implements CourseSalesSummaryService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseSalesSummaryServiceImpl.class);

    /**
     * Repository holding the purchase orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Repository of the offers, for their names.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Service requiring professor membership with appropriate access level
     * (US-7373).
     */
    private final CourseMembershipService courseMembershipService;

    /**
     * Service for verifying that the course market is enabled (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * Application clock: the period is Argentine days in its zone (Task #14342).
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public CourseSalesSummaryDto getSalesSummary(UUID organizationId, String courseId, LocalDate from,
            LocalDate to, String userId, Set<UserRole> roles) {
        LOGGER.info("Summarizing sales: courseId={}, from={}, to={}, userId={}", courseId, from, to, userId);
        SalesSummaryRows.requireUserId(courseId, userId);
        courseMarketAvailabilityService.requireEnabled(courseId, userId);
        SalesSummaryRows.requireValidPeriod(from, to);
        SalesSummaryRows.requireCourseReader(courseMembershipService, courseId, userId, roles);

        List<OrderSalesView> rows = orderRepository.summarizeSales(organizationId, courseId,
                SalesSummaryRows.CLOSED_STATUSES, SalesSummaryRows.windowStart(from, clock),
                SalesSummaryRows.windowEnd(to, clock));

        List<OfferSalesDto> offers = offerSales(rows);
        List<FailureCountDto> failures = SalesSummaryRows.failureCounts(rows);
        return CourseSalesSummaryDto.builder()
                .courseId(courseId)
                .from(from)
                .to(to)
                .totalCoinsSpent(offers.stream().map(OfferSalesDto::getCoinsSpent)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .confirmedOrders(offers.stream().mapToLong(OfferSalesDto::getUnitsSold).sum())
                .failedOrders(failures.stream().mapToLong(FailureCountDto::getCount).sum())
                .offers(offers)
                .failures(failures)
                .build();
    }

    /**
     * Totals the confirmed orders per offer, best sellers first.
     *
     * @param rows grouped order rows of the course
     * @return one entry per offer with confirmed purchases
     */
    private List<OfferSalesDto> offerSales(List<OrderSalesView> rows) {
        List<OrderSalesView> confirmed = rows.stream()
                .filter(row -> row.getStatus() == OrderStatus.CONFIRMED)
                .toList();
        Map<Long, CourseCatalogOfferEntity> offersById = offerRepository
                .findAllById(confirmed.stream().map(OrderSalesView::getOfferId).toList()).stream()
                .collect(Collectors.toMap(CourseCatalogOfferEntity::getId, Function.identity()));
        return confirmed.stream()
                .map(row -> OfferSalesDto.builder()
                        .offerId(row.getOfferId())
                        .offerName(SalesSummaryRows.offerName(offersById.get(row.getOfferId())))
                        .unitsSold(row.getOrders())
                        .coinsSpent(row.getCoins())
                        .build())
                .sorted(Comparator.comparingLong(OfferSalesDto::getUnitsSold).reversed()
                        .thenComparing(OfferSalesDto::getOfferId))
                .toList();
    }
}
