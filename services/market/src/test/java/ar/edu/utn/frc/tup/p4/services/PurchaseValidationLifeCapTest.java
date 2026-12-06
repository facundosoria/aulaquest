package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRejectionMessageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseValidationServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Life-cap validation before the hold (US-6268 T02): the student may buy at
 * most {@code max(0, maxLives - currentLives)} lives.
 */
@ExtendWith(MockitoExtension.class)
class PurchaseValidationLifeCapTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    @Mock
    private CourseMembershipService courseMembershipService;

    @Mock
    private AccountingEquipSummaryClient accountingEquipSummaryClient;

    @Mock
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    private PurchaseValidationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PurchaseValidationServiceImpl(courseMembershipService, accountingEquipSummaryClient, courseLifeParametersClient,
                new OrderRejectionMessageServiceImpl(), orderRepository, courseMarketAvailabilityService);
    }

    private void givenCurrentLives(int currentLives) {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(currentLives, 0)));
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(3);
    }

    @Test
    void buysTwoLivesWhenTheCourseMaximumIsFive() {
        givenCurrentLives(3);
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(5);

        assertThatCode(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 2))
                .doesNotThrowAnyException();
    }

    @Test
    void usesTheMaximumOfEachCourseAndReadsUpdates() {
        givenCurrentLives(3);
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(5, 3);
        String otherCourse = "OTHER_COURSE";
        when(accountingEquipSummaryClient.getEquipSummary(otherCourse, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(3, 0)));
        when(courseLifeParametersClient.getMaxLives(otherCourse)).thenReturn(4);

        assertThatCode(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 2))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, otherCourse, STUDENT_ID, 2))
                .isInstanceOfSatisfying(LifeCapReachedException.class,
                        ex -> org.assertj.core.api.Assertions.assertThat(ex.getRemainingLives()).isEqualTo(1));
        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOf(LifeCapReachedException.class);
    }

    @Test
    void refusesWithoutAReadableCourseMaximum() {
        givenCurrentLives(3);
        when(courseLifeParametersClient.getMaxLives(COURSE_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 2))
                .isInstanceOf(CourseServiceUnavailableException.class);
        verifyNoInteractions(orderRepository);
    }

    @Test
    void respectsAZeroMaximum() {
        givenCurrentLives(0);
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(0);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOf(LifeCapReachedException.class);
    }

    @ParameterizedTest(name = "current={0}, requested={1}")
    @CsvSource({"0,1", "0,3", "2,1", "1,2"})
    @DisplayName("Given the purchase fits under PAR-12, when validated, then it passes")
    void passesUnderCap(int currentLives, int requestedLives) {
        givenCurrentLives(currentLives);

        assertThatCode(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, requestedLives)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Given the student is at the cap, when validated, then LIFE_CAP_REACHED with the no-charge message")
    void rejectsAtCap() {
        givenCurrentLives(3);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex -> {
                    org.assertj.core.api.Assertions.assertThat(ex.getReason())
                            .isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
                    org.assertj.core.api.Assertions.assertThat(ex.getRemainingLives()).isZero();
                })
                .hasMessage("Ya alcanzaste el máximo de vidas permitido en este curso. No se te cobró nada.");
    }

    @Test
    @DisplayName("Given every life is reserved by attempts awaiting correction, when validated, then the message says so")
    void rejectsAtCapWithReservedLives() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(3, 3)));
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(3);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex -> {
                    org.assertj.core.api.Assertions.assertThat(ex.getReason())
                            .isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
                    org.assertj.core.api.Assertions.assertThat(ex.getRemainingLives()).isZero();
                    org.assertj.core.api.Assertions.assertThat(ex.getParams())
                            .containsEntry("reservedLives", 3).containsEntry("maxLives", 3);
                })
                .hasMessage("Ya tenés el máximo de 3 vidas y 3 están reservadas por intentos que esperan la corrección "
                        + "del docente; al corregirlos, esas vidas se liberan o se descuentan. No se te cobró nada.");
    }

    @ParameterizedTest(name = "max={0}, reserved={1}")
    @CsvSource({"1,1,1 vida y 1 está reservada", "3,1,3 vidas y 1 está reservada", "3,2,3 vidas y 2 están reservadas"})
    @DisplayName("Given some lives are reserved at the cap, when validated, then the message agrees in number")
    void reservedMessageAgreesInNumber(int maxLives, int reserved, String expectedFragment) {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(maxLives, reserved)));
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(maxLives);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .hasMessageContaining("máximo de " + expectedFragment);
    }

    @Test
    @DisplayName("Given the block comes from an in-flight order, when validated, then the message stays generic")
    void keepsGenericMessageWhenBelowTheCapWithReservedLives() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(2, 1)));
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(3);
        when(orderRepository.sumLivesInFlight(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), eq(ItemType.LIFE), anyCollection()))
                .thenReturn(1L);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex ->
                        org.assertj.core.api.Assertions.assertThat(ex.getParams()).containsEntry("reservedLives", 1))
                .hasMessage("Ya alcanzaste el máximo de vidas permitido en este curso. No se te cobró nada.");
    }

    @Test
    @DisplayName("Given no life is reserved, when validated at the cap, then the params carry reservedLives 0")
    void carriesReservedLivesParamWhenNoneReserved() {
        givenCurrentLives(3);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex ->
                        org.assertj.core.api.Assertions.assertThat(ex.getParams()).containsEntry("reservedLives", 0));
    }

    @Test
    @DisplayName("Given Accounting omits reserved lives, when validated at the cap, then the original message is kept")
    void keepsOriginalMessageWhenReservedLivesUnknown() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenReturn(Optional.of(new AccountingEquipSummaryDto(3, null)));
        when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(3);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex ->
                        org.assertj.core.api.Assertions.assertThat(ex.getParams()).doesNotContainKey("reservedLives"))
                .hasMessage("Ya alcanzaste el máximo de vidas permitido en este curso. No se te cobró nada.");
    }

    @Test
    @DisplayName("Given Accounting reports more lives than the cap, when validated, then it is rejected")
    void rejectsAboveCap() {
        givenCurrentLives(5);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOf(LifeCapReachedException.class);
    }

    @Test
    @DisplayName("Given the offer grants more lives than still fit, when validated, then it is rejected saying how many fit")
    void rejectsPartialFit() {
        givenCurrentLives(2);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 2))
                .isInstanceOfSatisfying(LifeCapReachedException.class,
                        ex -> org.assertj.core.api.Assertions.assertThat(ex.getRemainingLives()).isEqualTo(1))
                .hasMessageContaining("solo podés sumar 1 más")
                .hasMessageContaining("No se te cobró nada");
    }

    @Test
    @DisplayName("Given Accounting has no account, when validated, then the check is skipped (the hold is rejected later)")
    void skipsWithoutAccount() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID)).thenReturn(Optional.empty());

        assertThatCode(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Given Accounting is down, when validated, then AccountingServiceUnavailableException propagates")
    void propagatesUnavailable() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenThrow(new AccountingServiceUnavailableException());

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Given the client fails unexpectedly, when validated, then it is wrapped as AccountingServiceUnavailableException")
    void wrapsUnexpectedFailure() {
        when(accountingEquipSummaryClient.getEquipSummary(COURSE_ID, STUDENT_ID))
                .thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOf(AccountingServiceUnavailableException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Given 2 lives and 1 life already in flight (charged, not yet credited), when buying 1 more, then it is rejected")
    void countsLivesInFlight() {
        givenCurrentLives(2);
        when(orderRepository.sumLivesInFlight(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), eq(ItemType.LIFE), anyCollection()))
                .thenReturn(1L);

        assertThatThrownBy(() -> service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1))
                .isInstanceOfSatisfying(LifeCapReachedException.class,
                        ex -> org.assertj.core.api.Assertions.assertThat(ex.getRemainingLives()).isZero());
    }

    @Test
    @DisplayName("Only non-terminal statuses are counted as in flight")
    void inFlightStatusesAreNonTerminal() {
        givenCurrentLives(0);
        org.mockito.ArgumentCaptor<java.util.Collection<OrderStatus>> statuses =
                org.mockito.ArgumentCaptor.forClass(java.util.Collection.class);
        when(orderRepository.sumLivesInFlight(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), eq(ItemType.LIFE), statuses.capture()))
                .thenReturn(0L);

        service.validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1);

        org.assertj.core.api.Assertions.assertThat(statuses.getValue()).containsExactlyInAnyOrder(OrderStatus.CREATED,
                OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
                OrderStatus.ITEM_PROVISIONED);
    }
}
