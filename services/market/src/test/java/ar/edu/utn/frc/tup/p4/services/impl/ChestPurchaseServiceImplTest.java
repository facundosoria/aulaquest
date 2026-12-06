package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.order.ChestPurchaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseTarget;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.PurchaseOrderMapper;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.PurchaseIdempotencyService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.function.Function;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Chest purchase orchestration (US-12004 T04 / Task #12019): idempotency, checks outside the
 * transaction, the order inside it and the hold after the commit.
 */
@ExtendWith(MockitoExtension.class)
class ChestPurchaseServiceImplTest {

    private static final String COURSE = "COURSE_PROG4_2026";
    private static final Long CHEST_ID = 7L;
    private static final String KEY = "key-1";

    @Mock
    private PurchaseValidationService validation;

    @Mock
    private PurchaseIdempotencyService idempotency;

    @Mock
    private ChestOrderPlacer placer;

    @Mock
    private PurchaseOrderMapper mapper;

    @Mock
    private OrderHoldService orderHoldService;

    @Mock
    private AiCreditOrderService aiCreditOrderService;

    @Mock
    private ChestOrderPrizes chestOrderPrizes;

    @Mock
    private ChestRewardRepository rewardRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderClosureEffects orderClosureEffects;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ChestPurchaseServiceImpl service;

    private final ChestPurchaseRequestDto request = ChestPurchaseRequestDto.builder().idempotencyKey(KEY).build();

    private final OrderEntity saved = OrderEntity.builder().id(55L).orderKind(OrderKind.CHEST).chestId(CHEST_ID).build();

    private final PurchaseOrderResponseDto response = PurchaseOrderResponseDto.builder().orderId("55").build();

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        service = new ChestPurchaseServiceImpl(validation, idempotency, new TransactionTemplate(transactionManager),
                placer, mapper, orderHoldService, aiCreditOrderService, chestOrderPrizes,
                rewardRepository, offerRepository, orderRepository, orderClosureEffects, policy(true));
    }

    private static AiCreditsPolicy policy(boolean chestsEnabled) {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.setEnabled(true);
        properties.getChests().setEnabled(chestsEnabled);
        return new AiCreditsPolicy(properties);
    }

    @SuppressWarnings("unchecked")
    private void stubCreate() {
        when(idempotency.executeOnce(any(), any(), any())).thenAnswer(invocation -> {
            Function<String, Object> first = invocation.getArgument(1);
            return first.apply("fp");
        });
    }

    @Test
    @DisplayName("Checks the student, places the order in a transaction and requests the hold after the commit")
    void createOrder_should_placeInATransaction_and_holdAfterTheCommit() {
        stubCreate();
        when(placer.place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp")).thenReturn(saved);
        when(mapper.toResponse(saved)).thenReturn(response);

        PurchaseOrderResponseDto result = service.createOrder(ORG_A, COURSE, "  student-1  ", CHEST_ID, request);

        assertThat(result).isSameAs(response);
        InOrder order = inOrder(validation, transactionManager, placer, orderHoldService);
        order.verify(validation).validateStudentCanPurchase(COURSE, "student-1");
        order.verify(transactionManager).getTransaction(any());
        order.verify(placer).place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp");
        order.verify(transactionManager).commit(any());
        order.verify(orderHoldService).requestHold(55L);
        verify(validation, never()).validateLifeCap(any(), anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("The idempotency context targets the chest with the trimmed student")
    void createOrder_should_useAChestContext() {
        stubCreate();
        when(placer.place(any(), any(), any(), any(), any(), any())).thenReturn(saved);

        service.createOrder(ORG_A, COURSE, " student-1 ", CHEST_ID, request);

        ArgumentCaptor<PurchaseIdempotencyContext> ctx = ArgumentCaptor.forClass(PurchaseIdempotencyContext.class);
        verify(idempotency).executeOnce(ctx.capture(), any(), any());
        assertThat(ctx.getValue()).isEqualTo(
                new PurchaseIdempotencyContext(ORG_A, KEY, "student-1", COURSE, PurchaseTarget.chest(CHEST_ID)));
    }

    @Test
    @DisplayName("A student who cannot buy is rejected before the chest is read")
    void createOrder_should_rejectBeforeReadingTheChest() {
        stubCreate();
        doThrow(new StudentNotEnrolledException("student-1", COURSE))
                .when(validation).validateStudentCanPurchase(COURSE, "student-1");

        assertThatThrownBy(() -> service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request))
                .isInstanceOf(StudentNotEnrolledException.class);
        verifyNoInteractions(placer, orderHoldService, transactionManager);
    }

    @Test
    @DisplayName("A rejection inside the transaction rolls it back and requests no hold")
    void createOrder_should_requestNoHold_whenThePlacerRejects() {
        stubCreate();
        when(placer.place(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ChestLimitReachedException(CHEST_ID, 1, ChestLimitPeriod.DAY));

        assertThatThrownBy(() -> service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request))
                .isInstanceOf(ChestLimitReachedException.class);
        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
        verifyNoInteractions(orderHoldService);
    }

    @Test
    @DisplayName("A replay returns the stored order without checks, placing or holding")
    void createOrder_should_replayWithoutPlacing() {
        when(mapper.toResponse(saved)).thenReturn(response);
        when(idempotency.executeOnce(any(), any(), any())).thenAnswer(invocation -> {
            Function<OrderEntity, Object> replay = invocation.getArgument(2);
            return replay.apply(saved);
        });

        assertThat(service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request)).isSameAs(response);
        verifyNoInteractions(validation, placer, orderHoldService);
    }

    @Test
    @DisplayName("AI_CREDITS prize drawn: reserves via AiCreditOrderService, and when RESERVED, requests the hold")
    void aiCreditsDrawn_whenReservationReserved_should_requestHold() {
        stubCreate();
        UUID orderRef = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();
        OrderEntity aiOrder = OrderEntity.builder().id(55L).orderRef(orderRef).orderKind(OrderKind.CHEST)
                .chestId(CHEST_ID).itemType(ItemType.AI_CREDITS).organizationId(ORG_A).courseId(COURSE)
                .studentId("student-1").build();
        when(placer.place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp")).thenReturn(aiOrder);

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.builder().rewardId(10L).itemValue(200)
                .itemSnapshot(ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.builder()
                        .itemType(ItemType.AI_CREDITS).creditsQuantity(50).build()).build();
        when(chestOrderPrizes.drawOf(aiOrder)).thenReturn(java.util.Optional.of(draw));

        ChestRewardEntity reward = ChestRewardEntity.builder().id(10L).sourceOfferId(20L).build();
        when(rewardRepository.findById(10L)).thenReturn(java.util.Optional.of(reward));

        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().id(20L).capacityPoolId(poolId)
                .creditsQuantity(50).build();
        when(offerRepository.findById(20L)).thenReturn(java.util.Optional.of(offer));

        AiCreditOrderEntity aiCreditOrder = AiCreditOrderEntity.builder().llmOrderId(orderRef)
                .reservationStatus(AiCreditReservationStatus.RESERVED).build();
        when(aiCreditOrderService.reserve(any(AiCreditReservationCommand.class))).thenReturn(aiCreditOrder);
        when(mapper.toResponse(aiOrder)).thenReturn(response);

        PurchaseOrderResponseDto result = service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request);

        assertThat(result).isSameAs(response);
        ArgumentCaptor<AiCreditReservationCommand> cmdCaptor = ArgumentCaptor.forClass(AiCreditReservationCommand.class);
        verify(aiCreditOrderService).reserve(cmdCaptor.capture());
        AiCreditReservationCommand cmd = cmdCaptor.getValue();
        assertThat(cmd.organizationId()).isEqualTo(ORG_A);
        assertThat(cmd.courseId()).isEqualTo(COURSE);
        assertThat(cmd.studentId()).isEqualTo("student-1");
        assertThat(cmd.llmOrderId()).isEqualTo(orderRef);
        assertThat(cmd.sourceType()).isEqualTo(AiCreditSourceType.ORDER);
        assertThat(cmd.sourceId()).isEqualTo("55");
        assertThat(cmd.offerRef()).isEqualTo("20");
        assertThat(cmd.capacityPoolId()).isEqualTo(poolId);
        assertThat(cmd.creditsQuantity()).isEqualTo(50);

        verify(orderHoldService).requestHold(55L);
    }

    @Test
    @DisplayName("AI_CREDITS prize drawn: when reservation is REJECTED, rejects order without requesting hold")
    void aiCreditsDrawn_whenReservationRejected_should_rejectOrder_withoutHold() {
        stubCreate();
        UUID orderRef = UUID.randomUUID();
        UUID poolId = UUID.randomUUID();
        OrderEntity aiOrder = OrderEntity.builder().id(55L).orderRef(orderRef).orderKind(OrderKind.CHEST)
                .chestId(CHEST_ID).itemType(ItemType.AI_CREDITS).organizationId(ORG_A).courseId(COURSE)
                .studentId("student-1").status(OrderStatus.CREATED).build();
        when(placer.place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp")).thenReturn(aiOrder);

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.builder().rewardId(10L)
                .itemSnapshot(ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.builder()
                        .itemType(ItemType.AI_CREDITS).creditsQuantity(50).build()).build();
        when(chestOrderPrizes.drawOf(aiOrder)).thenReturn(java.util.Optional.of(draw));

        ChestRewardEntity reward = ChestRewardEntity.builder().id(10L).sourceOfferId(20L).build();
        when(rewardRepository.findById(10L)).thenReturn(java.util.Optional.of(reward));

        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().id(20L).capacityPoolId(poolId)
                .creditsQuantity(50).build();
        when(offerRepository.findById(20L)).thenReturn(java.util.Optional.of(offer));

        AiCreditOrderEntity aiCreditOrder = AiCreditOrderEntity.builder().llmOrderId(orderRef)
                .reservationStatus(AiCreditReservationStatus.REJECTED).build();
        when(aiCreditOrderService.reserve(any(AiCreditReservationCommand.class))).thenReturn(aiCreditOrder);
        when(orderRepository.findById(55L)).thenReturn(java.util.Optional.of(aiOrder));

        PurchaseOrderResponseDto rejectedResponse = PurchaseOrderResponseDto.builder().orderId("55")
                .status("REJECTED").build();
        when(mapper.toResponse(aiOrder)).thenReturn(rejectedResponse);

        PurchaseOrderResponseDto result = service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request);

        assertThat(result.getStatus()).isEqualTo("REJECTED");
        assertThat(aiOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(aiOrder.getRejectionReason()).isEqualTo(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
        verify(orderClosureEffects).closeUnsuccessfully(aiOrder);
        verify(orderHoldService, never()).requestHold(any());
    }

    @Test
    @DisplayName("AI_CREDITS prize drawn: an offer without a pool rejects the order before calling LLM")
    void aiCreditsDrawn_withoutPool_should_rejectBeforeReserving() {
        stubCreate();
        OrderEntity aiOrder = OrderEntity.builder().id(56L).orderRef(UUID.randomUUID()).orderKind(OrderKind.CHEST)
                .chestId(CHEST_ID).itemType(ItemType.AI_CREDITS).organizationId(ORG_A).courseId(COURSE)
                .studentId("student-1").status(OrderStatus.CREATED).build();
        when(placer.place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp")).thenReturn(aiOrder);
        when(chestOrderPrizes.drawOf(aiOrder)).thenReturn(java.util.Optional.of(ChestOrderDrawEntity.builder()
                .rewardId(10L).itemSnapshot(ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.builder()
                        .itemType(ItemType.AI_CREDITS).creditsQuantity(50).build()).build()));
        when(rewardRepository.findById(10L))
                .thenReturn(java.util.Optional.of(ChestRewardEntity.builder().id(10L).sourceOfferId(20L).build()));
        when(offerRepository.findById(20L))
                .thenReturn(java.util.Optional.of(CourseCatalogOfferEntity.builder().id(20L).creditsQuantity(50).build()));
        when(orderRepository.findById(56L)).thenReturn(java.util.Optional.of(aiOrder));
        when(mapper.toResponse(aiOrder)).thenReturn(PurchaseOrderResponseDto.builder().orderId("56")
                .status("REJECTED").build());

        service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request);

        assertThat(aiOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        verify(aiCreditOrderService, never()).reserve(any());
        verify(orderHoldService, never()).requestHold(any());
    }

    @Test
    @DisplayName("AI_CREDITS prize drawn with market.ai-credits.chests.enabled=false: rejects the order without "
            + "reserving in LLM nor requesting a hold")
    void aiCreditsDrawn_whenChestsFlagOff_should_rejectWithoutReserving() {
        service = new ChestPurchaseServiceImpl(validation, idempotency, new TransactionTemplate(transactionManager),
                placer, mapper, orderHoldService, aiCreditOrderService, chestOrderPrizes,
                rewardRepository, offerRepository, orderRepository, orderClosureEffects, policy(false));
        stubCreate();
        OrderEntity aiOrder = OrderEntity.builder().id(57L).orderRef(UUID.randomUUID()).orderKind(OrderKind.CHEST)
                .chestId(CHEST_ID).itemType(ItemType.AI_CREDITS).organizationId(ORG_A).courseId(COURSE)
                .studentId("student-1").status(OrderStatus.CREATED).build();
        when(placer.place(ORG_A, COURSE, "student-1", CHEST_ID, KEY, "fp")).thenReturn(aiOrder);
        when(orderRepository.findById(57L)).thenReturn(java.util.Optional.of(aiOrder));
        when(mapper.toResponse(aiOrder)).thenReturn(PurchaseOrderResponseDto.builder().orderId("57")
                .status("REJECTED").build());

        service.createOrder(ORG_A, COURSE, "student-1", CHEST_ID, request);

        assertThat(aiOrder.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(aiOrder.getRejectionReason()).isEqualTo(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
        verify(orderClosureEffects).closeUnsuccessfully(aiOrder);
        verifyNoInteractions(aiCreditOrderService, chestOrderPrizes, rewardRepository, offerRepository);
        verify(orderHoldService, never()).requestHold(any());
    }
}
