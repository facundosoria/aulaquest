package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView;
import ar.edu.utn.frc.tup.p4.services.impl.OrderCancellationServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderQueryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The student's reads and the cancellation with a chest order, which has no offer
 * (US-12004 T04 / Task #12019).
 */
@ExtendWith(MockitoExtension.class)
class ChestOrderStudentReadsTest {

    private static final String STUDENT = "student-1";
    private static final String COURSE = "COURSE_PROG4_2026";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private ChestOrderPrizeView prizeView;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private OrderClosureEffects orderClosureEffects;

    @Mock
    private StudentOrderAccessGate accessGate;

    private StudentOrderQueryServiceImpl queries;

    private OrderCancellationServiceImpl cancellations;

    private final OrderChestRewardDto prize = OrderChestRewardDto.builder().rewardId(31L).build();

    @BeforeEach
    void setUp() {
        queries = new StudentOrderQueryServiceImpl(orderRepository, offerRepository, new OrderMapper(), prizeView,
                accessGate, null);
        cancellations = new OrderCancellationServiceImpl(orderRepository, bankHoldClient, purchaseRollbackService,
                orderClosureEffects, new OrderMapper(), offerRepository, prizeView, accessGate);
        org.mockito.Mockito.lenient().when(orderRepository.findCourseIdByIdAndStudentId(ORG_A, 42L, STUDENT))
                .thenReturn(Optional.of(COURSE));
    }

    private static OrderEntity chestOrder(long id, OrderStatus status) {
        return OrderEntity.builder().id(id).organizationId(ORG_A).courseId(COURSE).studentId(STUDENT).orderKind(OrderKind.CHEST).chestId(7L)
                .offerName("Cofre de la semana").itemType(ItemType.SHIELD).quantity(1)
                .appliedPrice(new BigDecimal("150.00")).status(status).holdId("hld-1").idempotencyKey("k" + id)
                .deleted(false).build();
    }

    private static OrderEntity directOrder(long id) {
        return OrderEntity.builder().id(id).organizationId(ORG_A).courseId(COURSE).studentId(STUDENT).offerId(5L).offerName("Escudo")
                .itemType(ItemType.SHIELD).quantity(1).appliedPrice(new BigDecimal("40.00"))
                .status(OrderStatus.CONFIRMED).idempotencyKey("k" + id).deleted(false).build();
    }

    @Test
    @DisplayName("Detail: the chest name, the visible prize, and no offer read")
    void detail_should_useTheChestName_andTheVisiblePrize() {
        OrderEntity order = chestOrder(42L, OrderStatus.CONFIRMED);
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(
                ORG_A, 42L, STUDENT)).thenReturn(Optional.of(order));
        when(prizeView.visiblePrize(order, false)).thenReturn(prize);

        OrderDetailDto detail = queries.getStudentOrderDetail(ORG_A, "42", STUDENT);

        assertThat(detail.getCustomName()).isEqualTo("Cofre de la semana");
        assertThat(detail.getOrderKind()).isEqualTo(OrderKind.CHEST);
        assertThat(detail.getDrawnPrize()).isSameAs(prize);
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Detail of a direct order: the offer name, as before")
    void detail_should_keepTheOfferName_forADirectOrder() {
        OrderEntity order = directOrder(43L);
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(
                ORG_A, 43L, STUDENT)).thenReturn(Optional.of(order));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(ORG_A, 5L, COURSE)).thenReturn(Optional.of(
                CourseCatalogOfferEntity.builder().id(5L).customName("Escudo vivo").build()));

        assertThat(queries.getStudentOrderDetail(ORG_A, "43", STUDENT).getCustomName()).isEqualTo("Escudo vivo");
    }

    @Test
    @DisplayName("History: chest orders use their stored name and no null id reaches the offer lookup")
    @SuppressWarnings("unchecked")
    void history_should_nameChestOrders_withoutNullIds() {
        Page<OrderEntity> page = new PageImpl<>(List.of(chestOrder(42L, OrderStatus.CONFIRMED), directOrder(43L)));
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(any(), any(), any(),
                any())).thenReturn(page);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(any(), any(), eq(COURSE))).thenReturn(List.of(
                CourseCatalogOfferEntity.builder().id(5L).customName("Escudo vivo").build()));

        List<OrderSummaryDto> content = queries.getStudentOrders(ORG_A, STUDENT, COURSE, PageRequest.of(0, 20)).getContent();

        assertThat(content).extracting(OrderSummaryDto::getCustomName).containsExactly("Cofre de la semana", "Escudo vivo");
        assertThat(content).extracting(OrderSummaryDto::getOrderKind).containsExactly(OrderKind.CHEST, OrderKind.DIRECT);
        assertThat(content).extracting(OrderSummaryDto::getChestId).containsExactly(7L, null);
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(offerRepository).findByOrganizationIdAndIdInAndCourseId(any(), ids.capture(), eq(COURSE));
        assertThat(ids.getValue()).containsExactly(5L);
    }

    @Test
    @DisplayName("History with only chest orders reads no offer")
    void history_withOnlyChestOrders_should_readNoOffer() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(any(), any(), any(),
                any()))
                .thenReturn(new PageImpl<>(List.of(chestOrder(42L, OrderStatus.CONFIRMED))));

        assertThat(queries.getStudentOrders(ORG_A, STUDENT, COURSE, PageRequest.of(0, 20)).getContent())
                .extracting(OrderSummaryDto::getCustomName).containsExactly("Cofre de la semana");
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Cancel before the hold: cancelled, named after the chest, with no offer read")
    void cancel_beforeTheHold_should_work_withoutReadingAnOffer() {
        OrderEntity order = chestOrder(42L, OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(ORG_A, 42L,
                STUDENT)).thenReturn(Optional.of(order));
        when(orderRepository.saveAndFlush(order)).thenReturn(order);

        OrderDetailDto detail = cancellations.cancelOrder(ORG_A, 42L, STUDENT);

        assertThat(detail.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(detail.getCustomName()).isEqualTo("Cofre de la semana");
        verify(prizeView).visiblePrize(order, false);
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Cancel while the item is being credited: 409, nothing rolled back")
    void cancel_whileTheItemIsCredited_should_beRejected() {
        OrderEntity order = chestOrder(42L, OrderStatus.ITEM_PROVISION_REQUESTED);
        when(orderRepository.findByIdAndStudentIdAndDeletedFalseForUpdate(ORG_A, 42L,
                STUDENT)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> cancellations.cancelOrder(ORG_A, 42L, STUDENT)).isInstanceOf(OrderNotCancellableException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        verify(purchaseRollbackService, never()).rollback(any(), any());
        verifyNoInteractions(bankHoldClient, orderClosureEffects);
    }
}
