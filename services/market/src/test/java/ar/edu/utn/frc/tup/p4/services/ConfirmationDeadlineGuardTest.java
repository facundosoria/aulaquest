package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlineGuard;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckTrigger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link ConfirmationDeadlineGuard} (US-7697 T03): a late
 * {@code ITEM_CREDITED} rolls the purchase back, an on-time one confirms it.
 * US-8403 adds a membership recheck before confirming an on-time purchase.
 * Task #14242 adds {@code rollBackOrCheckLater} for off-thread revalidation.
 */
@ExtendWith(MockitoExtension.class)
class ConfirmationDeadlineGuardTest {

    private static final Long ORDER_ID = 42L;

    @Mock
    private OrderConfirmationService orderConfirmationService;

    @Mock
    private ConfirmationDeadlinePolicy policy;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private MembershipRevalidationService membershipRevalidationService;

    @Mock
    private PurchaseMembershipCheckTrigger membershipCheckTrigger;

    private ConfirmationDeadlineGuard guard;

    @BeforeEach
    void setUp() {
        guard = new ConfirmationDeadlineGuard(orderConfirmationService, policy, purchaseRollbackService,
                membershipRevalidationService, membershipCheckTrigger);
    }

    @Test
    @DisplayName("confirmOrRollBack: crédito vencido hace rollback y no confirma ni consulta membresía")
    void confirmOrRollBack_shouldRollBackAndNotConfirm_whenPastTheDeadline() {
        // Given: orden vencida
        boolean pastDeadline = true;

        // When: se evalúa confirmOrRollBack
        guard.confirmOrRollBack(ORDER_ID, pastDeadline);

        // Then: rollback con razón de deadline excedido sin interactuar con confirmación ni Cursos
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verify(policy, never()).pinLegacyHoldExpiry(any());
        verify(orderConfirmationService, never()).confirmOrder(any());
        verifyNoInteractions(membershipRevalidationService);
    }

    @Test
    @DisplayName("confirmOrRollBack: en término y membresía válida confirma la orden")
    void confirmOrRollBack_shouldConfirmAndNotRollBack_whenWithinTheDeadlineAndMembershipIsValid() {
        // Given: orden en término y membresía válida
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);

        // When: se evalúa confirmOrRollBack
        guard.confirmOrRollBack(ORDER_ID, false);

        // Then: confirmación ejecutada sin rollback
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verify(purchaseRollbackService, never()).rollback(any(), any());
    }

    @Test
    @DisplayName("confirmOrRollBack: en término y membresía inválida hace rollback con razón correspondiente")
    void confirmOrRollBack_shouldRollBackWithMembershipReason_whenMembershipNoLongerValid() {
        // Given: orden en término pero membresía ya no válida
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(true);

        // When: se evalúa confirmOrRollBack
        guard.confirmOrRollBack(ORDER_ID, false);

        // Then: rollback con MEMBERSHIP_NO_LONGER_VALID
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
        verify(orderConfirmationService, never()).confirmOrder(any());
    }

    @Test
    @DisplayName("confirmOrRollBack: Cursos no disponible propaga la excepción sin tocar rollback ni confirmación")
    void confirmOrRollBack_shouldPropagateUnavailableAndTouchNothing_whenRevalidationCannotDecide() {
        // Given: falla de servicio remoto Cursos
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID))
                .thenThrow(new CourseServiceUnavailableException());

        // When & Then: se propaga CourseServiceUnavailableException
        assertThatThrownBy(() -> guard.confirmOrRollBack(ORDER_ID, false))
                .isInstanceOf(CourseServiceUnavailableException.class);

        verify(orderConfirmationService, never()).confirmOrder(any());
        verify(purchaseRollbackService, never()).rollback(any(), any());
    }

    @Test
    @DisplayName("isPastDeadline: delega el cálculo a la política")
    void isPastDeadline_shouldDelegateToThePolicy() {
        // Given: orden creada
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).build();
        when(policy.isPastRequestedDeadline(order)).thenReturn(true, false);

        // When & Then: delega en la política
        assertThat(guard.isPastDeadline(order)).isTrue();
        assertThat(guard.isPastDeadline(order)).isFalse();
    }

    @Test
    @DisplayName("rollBackOrCheckLater: crédito vencido hace rollback inmediato y no dispara trigger ni consulta Cursos ni confirma")
    void rollBackOrCheckLater_shouldRollBackWithoutTrigger_whenPastDeadline() {
        // Given: orden y pastDeadline = true
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).build();

        // When: se ejecuta rollBackOrCheckLater
        guard.rollBackOrCheckLater(order, true);

        // Then: rollback CONFIRMATION_DEADLINE_EXCEEDED, trigger nunca invocado, sin interacciones con Cursos ni confirm
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verifyNoInteractions(membershipCheckTrigger);
        verifyNoInteractions(membershipRevalidationService);
        verifyNoInteractions(orderConfirmationService);
        assertThat(order.isMembershipCheckPending()).isFalse();
    }

    @Test
    @DisplayName("rollBackOrCheckLater: en término marca pending en la entidad y solicita trigger after commit sin consultar Cursos ni confirmar")
    void rollBackOrCheckLater_shouldMarkPendingAndRequestTrigger_whenWithinDeadline() {
        // Given: orden en término y pastDeadline = false
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).build();

        // When: se ejecuta rollBackOrCheckLater
        guard.rollBackOrCheckLater(order, false);

        // Then: flag set en la entidad, trigger solicitado, sin rollback ni interacciones con Cursos, confirm ni policy
        assertThat(order.isMembershipCheckPending()).isTrue();
        verify(membershipCheckTrigger).requestAfterCommit(ORDER_ID);
        verifyNoInteractions(policy);
        verifyNoInteractions(purchaseRollbackService);
        verifyNoInteractions(membershipRevalidationService);
        verifyNoInteractions(orderConfirmationService);
    }

    @Test
    @DisplayName("pinLegacyHoldExpiry: delega en ConfirmationDeadlinePolicy")
    void pinLegacyHoldExpiry_shouldDelegateToPolicy() {
        // Given: orden
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).build();

        // When: se delega el fijado de expiración
        guard.pinLegacyHoldExpiry(order);

        // Then: la política recibe la orden
        verify(policy).pinLegacyHoldExpiry(order);
    }
}
