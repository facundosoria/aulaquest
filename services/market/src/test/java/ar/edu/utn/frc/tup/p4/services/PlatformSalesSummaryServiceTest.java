package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.sales.PlatformSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.SummaryDataStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.PlatformOrderSalesView;
import ar.edu.utn.frc.tup.p4.services.impl.PlatformSalesSummaryServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PlatformSalesSummaryServiceImpl} (issue #272).
 */
@ExtendWith(MockitoExtension.class)
class PlatformSalesSummaryServiceTest {

    private static final String ADMIN_ID = "usr-admin-001";
    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    private PlatformSalesSummaryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PlatformSalesSummaryServiceImpl(orderRepository, offerRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** Plain implementation of the grouped-row projection. */
    private record Row(String courseId, Long offerId, OrderStatus status, OrderCancellationReason reason,
            long orders, String coins) implements PlatformOrderSalesView {

        @Override
        public String getCourseId() {
            return courseId;
        }

        @Override
        public Long getOfferId() {
            return offerId;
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
            return new BigDecimal(coins);
        }
    }

    private static CourseCatalogOfferEntity offer(Long id, String name, ItemType type) {
        return CourseCatalogOfferEntity.builder().id(id).customName(name).itemType(type).build();
    }

    private PlatformSalesSummaryDto summarize(String roles) {
        return service.getSalesSummary(TestOrganizations.ORG_A, null, null, ADMIN_ID, UserRole.fromHeader(roles));
    }

    @Test
    @DisplayName("suma los cursos: monedas, confirmadas, fallidas por motivo, cursos con ventas y ofertas más vendidas")
    void shouldAddEveryCourse() {
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(List.of(
                new Row("COURSE_A", 1L, OrderStatus.CONFIRMED, null, 12, "600.00"),
                new Row("COURSE_A", 2L, OrderStatus.CONFIRMED, null, 5, "250.00"),
                new Row("COURSE_B", 9L, OrderStatus.CONFIRMED, null, 7, "70.00"),
                new Row("COURSE_A", 2L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, 3, "150.00"),
                new Row("COURSE_B", 9L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, 1, "10.00"),
                new Row("COURSE_B", 9L, OrderStatus.CANCELLED, null, 2, "20.00"),
                new Row("COURSE_C", 4L, OrderStatus.EXPIRED, null, 1, "5.00")));
        when(offerRepository.findAllById(any())).thenReturn(List.of(
                offer(1L, "Escudo", ItemType.SHIELD), offer(2L, null, ItemType.BOOST_XP), offer(9L, " ", ItemType.LIFE)));

        PlatformSalesSummaryDto summary = summarize("ADMIN");

        assertThat(summary.getStatus()).isEqualTo(SummaryDataStatus.OK);
        assertThat(summary.getGeneratedAt()).isEqualTo(NOW);
        assertThat(summary.getTotalCoinsSpent()).isEqualByComparingTo("920.00");
        assertThat(summary.getConfirmedOrders()).isEqualTo(24L);
        assertThat(summary.getFailedOrders()).isEqualTo(7L);
        assertThat(summary.getCoursesWithSales()).isEqualTo(2L);
        assertThat(summary.getTopOffers())
                .extracting("courseId", "offerId", "offerName", "unitsSold")
                .containsExactly(tuple("COURSE_A", 1L, "Escudo", 12L), tuple("COURSE_B", 9L, "LIFE", 7L),
                        tuple("COURSE_A", 2L, "BOOST_XP", 5L));
        assertThat(summary.getFailures())
                .extracting("reason", "count")
                .containsExactly(tuple("INSUFFICIENT_FUNDS", 4L), tuple("ITEM_PROVISION_FAILED", 2L),
                        tuple("EXPIRED", 1L));
    }

    @Test
    @DisplayName("devuelve como mucho 10 ofertas, las más vendidas, y solo busca el nombre de esas")
    @SuppressWarnings("unchecked")
    void shouldKeepTheTenBestSellers() {
        List<PlatformOrderSalesView> rows = new ArrayList<>();
        for (long offerId = 1; offerId <= 12; offerId++) {
            rows.add(new Row("COURSE_A", offerId, OrderStatus.CONFIRMED, null, offerId, "1.00"));
        }
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(rows);
        when(offerRepository.findAllById(any())).thenReturn(List.of());

        PlatformSalesSummaryDto summary = summarize("GESTOR");

        assertThat(summary.getTopOffers()).hasSize(10);
        assertThat(summary.getTopOffers().get(0).getOfferId()).isEqualTo(12L);
        assertThat(summary.getTopOffers().get(9).getOfferId()).isEqualTo(3L);
        assertThat(summary.getConfirmedOrders()).isEqualTo(78L);
        ArgumentCaptor<Iterable<Long>> ids = ArgumentCaptor.forClass(Iterable.class);
        verify(offerRepository).findAllById(ids.capture());
        assertThat(ids.getValue()).hasSize(10).doesNotContain(1L, 2L);
    }

    @Test
    @DisplayName("sin compras cerradas: contadores en cero, listas vacías y status NO_DATA")
    void shouldAnswerNoDataWhenNothingClosed() {
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(List.of());

        PlatformSalesSummaryDto summary = summarize("ADMIN");

        assertThat(summary.getStatus()).isEqualTo(SummaryDataStatus.NO_DATA);
        assertThat(summary.getTotalCoinsSpent()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(summary.getConfirmedOrders()).isZero();
        assertThat(summary.getFailedOrders()).isZero();
        assertThat(summary.getCoursesWithSales()).isZero();
        assertThat(summary.getTopOffers()).isEmpty();
        assertThat(summary.getFailures()).isEmpty();
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("solo fallas: status OK, sin ventas ni cursos con ventas")
    void shouldAnswerOkWithOnlyFailures() {
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(List.of(
                new Row("COURSE_A", 1L, OrderStatus.EXPIRED, null, 2, "20.00")));

        PlatformSalesSummaryDto summary = summarize("ADMIN");

        assertThat(summary.getStatus()).isEqualTo(SummaryDataStatus.OK);
        assertThat(summary.getCoursesWithSales()).isZero();
        assertThat(summary.getFailedOrders()).isEqualTo(2L);
    }

    @Test
    @DisplayName("consulta el período pedido en días argentinos (03:00 UTC a 03:00 UTC) y lo devuelve")
    void shouldQueryTheRequestedPeriod() {
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(List.of());

        PlatformSalesSummaryDto summary = service.getSalesSummary(TestOrganizations.ORG_A, LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), ADMIN_ID, UserRole.fromHeader("ADMIN"));

        verify(orderRepository).summarizePlatformSales(eq(TestOrganizations.ORG_A), anyList(),
                eq(LocalDateTime.of(2026, 9, 1, 3, 0)),
                eq(LocalDateTime.of(2026, 10, 1, 3, 0)));
        assertThat(summary.getFrom()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(summary.getTo()).isEqualTo(LocalDate.of(2026, 9, 30));
    }

    @Test
    @DisplayName("consulta las ventas solo en la organización solicitante")
    void shouldQueryOnlyTheCallerOrganization() {
        when(orderRepository.summarizePlatformSales(any(), anyList(), any(), any())).thenReturn(List.of());

        summarize("ADMIN");

        verify(orderRepository).summarizePlatformSales(eq(TestOrganizations.ORG_A), anyList(), any(), any());
    }

    @Test
    @DisplayName("'from' posterior a 'to' es 400 sin consultar órdenes")
    void shouldRejectAnInvertedPeriod() {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, LocalDate.of(2026, 10, 2),
                LocalDate.of(2026, 10, 1),
                ADMIN_ID, UserRole.fromHeader("ADMIN")))
                .isInstanceOf(InvalidRequestException.class);
        verifyNoInteractions(orderRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "MS", "PROFESSOR,NOT_ADMIN"})
    @DisplayName("un rol que no es ADMIN ni GESTOR es 403 sin consultar órdenes")
    void shouldRejectOtherRoles(String roles) {
        assertThatThrownBy(() -> summarize(roles)).isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(orderRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("ADMIN sin X-User-Id es 403 (falla cerrado)")
    void shouldRejectAMissingUserId(String userId) {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, null, null, userId,
                UserRole.fromHeader("ADMIN")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(orderRepository);
    }
}
