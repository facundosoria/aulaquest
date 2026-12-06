package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderSalesView;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesSummaryServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CourseSalesSummaryServiceImpl} (US-1053).
 */
@ExtendWith(MockitoExtension.class)
class CourseSalesSummaryServiceTest {

    private static final String COURSE = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = "201";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private CourseMembershipService courseMembershipService;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    private CourseSalesSummaryServiceImpl service;

    /** Built by hand: the application clock (UTC, like production) is not a mock. */
    @BeforeEach
    void setUp() {
        service = new CourseSalesSummaryServiceImpl(orderRepository, offerRepository, courseMembershipService,
                courseMarketAvailabilityService, Clock.fixed(Instant.parse("2026-11-20T15:00:00Z"), ZoneOffset.UTC));
    }

    /** Plain implementation of the grouped-row projection. */
    private record Row(Long offerId, OrderStatus status, OrderCancellationReason reason, long orders,
            String coins) implements OrderSalesView {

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
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(id).customName(name).itemType(type).build();
    }

    @Test
    @DisplayName("un docente que dicta el curso recibe ofertas, totales y fallas por motivo (empates por orden alfabético)")
    void shouldBuildTheSummaryForTheProfessorOfTheCourse() {
        when(orderRepository.summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(), any(), any())).thenReturn(List.of(
                new Row(1L, OrderStatus.CONFIRMED, null, 12, "600.00"),
                new Row(2L, OrderStatus.CONFIRMED, null, 5, "250.00"),
                new Row(2L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, 3, "150.00"),
                new Row(1L, OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED, 1, "50.00"),
                new Row(1L, OrderStatus.CANCELLED, null, 2, "100.00"),
                new Row(2L, OrderStatus.CANCELLED, OrderCancellationReason.ITEM_PROVISION_FAILED, 1, "50.00"),
                new Row(1L, OrderStatus.EXPIRED, null, 1, "50.00")));
        when(offerRepository.findAllById(any())).thenReturn(List.of(
                offer(1L, "Escudo", ItemType.SHIELD), offer(2L, null, ItemType.BOOST_XP)));

        CourseSalesSummaryDto summary = service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        assertThat(summary.getCourseId()).isEqualTo(COURSE);
        assertThat(summary.getConfirmedOrders()).isEqualTo(17L);
        assertThat(summary.getTotalCoinsSpent()).isEqualByComparingTo("850.00");
        assertThat(summary.getOffers()).extracting("offerId", "offerName", "unitsSold")
                .containsExactly(
                        tuple(1L, "Escudo", 12L),
                        tuple(2L, "BOOST_XP", 5L));
        assertThat(summary.getFailedOrders()).isEqualTo(8L);
        assertThat(summary.getFailures()).extracting("reason", "count")
                .containsExactly(
                        tuple("INSUFFICIENT_FUNDS", 3L),
                        tuple("ITEM_PROVISION_FAILED", 3L),
                        tuple("EXPIRED", 1L),
                        tuple("HOLD_NOT_SETTLED", 1L));
        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("un período sin compras se devuelve en cero, sin error")
    void shouldReturnZerosWhenThereAreNoPurchases() {
        when(orderRepository.summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(), any(), any())).thenReturn(List.of());

