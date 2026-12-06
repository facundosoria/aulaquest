package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.sales.FailureCountDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OrderSalesView;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for {@link SalesSummaryRows}: the rules shared by the course and
 * platform sales summaries (access, period window, failure grouping).
 */
class SalesSummaryRowsTest {

    /** Application clock in UTC, like the production container. */
    private static final Clock UTC_CLOCK = Clock.fixed(Instant.parse("2026-11-20T15:00:00Z"), ZoneOffset.UTC);

    private record Row(OrderStatus status, OrderCancellationReason reason, long orders) implements OrderSalesView {
        @Override
        public Long getOfferId() {
            return 1L;
        }

        @Override
        public OrderStatus getStatus() {
            return status;
        }

        @Override
        public OrderCancellationReason getCancellationReason() {
            return reason;
        }

        @Override
        public Long getOrders() {
            return orders;
        }

        @Override
        public BigDecimal getCoins() {
            return BigDecimal.ZERO;
        }
    }

    @Test
    @DisplayName("closed statuses leave in-flight orders out")
    void closedStatuses() {
        assertThat(SalesSummaryRows.CLOSED_STATUSES).contains(OrderStatus.CONFIRMED, OrderStatus.CANCELLED,
                OrderStatus.EXPIRED, OrderStatus.REJECTED, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);
    }

