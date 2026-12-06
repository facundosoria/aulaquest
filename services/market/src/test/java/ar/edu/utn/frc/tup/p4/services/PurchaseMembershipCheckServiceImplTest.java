package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldSyncSupport;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias para {@link PurchaseMembershipCheckServiceImpl} (Task #14242, GitHub #358).
 */
@ExtendWith(MockitoExtension.class)
class PurchaseMembershipCheckServiceImplTest {

    private static final Long ORDER_ID = 100L;
    private static final int DEFAULT_BATCH_SIZE = 50;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ConfirmationDeadlinePolicy deadlinePolicy;

    @Mock
    private MembershipRevalidationService membershipRevalidationService;

    @Mock
    private OrderConfirmationService orderConfirmationService;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private PurchaseMembershipCheckServiceImpl service;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        transactionTemplate = new TransactionTemplate(transactionManager);
        service = new PurchaseMembershipCheckServiceImpl(
                orderRepository,
                deadlinePolicy,
                membershipRevalidationService,
                orderConfirmationService,
                purchaseRollbackService,
                transactionTemplate,
                DEFAULT_BATCH_SIZE);
    }

    private OrderEntity createPendingProvisionedOrder(Long id) {
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(id)
                .status(OrderStatus.ITEM_PROVISIONED)
                .build();
        order.markMembershipCheckPending();
        return order;
    }

    @Test
    @DisplayName("Constructor: rechaza batch size menor a 1")
    void constructor_debeLanzarExcepcion_cuandoBatchSizeEsMenorAUno() {
        // Given & When & Then
        assertThatThrownBy(() -> new PurchaseMembershipCheckServiceImpl(
                orderRepository, deadlinePolicy, membershipRevalidationService,
                orderConfirmationService, purchaseRollbackService, transactionTemplate, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.membership-check.batch-size must be at least 1");
    }

    @Test
    @DisplayName("checkAndConfirm: confirma la orden cuando está en término, membresía válida y claim exitoso")
    void checkAndConfirm_debeConfirmar_cuandoOrdenValidaYEnTermino() {
        // Given: orden provisionada pendiente, en término y membresía válida
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: se reclama atómicamente y se confirma exactamente una vez sin rollback
        verify(orderRepository).claimMembershipCheck(ORDER_ID);
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("Kafka: confirma dentro de la transacción de claim")
    void checkAndConfirm_kafkaTransport_confirmsInsideTransaction() {
        // Given: orden en término, membresía válida, sin soporte síncrono (Kafka por defecto)
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: confirmOrder se ejecuta dentro de la transacción, antes del commit
        InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, orderConfirmationService);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(orderConfirmationService).confirmOrder(ORDER_ID);
        inOrder.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("Kafka: fallo en confirmOrder hace rollback de toda la transacción")
    void checkAndConfirm_kafkaTransport_failureRollsBackTransaction() {
        // Given: orden en término, membresía válida, pero confirmOrder falla
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);
        org.mockito.Mockito.doThrow(new RuntimeException("Kafka publish failed"))
                .when(orderConfirmationService).confirmOrder(ORDER_ID);

        // When & Then
        assertThatThrownBy(() -> service.checkAndConfirm(ORDER_ID))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Kafka publish failed");

        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
    }

    @Test
    @DisplayName("Sync: confirma después del commit sin transacción activa")
    void checkAndConfirm_syncTransport_confirmsAfterCommitWithoutActiveTransaction() {
        // Given: transporte síncrono activo
        OrderHoldSyncSupport syncSupport = mock(OrderHoldSyncSupport.class);
        when(syncSupport.isSync()).thenReturn(true);
        service.setSyncSupport(syncSupport);

        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: commit ocurre primero y confirmOrder después, fuera de la transacción
        InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, orderConfirmationService);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(transactionManager).commit(any());
        inOrder.verify(orderConfirmationService).confirmOrder(ORDER_ID);
    }

    @Test
    @DisplayName("checkAndConfirm: vuelve a evaluar el deadline después de Cursos antes de confirmar")
    void checkAndConfirm_debeHacerRollbackSiDeadlineVenceDuranteValidacionDeMembresia() {
        // Given: la orden está en término al iniciar la consulta remota, pero
        // el deadline vence antes de que el worker aplique su decisión.
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false, true);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: el recheck del deadline evita confirmar fuera de término
        verify(orderRepository).claimMembershipCheck(ORDER_ID);
        verify(purchaseRollbackService).rollback(
                ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verifyNoInteractions(orderConfirmationService);
    }

    @Test
    @DisplayName("checkAndConfirm: hace rollback por membresía inválida cuando el alumno ya no pertenece a la cohorte")
    void checkAndConfirm_debeHacerRollbackMembresiaInvalida_cuandoMembresiaNoValida() {
        // Given: orden provisionada pendiente, en término pero con membresía ya no válida
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(true);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: se reclama atómicamente y se hace rollback con razón MEMBERSHIP_NO_LONGER_VALID
        verify(orderRepository).claimMembershipCheck(ORDER_ID);
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
        verifyNoInteractions(orderConfirmationService);
    }

    @Test
    @DisplayName("checkAndConfirm: cuando Cursos no está disponible no reclama, no confirma ni hace rollback (flag persiste)")
    void checkAndConfirm_noDebeReclamarNiConfirmarNiHacerRollback_cuandoCursosNoDisponible() {
        // Given: Cursos arroja CourseServiceUnavailableException
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID))
                .thenThrow(new CourseServiceUnavailableException());

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: claim nunca llamado, ni confirmación ni rollback
        verify(orderRepository, never()).claimMembershipCheck(any());
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("checkAndConfirm: cuando claim retorna 0 (otra instancia ganó la carrera) no confirma ni hace rollback")
    void checkAndConfirm_noDebeConfirmarNiHacerRollback_cuandoClaimRetornaCero() {
        // Given: orden válida pero claim = 0
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(ORDER_ID)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(0);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: no confirma ni hace rollback
        verify(orderRepository).claimMembershipCheck(ORDER_ID);
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("checkAndConfirm: cuando expiró el deadline hace rollback CONFIRMATION_DEADLINE_EXCEEDED sin llamar a Cursos")
    void checkAndConfirm_debeHacerRollbackDeadline_yNoLlamarCursos_cuandoExcedeDeadline() {
        // Given: orden con deadline vencido
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(true);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: rollback por deadline excedido y Cursos nunca invocado
        verify(orderRepository).claimMembershipCheck(ORDER_ID);
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verifyNoInteractions(membershipRevalidationService);
        verifyNoInteractions(orderConfirmationService);
    }

    @Test
    @DisplayName("checkAndConfirm: no hace nada cuando la orden no existe o está eliminada")
    void checkAndConfirm_noHaceNada_cuandoOrdenNoExiste() {
        // Given: repositorio no encuentra la orden
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: ninguna interacción posterior
        verifyNoInteractions(deadlinePolicy);
        verifyNoInteractions(membershipRevalidationService);
        verify(orderRepository, never()).claimMembershipCheck(any());
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "ITEM_PROVISIONED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("checkAndConfirm: no hace nada cuando la orden no está en ITEM_PROVISIONED")
    void checkAndConfirm_noHaceNada_cuandoOrdenNoEstaEnItemProvisioned(OrderStatus status) {
        // Given: orden en estado distinto a ITEM_PROVISIONED
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .status(status)
                .build();
        order.markMembershipCheckPending();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: ninguna acción tomada
        verifyNoInteractions(deadlinePolicy);
        verifyNoInteractions(membershipRevalidationService);
        verify(orderRepository, never()).claimMembershipCheck(any());
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("checkAndConfirm: no hace nada cuando la orden no tiene el flag membershipCheckPending")
    void checkAndConfirm_noHaceNada_cuandoOrdenNoTienePending() {
        // Given: orden en ITEM_PROVISIONED pero sin pending flag
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .status(OrderStatus.ITEM_PROVISIONED)
                .build();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: nada ejecutado
        verifyNoInteractions(deadlinePolicy);
        verifyNoInteractions(membershipRevalidationService);
        verify(orderRepository, never()).claimMembershipCheck(any());
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("checkAndConfirm: no hace nada cuando la orden está bajo revisión")
    void checkAndConfirm_noHaceNada_cuandoOrdenBajoRevision() {
        // Given: orden con reviewReason
        OrderEntity order = createPendingProvisionedOrder(ORDER_ID);
        order.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se ejecuta checkAndConfirm
        service.checkAndConfirm(ORDER_ID);

        // Then: nada ejecutado
        verifyNoInteractions(deadlinePolicy);
        verifyNoInteractions(membershipRevalidationService);
        verify(orderRepository, never()).claimMembershipCheck(any());
        verifyNoInteractions(orderConfirmationService);
        verifyNoInteractions(purchaseRollbackService);
    }

    @Test
    @DisplayName("processPending: avanza el cursor al último id en página completa y resetea a cero en página parcial")
    void processPending_debeManejarPaginacionYCursor() {
        // Given: servicio con batch size 2
        PurchaseMembershipCheckServiceImpl pagingService = new PurchaseMembershipCheckServiceImpl(
                orderRepository, deadlinePolicy, membershipRevalidationService,
                orderConfirmationService, purchaseRollbackService, transactionTemplate, 2);

        // Primera página llena: [10L, 20L]
        when(orderRepository.findPendingMembershipCheckIds(eq(0L), eq(Limit.of(2))))
                .thenReturn(List.of(10L, 20L));
        // Segunda página corta: [30L]
        when(orderRepository.findPendingMembershipCheckIds(eq(20L), eq(Limit.of(2))))
                .thenReturn(List.of(30L));

        // When: primera corrida
        pagingService.processPending();

        // Then: consulta cursor 0L
        verify(orderRepository).findPendingMembershipCheckIds(eq(0L), eq(Limit.of(2)));

        // When: segunda corrida
        pagingService.processPending();

        // Then: consulta cursor 20L (avanzó)
        verify(orderRepository).findPendingMembershipCheckIds(eq(20L), eq(Limit.of(2)));

        // When: tercera corrida tras la página corta (reseteó a 0L)
        when(orderRepository.findPendingMembershipCheckIds(eq(0L), eq(Limit.of(2))))
                .thenReturn(List.of());
        pagingService.processPending();

        // Then: volvió a consultar desde 0L
        verify(orderRepository, org.mockito.Mockito.times(2))
                .findPendingMembershipCheckIds(eq(0L), eq(Limit.of(2)));
    }

    @Test
    @DisplayName("processPending: continúa procesando los siguientes IDs cuando uno arroja excepción")
    void processPending_debeContinuarProcesando_cuandoUnIdFallaConExcepcion() {
        // Given: batch de 2 IDs donde el primero falla
        when(orderRepository.findPendingMembershipCheckIds(eq(0L), eq(Limit.of(DEFAULT_BATCH_SIZE))))
                .thenReturn(List.of(10L, 20L));

        when(orderRepository.findByIdAndDeletedFalse(10L)).thenThrow(new RuntimeException("Error inesperado en DB"));

        OrderEntity order20 = createPendingProvisionedOrder(20L);
        when(orderRepository.findByIdAndDeletedFalse(20L)).thenReturn(Optional.of(order20));
        when(deadlinePolicy.isPastConfirmationDeadline(order20)).thenReturn(false);
        when(membershipRevalidationService.isNoLongerValid(20L)).thenReturn(false);
        when(orderRepository.claimMembershipCheck(20L)).thenReturn(1);

        // When: se ejecuta processPending
        service.processPending();

        // Then: 20L fue procesado exitosamente a pesar de que 10L falló
        verify(orderConfirmationService).confirmOrder(20L);
    }

    @Test
    @DisplayName("Regresion legacy hold expiry: orden en termino al acreditarse con pinLegacyHoldExpiry hace rollback 120s despues si vence el deadline")
    void regresionLegacyHoldExpiry_ordenEnTerminoAlAcreditarse_haceRollbackAlVencer120sDespues() {
        // Given: reloj en zona no UTC (America/Argentina/Cordoba)
        ZoneId zone = ZoneId.of("America/Argentina/Cordoba");
        Instant creditInstant = Instant.parse("2026-10-05T15:00:00Z");
        Clock creditClock = Clock.fixed(creditInstant, zone);
        ConfirmationDeadlinePolicy creditPolicy = new ConfirmationDeadlinePolicy(creditClock, 90L, 0.3, 300L);

        // Orden legacy sin holdExpiresAt y con updatedAt 209s antes del credito
        LocalDateTime creditLocalTime = LocalDateTime.ofInstant(creditInstant, zone);
        LocalDateTime legacyUpdatedAt = creditLocalTime.minusSeconds(209L);
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .updatedAt(legacyUpdatedAt)
                .holdExpiresAt(null)
                .deleted(false)
                .build();

        // Al acreditarse, la orden esta en termino
        assertThat(creditPolicy.isPastRequestedDeadline(order)).isFalse();

        // Se fija la expiracion legacy manualmente antes de transitionTo para preparar el estado del worker.
        // Nota: este test unitario no cubre el orden de llamadas de produccion (cubierto por applyItemCredited).
        creditPolicy.pinLegacyHoldExpiry(order);
        order.transitionTo(OrderStatus.ITEM_PROVISIONED);
        order.markMembershipCheckPending();

        // When: el worker corre 120s despues
        Instant workerInstant = creditInstant.plusSeconds(120L);
        Clock workerClock = Clock.fixed(workerInstant, zone);
        ConfirmationDeadlinePolicy workerPolicy = new ConfirmationDeadlinePolicy(workerClock, 90L, 0.3, 300L);

        PurchaseMembershipCheckServiceImpl realPolicyService = new PurchaseMembershipCheckServiceImpl(
                orderRepository, workerPolicy, membershipRevalidationService,
                orderConfirmationService, purchaseRollbackService, transactionTemplate, DEFAULT_BATCH_SIZE);

        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        realPolicyService.checkAndConfirm(ORDER_ID);

        // Then: el worker decide ROLLBACK con CONFIRMATION_DEADLINE_EXCEEDED y no llama a Cursos ni a confirmOrder
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verifyNoInteractions(membershipRevalidationService);
        verifyNoInteractions(orderConfirmationService);
    }
}