        CourseSalesSummaryDto summary = service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        assertThat(summary.getTotalCoinsSpent()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(summary.getConfirmedOrders()).isZero();
        assertThat(summary.getFailedOrders()).isZero();
        assertThat(summary.getOffers()).isEmpty();
        assertThat(summary.getFailures()).isEmpty();
        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("el período son días argentinos: con el reloj en UTC va de las 03:00 de 'from' a las 03:00 del día siguiente a 'to'")
    void shouldTurnTheDatesIntoAWindowThatIncludesTheLastDay() {
        when(orderRepository.summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(), any(), any())).thenReturn(List.of());

        CourseSalesSummaryDto summary = service.getSalesSummary(TestOrganizations.ORG_A, COURSE, LocalDate.of(2026, 9, 1),
                LocalDate.of(2026, 9, 30), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR"));

        verify(orderRepository).summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(),
                eq(LocalDateTime.of(2026, 9, 1, 3, 0)), eq(LocalDateTime.of(2026, 10, 1, 3, 0)));
        assertThat(summary.getFrom()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(summary.getTo()).isEqualTo(LocalDate.of(2026, 9, 30));
        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("un docente que no dicta el curso es rechazado y no se consulta nada")
    void shouldRejectAProfessorWhoDoesNotTeachTheCourse() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE))
                .when(courseMembershipService).requireProfessor(COURSE, "prof-unassigned", CourseAccessLevel.READ);

        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, "prof-unassigned", UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verify(courseMembershipService).requireProfessor(COURSE, "prof-unassigned", CourseAccessLevel.READ);
        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("sin usuario o con un rol que no es de docente se rechaza")
    void shouldRejectWhenThereIsNoUserOrTheRoleIsNotProfessor() {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, null, UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader("STUDENT")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verifyNoInteractions(courseMembershipService, orderRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    @DisplayName("ADMIN sin usuario recibe un mensaje neutro y no se consulta a Cursos (US-7362)")
    void shouldRejectAnAdministratorWithoutUserIdWithANeutralMessage(String userId) {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, userId, UserRole.fromHeader("ADMIN")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class)
                .hasMessage("No se recibió el identificador del usuario para consultar las ventas del curso " + COURSE);

        verifyNoInteractions(courseMarketAvailabilityService, orderRepository);
    }

    @Test
    @DisplayName("un rol que solo contiene ADMIN o GESTOR no saltea la asignación del docente")
    void shouldNotLetARoleThatMerelyContainsAnAdministrativeNameSkipTheAssignmentCheck() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE))
                .when(courseMembershipService).requireProfessor(eq(COURSE), eq("prof-unassigned"), any());
        for (String roles : List.of("PROFESSOR,NOT_ADMIN", "PROFESSOR,ADMINISTRATIVE", "PROFESSOR,GESTORIA",
                "NOT_ADMIN", "admin")) {
            assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, "prof-unassigned", UserRole.fromHeader(roles)))
                    .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        }

        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("sin cabecera de roles se rechaza (fail closed)")
    void shouldRejectWhenThereIsNoRolesHeader() {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader(null)))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader(" ")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("ADMIN y GESTOR consultan cualquier curso sin pasar por la asignación")
    void shouldLetAdministrativeRolesSkipTheAssignmentCheck() {
        when(orderRepository.summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(), any(), any())).thenReturn(List.of());

        service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, "1", UserRole.fromHeader("ADMIN"));
        service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, "2", UserRole.fromHeader("ROLE_GESTOR"));

        verifyNoInteractions(courseMembershipService);
    }

    @Test
    @DisplayName("'from' posterior a 'to' es un error de validación")
    void shouldRejectAnInvertedPeriod() {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 9, 1), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("fieldCode").isEqualTo(ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode.MARKET_DATE_RANGE_INVALID);

        verifyNoInteractions(orderRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("US-7362 T03: ADMIN o GESTOR con id de usuario vacío son rechazados antes de Cursos")
    void administrativeRoleWithBlankUserIdShouldBeRejectedBeforeCursos(String blankUserId) {
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, 
                COURSE, null, null, blankUserId, UserRole.fromHeader("ROLE_ADMIN")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, 
                COURSE, null, null, blankUserId, UserRole.fromHeader("ROLE_GESTOR")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verifyNoInteractions(courseMarketAvailabilityService, courseMembershipService, orderRepository);
    }

    @Test
    @DisplayName("US-7362 T03: curso con mercado deshabilitado rechaza con 403 CourseMarketDisabledException antes de fechas")
    void disabledMarketThrowsCourseMarketDisabledExceptionBeforeDatesOrAccess() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE, PROFESSOR_ID))
                .thenThrow(new CourseMarketDisabledException(COURSE));

        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 9, 1), PROFESSOR_ID, UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(CourseMarketDisabledException.class);

        verifyNoInteractions(courseMembershipService, orderRepository);
    }

    @Test
    @DisplayName("US-7362 T03: propaga 503 CourseServiceUnavailableException")
    void cursosUnavailablePropagatesException() {
        when(courseMarketAvailabilityService.requireEnabled(COURSE, PROFESSOR_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID, UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verifyNoInteractions(courseMembershipService, orderRepository);
    }

    @Test
    @DisplayName("US-7373 T03: membresía PROFESSOR_READ_ONLY con can_read permite consultar el resumen de ventas")
    void shouldAllowProfessorReadOnlyMembershipWithReadAccess() {
        when(orderRepository.summarizeSales(eq(TestOrganizations.ORG_A), eq(COURSE), anyList(), any(), any())).thenReturn(List.of());

        CourseSalesSummaryDto summary = service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID,
                UserRole.fromHeader("PROFESSOR"));

        assertThat(summary.getCourseId()).isEqualTo(COURSE);
        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
    }

    @Test
    @DisplayName("US-7373 T03: membresía GESTOR rechaza con 403 professor-not-assigned cuando llama como profesor")
    void shouldRejectWhenMembershipRoleIsGestor() {
        doThrow(new ProfessorNotAssignedToCourseException("El docente no está asignado al curso " + COURSE))
                .when(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);

        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID,
                UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("US-7373 T03: caída de Cursos en requireProfessor se propaga como 503")
    void shouldPropagateCourseServiceUnavailableExceptionFromMembershipService() {
        doThrow(new CourseServiceUnavailableException())
                .when(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);

        assertThatThrownBy(() -> service.getSalesSummary(TestOrganizations.ORG_A, COURSE, null, null, PROFESSOR_ID,
                UserRole.fromHeader("PROFESSOR")))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verify(courseMembershipService).requireProfessor(COURSE, PROFESSOR_ID, CourseAccessLevel.READ);
        verifyNoInteractions(orderRepository);
    }
}