    @Test
    @DisplayName("requireUserId fails closed on null or blank user id")
    void requireUserIdFailsClosed() {
        assertThatThrownBy(() -> SalesSummaryRows.requireUserId("C1", null))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatThrownBy(() -> SalesSummaryRows.requireUserId("C1", "  "))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatCode(() -> SalesSummaryRows.requireUserId("C1", "u1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("administrative roles read any course without a membership lookup")
    void adminsSkipMembership() {
        CourseMembershipService memberships = mock(CourseMembershipService.class);

        SalesSummaryRows.requireCourseReader(memberships, "C1", "u1", Set.of(UserRole.ADMIN));
        SalesSummaryRows.requireCourseReader(memberships, "C1", "u1", Set.of(UserRole.GESTOR));

        verifyNoInteractions(memberships);
    }

    @Test
    @DisplayName("a professor is checked against the course with READ access")
    void professorChecksMembership() {
        CourseMembershipService memberships = mock(CourseMembershipService.class);

        SalesSummaryRows.requireCourseReader(memberships, "C1", "u1", Set.of(UserRole.PROFESSOR));

        verify(memberships).requireProfessor("C1", "u1", CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("any other role is refused without touching memberships")
    void otherRolesRefused() {
        CourseMembershipService memberships = mock(CourseMembershipService.class);

        assertThatThrownBy(() -> SalesSummaryRows.requireCourseReader(memberships, "C1", "u1", Set.of()))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(memberships);
    }

    @Test
    @DisplayName("requireValidPeriod rejects from after to and accepts open or equal bounds")
    void validPeriod() {
        LocalDate day = LocalDate.of(2026, 10, 1);

        assertThatThrownBy(() -> SalesSummaryRows.requireValidPeriod(day.plusDays(1), day))
                .isInstanceOfSatisfying(InvalidRequestException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("from");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.MARKET_DATE_RANGE_INVALID);
                });
        assertThatCode(() -> SalesSummaryRows.requireValidPeriod(day, day)).doesNotThrowAnyException();
        assertThatCode(() -> SalesSummaryRows.requireValidPeriod(null, day)).doesNotThrowAnyException();
        assertThatCode(() -> SalesSummaryRows.requireValidPeriod(day, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the window is the Argentine day: 03:00 to 03:00 of the next day with the clock in UTC (#14342)")
    void window() {
        LocalDate day = LocalDate.of(2026, 11, 17);

        assertThat(SalesSummaryRows.windowStart(day, UTC_CLOCK)).isEqualTo(LocalDateTime.of(2026, 11, 17, 3, 0));
        assertThat(SalesSummaryRows.windowEnd(day, UTC_CLOCK)).isEqualTo(LocalDateTime.of(2026, 11, 18, 3, 0));
    }

    @Test
    @DisplayName("with the clock in Argentina the window is midnight to midnight")
    void windowInArgentina() {
        LocalDate day = LocalDate.of(2026, 11, 17);
        Clock clock = Clock.fixed(Instant.parse("2026-11-20T15:00:00Z"),
                ZoneId.of("America/Argentina/Buenos_Aires"));

        assertThat(SalesSummaryRows.windowStart(day, clock)).isEqualTo(LocalDateTime.of(2026, 11, 17, 0, 0));
        assertThat(SalesSummaryRows.windowEnd(day, clock)).isEqualTo(LocalDateTime.of(2026, 11, 18, 0, 0));
    }

    @Test
    @DisplayName("an open period uses far bounds instead of null")
    void openWindow() {
        assertThat(SalesSummaryRows.windowStart(null, UTC_CLOCK)).isEqualTo(LocalDateTime.of(1970, 1, 1, 0, 0));
        assertThat(SalesSummaryRows.windowEnd(null, UTC_CLOCK)).isEqualTo(LocalDateTime.of(9999, 1, 1, 0, 0));
    }

    @Test
    @DisplayName("with only 'from' the window starts on that Argentine day and has no end")
    void windowWithOnlyFrom() {
        assertThat(SalesSummaryRows.windowStart(LocalDate.of(2026, 11, 17), UTC_CLOCK))
                .isEqualTo(LocalDateTime.of(2026, 11, 17, 3, 0));
        assertThat(SalesSummaryRows.windowEnd(null, UTC_CLOCK)).isEqualTo(LocalDateTime.of(9999, 1, 1, 0, 0));
    }

    @Test
    @DisplayName("offerName falls back from custom name to item type to null")
    void offerName() {
        CourseCatalogOfferEntity offer = new CourseCatalogOfferEntity();
        assertThat(SalesSummaryRows.offerName(null)).isNull();
        assertThat(SalesSummaryRows.offerName(offer)).isNull();
        offer.setCustomName("  ");
        assertThat(SalesSummaryRows.offerName(offer)).isNull();
        offer.setCustomName("Combo");
        assertThat(SalesSummaryRows.offerName(offer)).isEqualTo("Combo");
    }

    @Test
    @DisplayName("failureCounts skips confirmed orders and sums per reason, most frequent first then by name")
    void failureCounts() {
        List<FailureCountDto> counts = SalesSummaryRows.failureCounts(List.of(
                new Row(OrderStatus.CONFIRMED, null, 100),
                new Row(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, 2),
                new Row(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, 3),
                new Row(OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED, 5),
                new Row(OrderStatus.EXPIRED, null, 1),
                new Row(OrderStatus.REJECTED, null, 1)));

        assertThat(counts).extracting(FailureCountDto::getReason, FailureCountDto::getCount)
                .containsExactly(tuple("HOLD_NOT_SETTLED", 5L), tuple("INSUFFICIENT_FUNDS", 5L),
                        tuple("EXPIRED", 1L), tuple("REJECTED", 1L));
    }

    @Test
    @DisplayName("a legacy cancelled order without reason counts as a provisioning failure")
    void legacyCancelled() {
        List<FailureCountDto> counts = SalesSummaryRows.failureCounts(
                List.of(new Row(OrderStatus.CANCELLED, null, 4)));

        assertThat(counts).singleElement().satisfies(c -> {
            assertThat(c.getReason()).isEqualTo("ITEM_PROVISION_FAILED");
            assertThat(c.getCount()).isEqualTo(4L);
        });
    }

    @Test
    @DisplayName("failureCounts of no rows is empty")
    void failureCountsEmpty() {
        assertThat(SalesSummaryRows.failureCounts(List.of())).isEmpty();
    }
}
