package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OrderCancellationServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCancellationServiceImplTest {

    private static final Long ORDER_ID = 100L;
    private static final String STUDENT_ID = "student-123";
    private static final String COURSE_ID = "COURSE-01";
    private static final Long OFFER_ID = 5L;
    private static final String HOLD_ID = "hold-abc-999";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private OrderClosureEffects orderClosureEffects;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private StudentOrderAccessGate accessGate;

    private OrderCancellationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new OrderCancellationServiceImpl(
                orderRepository,
                bankHoldClient,
                purchaseRollbackService,
                orderClosureEffects,
                orderMapper,
                offerRepository,
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView.class),
                accessGate
        );
        org.mockito.Mockito.lenient().when(orderRepository.findCourseIdByIdAndStudentId(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(COURSE_ID));
    }

    private OrderEntity buildOrder(OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .courseId(COURSE_ID)
                .appliedPrice(BigDecimal.TEN)
                .status(status)
                .holdId(HOLD_ID)
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("cancelOrder: throws OrderNotFoundException when order does not exist or not owned")
    void cancelOrder_shouldThrowNotFound_whenOrderMissing() {
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.empty());

        OrderNotFoundException ex = assertThrows(OrderNotFoundException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        assertThat(ex.getMessage()).isEqualTo("La orden solicitada no existe o no pertenece al alumno.");
    }

    @Test
    @DisplayName("cancelOrder: CREATED transitions to CANCELLED, releases stock, no hold release")
    void cancelOrder_shouldCancelCreatedOrder() {
        OrderEntity order = buildOrder(OrderStatus.CREATED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        OrderDetailDto expectedDto = OrderDetailDto.builder().orderId(ORDER_ID).status(OrderStatus.CANCELLED).build();
        when(orderMapper.toDetailDto(eq(order), any())).thenReturn(expectedDto);

        OrderDetailDto result = service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, order.getCancellationReason());
        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderRepository).saveAndFlush(order);
        assertThat(result).isSameAs(expectedDto);
    }

    @Test
    @DisplayName("cancelOrder: HOLD_REQUESTED transitions to CANCELLED, releases stock, no hold release")
    void cancelOrder_shouldCancelHoldRequestedOrder() {
        OrderEntity order = buildOrder(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        OrderDetailDto expectedDto = OrderDetailDto.builder().orderId(ORDER_ID).status(OrderStatus.CANCELLED).build();
        when(orderMapper.toDetailDto(eq(order), any())).thenReturn(expectedDto);

        OrderDetailDto result = service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, order.getCancellationReason());
        verify(orderClosureEffects).closeUnsuccessfully(order);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderRepository).saveAndFlush(order);
        assertThat(result).isSameAs(expectedDto);
    }

    @Test
    @DisplayName("cancelOrder: HOLD_GRANTED transitions to CANCELLED, releases stock and requests hold release")
    void cancelOrder_shouldCancelHoldGrantedOrder_andReleaseHold() {
        OrderEntity order = buildOrder(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        OrderDetailDto expectedDto = OrderDetailDto.builder().orderId(ORDER_ID).status(OrderStatus.CANCELLED).build();
        when(orderMapper.toDetailDto(eq(order), any())).thenReturn(expectedDto);

        OrderDetailDto result = service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, order.getCancellationReason());
        verify(orderClosureEffects).closeUnsuccessfully(order);

        ArgumentCaptor<BankHoldReleaseRequestDto> reqCaptor = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        verify(bankHoldClient).releaseHold(routingCaptor.capture(), reqCaptor.capture());

        assertThat(routingCaptor.getValue().aggregateId()).isEqualTo(ORDER_ID);
        assertThat(reqCaptor.getValue().holdId()).isEqualTo(HOLD_ID);
        assertThat(reqCaptor.getValue().releaseReason()).isEqualTo(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);

        verify(orderRepository).saveAndFlush(order);
        assertThat(result).isSameAs(expectedDto);
    }

    @Test
    @DisplayName("cancelOrder: ITEM_PROVISION_REQUESTED delegates to PurchaseRollbackService.rollback")
    void cancelOrder_shouldDelegateRollback_whenItemProvisionRequested() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        OrderEntity cancelledOrder = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        cancelledOrder.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);

        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(cancelledOrder));
        OrderDetailDto expectedDto = OrderDetailDto.builder().orderId(ORDER_ID).status(OrderStatus.CANCELLED).build();
        when(orderMapper.toDetailDto(eq(cancelledOrder), any())).thenReturn(expectedDto);

        OrderDetailDto result = service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CANCELLED_BY_STUDENT);
        assertThat(result).isSameAs(expectedDto);
    }

    @Test
    @DisplayName("cancelOrder: ITEM_PROVISION_REQUESTED throws 409 when rollback leaves order uncancelled")
    void cancelOrder_shouldThrowNotCancellable_whenRollbackLeavesOrderUncancelled() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        OrderEntity uncancelledOrder = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);

        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(uncancelledOrder));

        OrderNotCancellableException ex = assertThrows(OrderNotCancellableException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CANCELLED_BY_STUDENT);
        assertThat(ex.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(ex.getOrderStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        verify(orderMapper, never()).toDetailDto(any(), any());
    }

    @Test
    @DisplayName("cancelOrder: ITEM_PROVISIONED throws OrderNotCancellableException (409)")
    void cancelOrder_shouldThrowNotCancellable_whenItemProvisioned() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));

        OrderNotCancellableException ex = assertThrows(OrderNotCancellableException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        assertThat(ex.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(ex.getOrderStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderClosureEffects, never()).closeUnsuccessfully(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("cancelOrder: CONFIRMED throws OrderNotCancellableException (409)")
    void cancelOrder_shouldThrowNotCancellable_whenConfirmed() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));

        assertThrows(OrderNotCancellableException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("cancelOrder: idempotent when already CANCELLED with CANCELLED_BY_STUDENT")
    void cancelOrder_shouldBeIdempotent_whenAlreadyCancelledByStudent() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);

        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        OrderDetailDto expectedDto = OrderDetailDto.builder().orderId(ORDER_ID).status(OrderStatus.CANCELLED).build();
        when(orderMapper.toDetailDto(eq(order), any())).thenReturn(expectedDto);

        OrderDetailDto result = service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        verify(orderClosureEffects, never()).closeUnsuccessfully(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderRepository, never()).saveAndFlush(any());
        assertThat(result).isSameAs(expectedDto);
    }

    @Test
    @DisplayName("cancelOrder: throws OrderNotCancellableException when already CANCELLED with other reason")
    void cancelOrder_shouldThrowNotCancellable_whenCancelledWithOtherReason() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISION_REQUESTED);
        order.cancel(OrderCancellationReason.ITEM_PROVISION_FAILED);

        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));

        assertThrows(OrderNotCancellableException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("cancelOrder: translates OptimisticLockingFailureException on flush to OrderNotCancellableException")
    void cancelOrder_shouldTranslateOptimisticLockException() {
        OrderEntity order = buildOrder(OrderStatus.CREATED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order))
                .thenThrow(new OptimisticLockingFailureException("conflict"));

        OrderNotCancellableException ex = assertThrows(OrderNotCancellableException.class,
                () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        assertThat(ex.getMessage()).contains("actualización concurrente");
    }

    @Test
    @DisplayName("cancelOrder: checks the course of the order before taking the row lock")
    void cancelOrder_shouldCheckTheCourse_beforeTheRowLock() {
        OrderEntity order = buildOrder(OrderStatus.CREATED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID))
                .thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);

        service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        InOrder inOrder = inOrder(accessGate, orderRepository);
        inOrder.verify(accessGate).require(COURSE_ID, STUDENT_ID);
        inOrder.verify(orderRepository).findByIdAndStudentIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("cancelOrder: a student no longer enrolled is denied, nothing locked nor released")
    void cancelOrder_shouldBeDenied_whenNoLongerEnrolled() {
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class, () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        verify(orderRepository, never()).findByIdAndStudentIdAndDeletedFalseForUpdate(any(), any(), any());
        verifyNoInteractions(bankHoldClient, orderClosureEffects, purchaseRollbackService);
    }

    @Test
    @DisplayName("cancelOrder: a disabled course market is denied, nothing locked nor released")
    void cancelOrder_shouldBeDenied_whenMarketDisabled() {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        assertThrows(CourseMarketDisabledException.class, () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        verify(orderRepository, never()).findByIdAndStudentIdAndDeletedFalseForUpdate(any(), any(), any());
        verifyNoInteractions(bankHoldClient, orderClosureEffects, purchaseRollbackService);
    }

    @Test
    @DisplayName("cancelOrder: an order the student does not own is 404 before asking Cursos")
    void cancelOrder_shouldThrowNotFound_beforeTheGate_whenNotOwned() {
        when(orderRepository.findCourseIdByIdAndStudentId(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> service.cancelOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));

        verifyNoInteractions(accessGate);
    }
}
