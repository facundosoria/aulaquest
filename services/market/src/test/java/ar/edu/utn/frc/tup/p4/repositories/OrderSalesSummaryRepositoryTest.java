package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Tests the grouped sales queries of {@link OrderRepository#summarizeSales} (US-1053)
 * and {@link OrderRepository#summarizePlatformSales} (issue #272).
 */
@DataJpaTest
class OrderSalesSummaryRepositoryTest {

    private static final String COURSE = "COURSE_SALES_A";
    private static final String OTHER_COURSE = "COURSE_SALES_B";
    private static final LocalDateTime SEPTEMBER = LocalDateTime.of(2026, 9, 10, 12, 0);
    private static final LocalDateTime OCTOBER = LocalDateTime.of(2026, 10, 1, 0, 0);
    private static final LocalDateTime EVERYTHING_FROM = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime EVERYTHING_TO = LocalDateTime.of(9999, 1, 1, 0, 0);
    private static final List<OrderStatus> CLOSED = List.of(OrderStatus.CONFIRMED,
            OrderStatus.REJECTED_INSUFFICIENT_FUNDS, OrderStatus.CANCELLED, OrderStatus.EXPIRED);

    @Autowired
    private OrderRepository orderRepository;

    private int sequence;

    private void seed(String course, Long offerId, OrderStatus status, OrderCancellationReason reason,
            String price, LocalDateTime createdAt, boolean deleted) {
        seed(TestOrganizations.ORG_A, course, offerId, status, reason, price, createdAt, deleted);
    }

    private void seed(UUID organizationId, String course, Long offerId, OrderStatus status,
            OrderCancellationReason reason, String price, LocalDateTime createdAt, boolean deleted) {
        OrderEntity order = OrderEntity.builder().organizationId(organizationId)
                .courseId(course)
                .studentId("STUDENT_" + sequence)
                .offerId(offerId)
                .appliedPrice(new BigDecimal(price))
                .status(status)
                .cancellationReason(reason)
                .idempotencyKey("sales-key-" + sequence++)
                .build();
        order.setCreatedAt(createdAt);
        order.setUpdatedAt(createdAt);
        order.setDeleted(deleted);
        orderRepository.saveAndFlush(order);
    }

    private void seed(Long offerId, OrderStatus status, OrderCancellationReason reason, String price) {
        seed(COURSE, offerId, status, reason, price, SEPTEMBER, false);
    }

    private List<OrderSalesView> summarize(LocalDateTime from, LocalDateTime to) {
        return orderRepository.summarizeSales(TestOrganizations.ORG_A, COURSE, CLOSED, from, to);
    }

    private OrderSalesView row(List<OrderSalesView> rows, Long offerId, OrderStatus status,
            OrderCancellationReason reason) {
        return rows.stream()
                .filter(r -> r.getOfferId().equals(offerId) && r.getStatus() == status
                        && r.getCancellationReason() == reason)
                .findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("agrupa por oferta, estado y motivo, y suma el precio aplicado")
    void shouldGroupByOfferStatusAndReason() {
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(2L, OrderStatus.CONFIRMED, null, "5.50");
        seed(1L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, "10.00");
        seed(1L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, "10.00");
        seed(1L, OrderStatus.CANCELLED, OrderCancellationReason.ITEM_PROVISION_FAILED, "10.00");
        seed(1L, OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED, "10.00");
        seed(1L, OrderStatus.CANCELLED, null, "10.00");
        seed(2L, OrderStatus.EXPIRED, null, "5.50");

        List<OrderSalesView> rows = summarize(EVERYTHING_FROM, EVERYTHING_TO);

        assertThat(rows).hasSize(7);
        OrderSalesView confirmedOffer1 = row(rows, 1L, OrderStatus.CONFIRMED, null);
        assertThat(confirmedOffer1.getOrders()).isEqualTo(2L);
        assertThat(confirmedOffer1.getCoins()).isEqualByComparingTo("20.00");
        assertThat(row(rows, 2L, OrderStatus.CONFIRMED, null).getCoins()).isEqualByComparingTo("5.50");
        assertThat(row(rows, 1L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null).getOrders()).isEqualTo(2L);
        assertThat(row(rows, 1L, OrderStatus.CANCELLED, OrderCancellationReason.ITEM_PROVISION_FAILED)
                .getOrders()).isEqualTo(1L);
        assertThat(row(rows, 1L, OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED)
                .getOrders()).isEqualTo(1L);
        assertThat(row(rows, 1L, OrderStatus.CANCELLED, null).getOrders()).isEqualTo(1L);
        assertThat(row(rows, 2L, OrderStatus.EXPIRED, null).getOrders()).isEqualTo(1L);
    }

    @Test
    @DisplayName("deja fuera las órdenes en curso, las de otro curso y las borradas")
    void shouldLeaveOutInFlightOtherCourseAndDeletedOrders() {
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(1L, OrderStatus.CREATED, null, "10.00");
        seed(1L, OrderStatus.HOLD_GRANTED, null, "10.00");
        seed(1L, OrderStatus.ITEM_PROVISIONED, null, "10.00");
        seed(OTHER_COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", SEPTEMBER, false);
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", SEPTEMBER, true);

        List<OrderSalesView> rows = summarize(EVERYTHING_FROM, EVERYTHING_TO);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getOrders()).isEqualTo(1L);
    }

    @Test
    @DisplayName("la ventana incluye el inicio y excluye el fin")
    void shouldIncludeWindowStartAndExcludeWindowEnd() {
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", SEPTEMBER, false);
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", OCTOBER, false);
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", LocalDateTime.of(2026, 8, 31, 23, 59), false);

        List<OrderSalesView> rows = summarize(LocalDateTime.of(2026, 9, 1, 0, 0), OCTOBER);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getOrders()).isEqualTo(1L);
    }

    @Test
    @DisplayName("un curso sin órdenes cerradas devuelve una lista vacía")
    void shouldReturnNothingWhenThereAreNoClosedOrders() {
        seed(1L, OrderStatus.CREATED, null, "10.00");

        assertThat(summarize(EVERYTHING_FROM, EVERYTHING_TO)).isEmpty();
    }

    private List<PlatformOrderSalesView> platformRows(String course, LocalDateTime from, LocalDateTime to) {
        return orderRepository.summarizePlatformSales(TestOrganizations.ORG_A, CLOSED, from, to).stream()
                .filter(row -> course.equals(row.getCourseId()))
                .toList();
    }

    @Test
    @DisplayName("plataforma (#272): agrupa también por curso y cada curso tiene las mismas filas que su resumen")
    void platformRowsOfEachCourseShouldMatchTheCourseQuery() {
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(1L, OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED, "10.00");
        seed(OTHER_COURSE, 3L, OrderStatus.CONFIRMED, null, "7.00", SEPTEMBER, false);
        seed(OTHER_COURSE, 3L, OrderStatus.EXPIRED, null, "7.00", SEPTEMBER, false);
        seed(TestOrganizations.ORG_B, COURSE, 1L, OrderStatus.CONFIRMED, null, "500.00", SEPTEMBER, false);

        for (String course : List.of(COURSE, OTHER_COURSE)) {
            List<PlatformOrderSalesView> platform = platformRows(course, EVERYTHING_FROM, EVERYTHING_TO);
            List<OrderSalesView> perCourse = orderRepository.summarizeSales(TestOrganizations.ORG_A, course, CLOSED,
                    EVERYTHING_FROM, EVERYTHING_TO);
            assertThat(platform)
                    .extracting(OrderSalesView::getOfferId, OrderSalesView::getStatus,
                            OrderSalesView::getCancellationReason, OrderSalesView::getOrders)
                    .containsExactlyInAnyOrderElementsOf(perCourse.stream()
                            .map(r -> tuple(r.getOfferId(), r.getStatus(),
                                    r.getCancellationReason(), r.getOrders()))
                            .toList());
        }
        assertThat(platformRows(COURSE, EVERYTHING_FROM, EVERYTHING_TO).stream()
                .filter(r -> r.getStatus() == OrderStatus.CONFIRMED)
                .findFirst().orElseThrow().getCoins()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("plataforma (#272): deja fuera órdenes en curso y borradas, y respeta la ventana")
    void platformQueryShouldApplyTheSameFiltersAsTheCourseQuery() {
        seed(1L, OrderStatus.CONFIRMED, null, "10.00");
        seed(1L, OrderStatus.HOLD_GRANTED, null, "10.00");
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", SEPTEMBER, true);
        seed(COURSE, 1L, OrderStatus.CONFIRMED, null, "10.00", OCTOBER, false);

        List<PlatformOrderSalesView> rows = platformRows(COURSE, LocalDateTime.of(2026, 9, 1, 0, 0), OCTOBER);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getOrders()).isEqualTo(1L);
    }
}
