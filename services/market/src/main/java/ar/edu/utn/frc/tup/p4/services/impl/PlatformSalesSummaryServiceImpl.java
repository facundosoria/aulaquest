package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.sales.FailureCountDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.PlatformOfferSalesDto;
import ar.edu.utn.frc.tup.p4.dtos.sales.PlatformSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.SummaryDataStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.PlatformOrderSalesView;
import ar.edu.utn.frc.tup.p4.services.PlatformSalesSummaryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the caller organization's platform sales summary from the orders already
 * stored, in one grouped query over every course in that organization
 * (issue #272). It applies the same rules as the course summary
 * ({@link SalesSummaryRows}), so its totals are the sum of the course totals.
 * Only ADMIN and GESTOR read it, as they are the roles that already read the
 * sales of any course; a professor keeps the course summary of the courses they
 * teach.
 */
@Service
@RequiredArgsConstructor
public class PlatformSalesSummaryServiceImpl implements PlatformSalesSummaryService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PlatformSalesSummaryServiceImpl.class);

    /**
     * Roles that read the sales of the whole platform.
     */
    private static final Set<UserRole> ADMINISTRATIVE_ROLES = Set.copyOf(EnumSet.of(UserRole.ADMIN, UserRole.GESTOR));

    /**
     * Number of best-selling offers in the summary.
     */
    static final int TOP_OFFERS = 10;

    /**
     * Repository holding the purchase orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Repository of the offers, for their names.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Clock stamping when the summary was computed; the period is Argentine
     * days in its zone (Task #14342).
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public PlatformSalesSummaryDto getSalesSummary(UUID organizationId, LocalDate from, LocalDate to, String userId,
            Set<UserRole> roles) {
        LOGGER.info("Summarizing platform sales: from={}, to={}, userId={}", from, to, userId);
        validateAccess(userId, roles);
        SalesSummaryRows.requireValidPeriod(from, to);

        List<PlatformOrderSalesView> rows = orderRepository.summarizePlatformSales(organizationId,
                SalesSummaryRows.CLOSED_STATUSES, SalesSummaryRows.windowStart(from, clock), SalesSummaryRows.windowEnd(to, clock));

        List<PlatformOrderSalesView> confirmed = rows.stream()
                .filter(row -> row.getStatus() == OrderStatus.CONFIRMED)
                .toList();
        List<FailureCountDto> failures = SalesSummaryRows.failureCounts(rows);
        return PlatformSalesSummaryDto.builder()
                .from(from)
                .to(to)
                .generatedAt(Instant.now(clock))
                .status(rows.isEmpty() ? SummaryDataStatus.NO_DATA : SummaryDataStatus.OK)
                .totalCoinsSpent(confirmed.stream().map(PlatformOrderSalesView::getCoins)
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .confirmedOrders(confirmed.stream().mapToLong(PlatformOrderSalesView::getOrders).sum())
                .failedOrders(failures.stream().mapToLong(FailureCountDto::getCount).sum())
                .coursesWithSales(confirmed.stream().map(PlatformOrderSalesView::getCourseId).distinct().count())
                .topOffers(topOffers(confirmed))
                .failures(failures)
                .build();
    }

    /**
     * Lets ADMIN and GESTOR through and refuses anyone else, including an
     * administrative role without a user id (fail closed, as the course
     * summaries do).
     *
     * @param userId requesting user ID
     * @param roles roles of the authenticated principal
     */
    private static void validateAccess(String userId, Set<UserRole> roles) {
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Access denied: no user id to summarize the platform sales");
            throw new ProfessorNotAssignedToCourseException(
                    "No se recibió el identificador del usuario para consultar las ventas de la plataforma");
        }
        if (!UserRole.hasAny(roles, ADMINISTRATIVE_ROLES)) {
            LOGGER.warn("Access denied to the platform sales for user {} with roles {}", userId, roles);
            throw new ProfessorNotAssignedToCourseException(
                    "Solo ADMIN y GESTOR consultan las ventas de la plataforma");
        }
    }

    /**
     * Keeps the best-selling offers, most units first, and names only those.
     * Each offer belongs to one course, so a confirmed row is already one
     * offer.
     *
     * @param confirmed confirmed rows of the platform
     * @return at most {@link #TOP_OFFERS} offers
     */
    private List<PlatformOfferSalesDto> topOffers(List<PlatformOrderSalesView> confirmed) {
        List<PlatformOrderSalesView> best = confirmed.stream()
                .sorted(Comparator.comparingLong(PlatformOrderSalesView::getOrders).reversed()
                        .thenComparing(PlatformOrderSalesView::getOfferId))
                .limit(TOP_OFFERS)
                .toList();
        if (best.isEmpty()) {
            return List.of();
        }
        Map<Long, CourseCatalogOfferEntity> offersById = offerRepository
                .findAllById(best.stream().map(PlatformOrderSalesView::getOfferId).toList()).stream()
                .collect(Collectors.toMap(CourseCatalogOfferEntity::getId, Function.identity()));
        return best.stream()
                .map(row -> PlatformOfferSalesDto.builder()
                        .courseId(row.getCourseId())
                        .offerId(row.getOfferId())
                        .offerName(SalesSummaryRows.offerName(offersById.get(row.getOfferId())))
                        .unitsSold(row.getOrders())
                        .coinsSpent(row.getCoins())
                        .build())
                .toList();
    }
}
