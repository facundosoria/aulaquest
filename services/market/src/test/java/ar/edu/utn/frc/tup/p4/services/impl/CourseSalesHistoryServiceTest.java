package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesHistoryService.SalesHistoryFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CourseSalesHistoryService: purchase history of a course")
class CourseSalesHistoryServiceTest {

    private static final String COURSE = "C1";
    private static final String PROF = "prof-1";
    private static final Set<UserRole> PROFESSOR = Set.of(UserRole.PROFESSOR);
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 30, 14, 0);

    @Mock private OrderRepository orders;
    @Mock private CourseMembershipService memberships;
    @Mock private CourseMarketAvailabilityService market;
    @Mock private CohortStudentNames names;

    private CourseSalesHistoryService service;

    @BeforeEach
    void setUp() {
        service = new CourseSalesHistoryService(orders, memberships, market, names,
                Clock.fixed(Instant.parse("2026-11-20T15:00:00Z"), ZoneOffset.UTC));
        lenient().when(names.of(ORG_A, COURSE)).thenReturn(Map.of("u-1", "Ana Pérez"));
    }

    private static OrderEntity direct(long id, String student, long offerId, String name, String price, int minutes) {
        return OrderEntity.builder().id(id).organizationId(ORG_A).courseId(COURSE).studentId(student)
                .orderKind(OrderKind.DIRECT).offerId(offerId).offerName(name).itemType(ItemType.SHIELD)
                .appliedPrice(new BigDecimal(price)).status(OrderStatus.CONFIRMED)
                .createdAt(T0.plusMinutes(minutes)).build();
    }

    private static OrderEntity chest(long id, String student, long chestId, String price, int minutes) {
        return OrderEntity.builder().id(id).organizationId(ORG_A).courseId(COURSE).studentId(student)
                .orderKind(OrderKind.CHEST).chestId(chestId).offerName("Cofre dorado")
                .appliedPrice(new BigDecimal(price)).status(OrderStatus.CONFIRMED)
                .createdAt(T0.plusMinutes(minutes)).build();
    }

    private static SalesHistoryFilter filter(String student, Long offer, Long chest, String sort) {
        return new SalesHistoryFilter(student, offer, chest, null, null, sort, 0, 20, null);
    }

    private void period(OrderEntity... rows) {
        when(orders.findConfirmedInWindow(eq(ORG_A), eq(COURSE), any(), any())).thenReturn(List.of(rows));
    }

    @Test
    @DisplayName("lists every confirmed order newest first, with names, totals and facets of the period")
    void history_should_listNewestFirst_withTotalsAndFacets() {
        OrderEntity lives = direct(1, "u-1", 5, "Vidas", "50.00", 0);
        lives.setQuantity(3);
        period(lives, chest(2, "u-2", 7, "80.00", 10), direct(3, "u-1", 5, "Vidas", "50.00", 20));

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, filter(null, null, null, null), PROF,
                PROFESSOR);

        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(3L, 2L, 1L);
        CourseSalesHistoryDto.Order chestRow = result.content().get(1);
        assertThat(chestRow.orderKind()).isEqualTo(OrderKind.CHEST);
        assertThat(chestRow.chestId()).isEqualTo(7L);
        assertThat(chestRow.offerId()).isNull();
        assertThat(chestRow.itemType()).isNull();
        assertThat(chestRow.itemName()).isEqualTo("Cofre dorado");
        assertThat(chestRow.displayName()).isNull();
        assertThat(result.content().get(0).displayName()).isEqualTo("Ana Pérez");
        assertThat(result.content().get(2).units()).isEqualTo(3);
        assertThat(result.totals()).isEqualTo(new CourseSalesHistoryDto.Totals(3, 5, new BigDecimal("180.00")));
        assertThat(result.page().totalElements()).isEqualTo(3);
        assertThat(result.page().totalPages()).isEqualTo(1);
        assertThat(result.facets().students()).extracting(CourseSalesHistoryDto.StudentFacet::studentId)
                .containsExactly("u-1", "u-2");
        assertThat(result.facets().students().getFirst().coinsSpent()).isEqualByComparingTo("100.00");
        assertThat(result.facets().items()).extracting(CourseSalesHistoryDto.ItemFacet::orderKind)
                .containsExactly(OrderKind.DIRECT, OrderKind.CHEST);
        assertThat(result.facets().items().getFirst().units()).isEqualTo(4);
        verify(market).requireEnabled(COURSE, PROF);
        verify(memberships).requireProfessor(COURSE, PROF, CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("purchased_at leaves as an instant: 22:00 ART on the 17th, stored 18T01:00 in UTC (Task #14349)")
    void history_should_sendThePurchaseTimeAsAnInstant() {
        OrderEntity late = direct(1, "u-1", 5, "Vidas", "50.00", 0);
        late.setCreatedAt(LocalDateTime.of(2026, 11, 18, 1, 0));
        period(late);

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, filter(null, null, null, null), PROF,
                PROFESSOR);

        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::purchasedAt)
                .containsExactly(Instant.parse("2026-11-18T01:00:00Z"));
    }

    @Test
    @DisplayName("the student filter narrows rows, totals and items, but not the student facet")
    void history_should_filterByStudent_keepingEveryBuyerInTheFacet() {
        period(direct(1, "u-1", 5, "Escudo", "50.00", 0), chest(2, "u-2", 7, "80.00", 10));

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, filter("u-2", null, null, null), PROF,
                PROFESSOR);

        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(2L);
        assertThat(result.totals().coinsSpent()).isEqualByComparingTo("80.00");
        assertThat(result.facets().students()).hasSize(2);
        assertThat(result.facets().items()).singleElement()
                .extracting(CourseSalesHistoryDto.ItemFacet::chestId).isEqualTo(7L);
    }

    @Test
    @DisplayName("offer_id and chest_id filter rows and buyers, but not the item facet")
    void history_should_filterByItem_keepingEveryItemInTheFacet() {
        period(direct(1, "u-1", 5, "Escudo", "50.00", 0), chest(2, "u-2", 7, "80.00", 10),
                direct(3, "u-2", 6, "Poción", "20.00", 5));

        CourseSalesHistoryDto byOffer = service.history(ORG_A, COURSE, filter(null, 5L, null, null), PROF,
                PROFESSOR);
        CourseSalesHistoryDto byChest = service.history(ORG_A, COURSE, filter(null, null, 7L, null), PROF,
                PROFESSOR);

        assertThat(byOffer.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(1L);
        assertThat(byOffer.facets().students()).extracting(CourseSalesHistoryDto.StudentFacet::studentId)
                .containsExactly("u-1");
        assertThat(byOffer.facets().items()).hasSize(3);
        assertThat(byChest.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(2L);
    }

    @Test
    @DisplayName("orders by coins spent and pages the filtered set")
    void history_should_sortByCoins_andPage() {
        period(direct(1, "u-1", 5, "A", "50.00", 0), direct(2, "u-1", 5, "A", "10.00", 1),
                direct(3, "u-1", 5, "A", "30.00", 2));

        CourseSalesHistoryDto asc = service.history(ORG_A, COURSE,
                new SalesHistoryFilter(null, null, null, null, null, "coins_spent,asc", 1, 2, null), PROF, PROFESSOR);
        CourseSalesHistoryDto desc = service.history(ORG_A, COURSE, filter(null, null, null, "coins_spent,desc"),
                PROF, PROFESSOR);
        CourseSalesHistoryDto oldest = service.history(ORG_A, COURSE, filter(null, null, null, "purchased_at,asc"),
                PROF, PROFESSOR);

        assertThat(asc.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(1L);
        assertThat(asc.page().totalPages()).isEqualTo(2);
        assertThat(asc.totals().orders()).isEqualTo(3);
        assertThat(desc.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(1L, 3L, 2L);
        assertThat(oldest.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("passes the inclusive period as the same Argentine-day window as the sales summary")
    void history_should_queryTheSummaryWindow() {
        period();

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, new SalesHistoryFilter(null, null, null,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), null, 0, 20, null), PROF, PROFESSOR);

        verify(orders).findConfirmedInWindow(ORG_A, COURSE, LocalDateTime.of(2026, 9, 1, 3, 0),
                LocalDateTime.of(2026, 10, 1, 3, 0));
        assertThat(result.content()).isEmpty();
        assertThat(result.totals().coinsSpent()).isEqualByComparingTo("0");
        verifyNoInteractions(names);
    }

    @ParameterizedTest
    @ValueSource(strings = {"purchased_at", "price,desc", "coins_spent,up", "purchased_at,desc,x"})
    @DisplayName("rejects an unknown sort with 400")
    void history_should_rejectUnknownSort(String sort) {
        assertThatThrownBy(() -> service.history(ORG_A, COURSE, filter(null, null, null, sort), PROF, PROFESSOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("rejects a negative page and a size below one")
    void history_should_rejectBadPages() {
        assertThatThrownBy(() -> service.history(ORG_A, COURSE,
                new SalesHistoryFilter(null, null, null, null, null, null, -1, 20, null), PROF, PROFESSOR))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.history(ORG_A, COURSE,
                new SalesHistoryFilter(null, null, null, null, null, null, 0, 0, null), PROF, PROFESSOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("refuses a student before reading any order, and lets ADMIN in without membership")
    void history_should_applyTheSummaryAccessRules() {
        assertThatThrownBy(() -> service.history(ORG_A, COURSE, filter(null, null, null, null), "s-1",
                Set.of(UserRole.STUDENT))).isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(orders);

        period();
        service.history(ORG_A, COURSE, filter(null, null, null, null), "admin", Set.of(UserRole.ADMIN));
        verifyNoInteractions(memberships);
    }

    @Test
    @DisplayName("order_ref reads only those orders and narrows the page, totals and facets to them (#437)")
    void history_should_readOnlyRequestedOrders_whenOrderRefIsGiven() {
        OrderEntity lives = direct(1, "u-1", 5, "Vidas", "50.00", 0);
        OrderEntity gold = chest(2, "u-2", 7, "80.00", 10);
        lives.setOrderRef(UUID.randomUUID());
        gold.setOrderRef(UUID.randomUUID());
        UUID missing = UUID.randomUUID();
        when(orders.findConfirmedInWindowByOrderRefIn(eq(ORG_A), eq(COURSE), any(), any(),
                eq(Set.of(lives.getOrderRef(), gold.getOrderRef(), missing)))).thenReturn(List.of(lives, gold));

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, new SalesHistoryFilter(null, null, null,
                null, null, null, 0, 20, List.of(lives.getOrderRef(), gold.getOrderRef(), missing,
                lives.getOrderRef())), PROF, PROFESSOR);

        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::orderRef)
                .containsExactly(gold.getOrderRef(), lives.getOrderRef());
        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::orderKind)
                .containsExactly(OrderKind.CHEST, OrderKind.DIRECT);
        assertThat(result.totals()).isEqualTo(new CourseSalesHistoryDto.Totals(2, 2, new BigDecimal("130.00")));
        assertThat(result.facets().students()).hasSize(2);
        assertThat(result.facets().items()).hasSize(2);
        verify(orders, never()).findConfirmedInWindow(any(), any(), any(), any());
    }

    @Test
    @DisplayName("order_ref combines with the other filters (#437)")
    void history_should_combineOrderRefWithStudentFilter() {
        OrderEntity own = direct(1, "u-1", 5, "Vidas", "50.00", 0);
        OrderEntity other = direct(2, "u-2", 5, "Vidas", "50.00", 10);
        when(orders.findConfirmedInWindowByOrderRefIn(eq(ORG_A), eq(COURSE), any(), any(), any()))
                .thenReturn(List.of(own, other));

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, new SalesHistoryFilter("u-1", null, null,
                null, null, null, 0, 20, List.of(UUID.randomUUID(), UUID.randomUUID())), PROF, PROFESSOR);

        assertThat(result.content()).extracting(CourseSalesHistoryDto.Order::orderId).containsExactly(1L);
        assertThat(result.facets().students()).hasSize(2);
    }

    @Test
    @DisplayName("an empty order_ref list is no filter (#437)")
    void history_should_readWholePeriod_whenOrderRefListIsEmpty() {
        period(direct(1, "u-1", 5, "Vidas", "50.00", 0));

        CourseSalesHistoryDto result = service.history(ORG_A, COURSE, new SalesHistoryFilter(null, null, null,
                null, null, null, 0, 20, List.of()), PROF, PROFESSOR);

        assertThat(result.content()).hasSize(1);
        verify(orders, never()).findConfirmedInWindowByOrderRefIn(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("rejects more than 100 distinct order_ref with 400 before reading orders (#437)")
    void history_should_rejectTooManyOrderRefs() {
        List<UUID> refs = new ArrayList<>();
        for (int i = 0; i <= OrderRefFilter.MAX_VALUES; i++) {
            refs.add(UUID.randomUUID());
        }

        assertThatThrownBy(() -> service.history(ORG_A, COURSE, new SalesHistoryFilter(null, null, null,
                null, null, null, 0, 20, refs), PROF, PROFESSOR))
                .isInstanceOf(InvalidRequestException.class)
                .hasFieldOrPropertyWithValue("field", "order_ref")
                .hasFieldOrPropertyWithValue("fieldCode", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        verifyNoInteractions(orders);
    }
}
