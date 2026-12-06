package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseIdempotencyContext;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderAccessDeniedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.mappers.OrderStatusEventMapper;
import ar.edu.utn.frc.tup.p4.mappers.PurchaseOrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseOrderServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceImplTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final Long OFFER_ID = 7L;
    private static final Long ORDER_ID = 42L;
    private static final Instant FIXED_INSTANT = Instant.parse("2026-09-26T12:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final LocalDateTime FAR_CUTOFF = LocalDateTime.of(2100, 1, 1, 3, 0);
    private final Clock clock = Clock.fixed(FIXED_INSTANT, UTC);

    @Mock
    private PurchaseValidationService purchaseValidationService;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PurchaseOrderMapper mapper;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private PurchaseIdempotencyService purchaseIdempotencyService;

    @Mock
    private OrderHoldService orderHoldService;

    @Mock
    private OrderStatusEventMapper eventMapper;

    @Mock
    private OfferStockService offerStockService;

    @Mock
    private CohortCutoffResolver cohortCutoffResolver;

    @Mock
    private StudentOrderAccessGate accessGate;

    @Mock
    private AiCreditOrderService aiCreditOrderService;

    @Mock
    private OrderClosureEffects orderClosureEffects;

    @Mock
    private ar.edu.utn.frc.tup.p4.services.RobotSkinService robotSkinService;

    @Mock
    private ar.edu.utn.frc.tup.p4.services.impl.RobotSkinOfferSeeder robotSkinOfferSeeder;

    private PurchaseOrderServiceImpl purchaseOrderService;

    private PurchaseOrderRequestDto request;
    private CourseCatalogOfferEntity activeOffer;

    @BeforeEach
    void setUp() {
        lenient().when(offerRepository.findForUpdate(any(), any(), any()))
                .thenAnswer(invocation -> offerRepository.findIncludingLegacyByIdAndCourseId(
                        invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        // Real TransactionTemplate over a mock PlatformTransactionManager (FD4, item 5):
        // exercises the actual programmatic-boundary code path instead of a mocked one.
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        purchaseOrderService = new PurchaseOrderServiceImpl(
                purchaseValidationService, offerRepository, orderRepository, mapper, transactionTemplate,
                clock, purchaseIdempotencyService, orderHoldService, eventMapper, offerStockService,
                new TtlBoostPolicy(false), cohortCutoffResolver, accessGate,
                aiCreditOrderService, orderClosureEffects, robotSkinService, robotSkinOfferSeeder);
        lenient().when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FAR_CUTOFF);

        request = PurchaseOrderRequestDto.builder()
                .offerId(OFFER_ID)
                .idempotencyKey("idemp-1234")
                .build();

        activeOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .active(true)
                .deleted(false)
                .coinPrice(350)
                .availableStock(5)
                .build();
    }

    /**
     * Stubs {@link #purchaseIdempotencyService} to bypass its own
     * replay/conflict decision and run {@code firstExecution} immediately,
     * so tests that exercise {@code placeOrder}'s own behavior (offer
     * gating, price snapshot, persistence) do not need to know anything
     * about idempotency itself (covered in isolation by
     * {@code PurchaseIdempotencyServiceTest}).
     */
    @SuppressWarnings("unchecked")
    private void stubIdempotencyServiceToCreate() {
        when(purchaseIdempotencyService.executeOnce(any(), any(), any())).thenAnswer(invocation -> {
            Function<String, Object> firstExecution = invocation.getArgument(1);
            return firstExecution.apply("stub-fingerprint");
        });
    }

    // ---- 2.2: enrollment runs first, propagates 403/503, no offer lookup ----

    @Test
    @DisplayName("createOrder: propagates StudentNotEnrolledException before any offer lookup (AD4)")
    void createOrder_shouldPropagateStudentNotEnrolled_beforeOfferLookup() {
        stubIdempotencyServiceToCreate();
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: propagates CourseServiceUnavailableException before any offer lookup (AD4)")
    void createOrder_shouldPropagateCourseServiceUnavailable_beforeOfferLookup() {
        stubIdempotencyServiceToCreate();
        doThrow(new CourseServiceUnavailableException())
                .when(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);

        assertThrows(CourseServiceUnavailableException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(offerRepository);
        verify(orderRepository, never()).save(any());
    }

    // ---- Robot skins: one purchase per student ----

    @Test
    @DisplayName("createOrder: a skin the student already owns -> RobotSkinAlreadyOwnedException, no stock, no save, no hold")
    void createOrder_shouldRejectOwnedRobotSkin_beforeStockSaveAndHold() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.ROBOT_SKIN);
        activeOffer.setTemplateId("tpl-skin-robot-red");
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        doThrow(new RobotSkinAlreadyOwnedException("ROBOT_SKIN_RED")).when(robotSkinService)
                .requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT_ID, "tpl-skin-robot-red");

        assertThrows(RobotSkinAlreadyOwnedException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderHoldService, offerStockService);
    }

    @Test
    @DisplayName("createOrder: the one-skin-per-student index wins a race between two courses -> RobotSkinAlreadyOwnedException")
    void createOrder_shouldMapTheSkinIndexViolation_toAlreadyOwned() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.ROBOT_SKIN);
        activeOffer.setTemplateId("tpl-skin-robot-red");
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException(
                "insert failed", new org.hibernate.exception.ConstraintViolationException(
                        "violation", new java.sql.SQLException("unique violation"), "uk_orders_robot_skin_per_student")));

        assertThrows(RobotSkinAlreadyOwnedException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(orderHoldService);
    }

    @Test
    @DisplayName("createOrder: any other integrity violation of a skin order is not hidden as 'already owned'")
    void createOrder_shouldNotMapOtherViolations_ofASkinOrder() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.ROBOT_SKIN);
        activeOffer.setTemplateId("tpl-skin-robot-red");
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException(
                "insert failed", new org.hibernate.exception.ConstraintViolationException(
                        "violation", new java.sql.SQLException("unique violation"), "uk_orders_order_ref")));

        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));
    }

    @Test
    @DisplayName("createOrder: a retry with the key of the skin purchase in flight is replayed, not refused as 'already owned'")
    void createOrder_shouldLetTheIdempotencyServiceReplay_whenTheSkinRefusalIsTheSameKey() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.ROBOT_SKIN);
        activeOffer.setTemplateId("tpl-skin-robot-red");
        when(offerRepository.findForUpdate(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        doThrow(new RobotSkinAlreadyOwnedException("ROBOT_SKIN_RED")).when(robotSkinService)
                .requireNotOwnedNorInFlight(TestOrganizations.ORG_A, STUDENT_ID, "tpl-skin-robot-red");
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(TestOrganizations.ORG_A,
                request.getIdempotencyKey(), STUDENT_ID)).thenReturn(Optional.of(new OrderEntity()));

        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(orderHoldService);
    }

    // ---- US-6268 T02: life-cap guard before the order and the hold ----

    @Test
    @DisplayName("createOrder: life offer at the cap -> LifeCapReachedException, no save, no hold (US-6268 T02)")
    void createOrder_shouldRejectLifeOfferAtCap_beforeSaveAndHold() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.LIFE);
        activeOffer.setLivesGranted(2);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        doThrow(new LifeCapReachedException("tope", 0))
                .when(purchaseValidationService).validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 2);

        assertThrows(LifeCapReachedException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderHoldService, offerStockService);
    }

    @Test
    @DisplayName("createOrder: life offer with null livesGranted is validated as one life (US-6268 T02)")
    void createOrder_shouldValidateOneLife_whenLivesGrantedMissing() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.LIFE);
        activeOffer.setLivesGranted(null);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(purchaseValidationService).validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1);
        verify(orderHoldService).requestHold(any());
    }

    @Test
    @DisplayName("createOrder: non-life offer never queries the life cap (US-6268 T02)")
    void createOrder_shouldNotValidateLifeCap_forNonLifeOffer() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.SHIELD);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(purchaseValidationService, never()).validateLifeCap(eq(TestOrganizations.ORG_A), any(), any(), anyInt());
    }

    @Test
    @DisplayName("createOrder: enrollment, life cap, persistence and hold run in that order (US-6268 T02)")
    void createOrder_shouldValidateLifeCapAfterEnrollmentAndBeforeSaveAndHold() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.LIFE);
        activeOffer.setLivesGranted(1);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        InOrder inOrder = org.mockito.Mockito.inOrder(purchaseValidationService, orderRepository, orderHoldService);
        inOrder.verify(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);
        inOrder.verify(purchaseValidationService).validateLifeCap(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, 1);
        inOrder.verify(orderRepository).save(any(OrderEntity.class));
        inOrder.verify(orderHoldService).requestHold(any());
    }

    @Test
    @DisplayName("createOrder: an inactive, expired or sold-out life offer is rejected by the offer gating, without calling Accounting")
    void createOrder_shouldNotValidateLifeCap_forUnavailableLifeOffer() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.LIFE);
        activeOffer.setLivesGranted(1);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        activeOffer.setActive(false);
        assertThrows(CatalogOfferInactiveException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        activeOffer.setActive(true);
        activeOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        assertThrows(CatalogOfferExpiredException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        activeOffer.setPublicationExpiresAt(null);
        activeOffer.setAvailableStock(0);
        when(offerStockService.reserveIfFinite(activeOffer)).thenThrow(new CatalogOfferOutOfStockException("sin stock"));
        assertThrows(CatalogOfferOutOfStockException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(purchaseValidationService, never()).validateLifeCap(eq(TestOrganizations.ORG_A), any(), any(), anyInt());
    }

    @Test
    @DisplayName("createOrder: a course or student id longer than 36 characters is rejected before persisting (US-6268 T03)")
    void createOrder_shouldRejectIdsLongerThanAccountingAccepts() {
        stubIdempotencyServiceToCreate();
        String longStudentId = "s".repeat(37);

        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, longStudentId, request));

        assertEquals("studentId", ex.getField());

        assertTrue(ex.getMessage().contains("36"));
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderHoldService);
    }

    // ---- 2.3: offer resolution -> 404 ----

    @Test
    @DisplayName("createOrder: offer absent/foreign/deleted -> CatalogOfferNotFoundException, no save")
    void createOrder_shouldThrowCatalogOfferNotFound_whenOfferAbsent() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.empty());

        assertThrows(CatalogOfferNotFoundException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
    }

    // ---- 2.4: inactive -> 409 ----

    @Test
    @DisplayName("createOrder: inactive offer -> CatalogOfferInactiveException, no save")
    void createOrder_shouldThrowCatalogOfferInactive_whenOfferInactive() {
        stubIdempotencyServiceToCreate();
        activeOffer.setActive(false);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        assertThrows(CatalogOfferInactiveException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrderRejectsHistoricalNullActiveFlag() {
        stubIdempotencyServiceToCreate();
        activeOffer.setActive(null);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        assertThrows(CatalogOfferInactiveException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));
        verify(orderRepository, never()).save(any());
    }

    // ---- 9.3: reserveIfFinite throws CatalogOfferOutOfStockException -> no save
    // (generalizes/replaces the old inline "availableStock <= 0" test) ----

    @Test
    @DisplayName("createOrder: reserveIfFinite throwing CatalogOfferOutOfStockException prevents persistence (Phase 9)")
    void createOrder_shouldNotPersist_whenReserveIfFiniteThrowsOutOfStock() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(offerStockService.reserveIfFinite(activeOffer)).thenThrow(
                new CatalogOfferOutOfStockException(
                        String.format("La oferta con id '%s' no tiene stock disponible.", OFFER_ID)));

        assertThrows(CatalogOfferOutOfStockException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: null availableStock means unlimited and passes the stock gate (AD5)")
    void createOrder_shouldPass_whenAvailableStockIsNull() {
        activeOffer.setAvailableStock(null);
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(orderRepository, times(1)).save(any(OrderEntity.class));
    }

    // ---- US-7697 T01: TTL boost flag off -> 409 TtlBoostUnavailableException ----

    @Test
    @DisplayName("createOrder: TTL boost with the flag off -> TtlBoostUnavailableException, no stock reserved, no save")
    void createOrder_shouldThrowTtlBoostUnavailable_whenTtlBoostAndFlagOff() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.BOOST_XP);
        activeOffer.setBoostMode(BoostMode.TTL);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        assertThrows(TtlBoostUnavailableException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(offerStockService, orderHoldService);
        verify(orderRepository, never()).save(any());
    }

    // ---- 2.5b: publicationExpiresAt <= now -> 409 CatalogOfferExpiredException ----

    @Test
    @DisplayName("createOrder: expired publication in past -> CatalogOfferExpiredException, no save")
    void createOrder_shouldThrowCatalogOfferExpired_whenPublicationExpiredInThePast() {
        stubIdempotencyServiceToCreate();
        activeOffer.setPublicationExpiresAt(FIXED_NOW.minusMinutes(1));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        CatalogOfferExpiredException ex = assertThrows(CatalogOfferExpiredException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        assertEquals(String.format("La oferta con id '%s' ha caducado.", OFFER_ID), ex.getMessage());
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: publication expires at exact validation instant -> CatalogOfferExpiredException, no save")
    void createOrder_shouldThrowCatalogOfferExpired_whenPublicationExpiresAtExactInstant() {
        stubIdempotencyServiceToCreate();
        activeOffer.setPublicationExpiresAt(FIXED_NOW);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        CatalogOfferExpiredException ex = assertThrows(CatalogOfferExpiredException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        assertEquals(String.format("La oferta con id '%s' ha caducado.", OFFER_ID), ex.getMessage());
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: current cohort cutoff reached (Task #9331) -> CatalogOfferExpiredException, "
            + "no stock reservation, no save, no hold")
    void createOrder_shouldThrowCatalogOfferExpired_whenCurrentCohortCutoffReached() {
        stubIdempotencyServiceToCreate();
        activeOffer.setPublicationExpiresAt(FIXED_NOW.plusDays(3));
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenReturn(FIXED_NOW);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        assertThrows(CatalogOfferExpiredException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(offerStockService, orderHoldService);
        verify(orderRepository, never()).save(any());
        assertNull(activeOffer.getPublicationExpiredAt(), "the read-only check never writes the marker");
    }

    @Test
    @DisplayName("createOrder: final-expiry marker with a future deadline (Task #9331) -> CatalogOfferExpiredException")
    void createOrder_shouldThrowCatalogOfferExpired_whenFinalExpiryMarked() {
        stubIdempotencyServiceToCreate();
        activeOffer.setPublicationExpiresAt(FIXED_NOW.plusDays(1));
        activeOffer.setPublicationExpiredAt(FIXED_NOW.minusHours(1));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));

        assertThrows(CatalogOfferExpiredException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: Cursos unavailable for the end date (Task #9331) -> 503 before any offer lookup")
    void createOrder_shouldPropagateCourseServiceUnavailable_whenCutoffUnavailable() {
        stubIdempotencyServiceToCreate();
        when(cohortCutoffResolver.currentCutoff(COURSE_ID)).thenThrow(new CourseServiceUnavailableException());

        assertThrows(CourseServiceUnavailableException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(offerRepository, offerStockService, orderHoldService);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: publication expires in the future -> passes expiry check")
    void createOrder_shouldPass_whenPublicationExpiresInTheFuture() {
        stubIdempotencyServiceToCreate();
        activeOffer.setPublicationExpiresAt(FIXED_NOW.plusMinutes(1));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(orderRepository, times(1)).save(any(OrderEntity.class));
    }

    // ---- Phase 9 (US-138 T03 DoD closure): wiring OfferStockService into placeOrder ----

    @Test
    @DisplayName("createOrder: unlimited offer -> reserveIfFinite is called, persisted stockReservationId is null (9.1)")
    void createOrder_shouldPersistNullStockReservationId_whenOfferIsUnlimited() {
        stubIdempotencyServiceToCreate();
        activeOffer.setAvailableStock(null);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(offerStockService.reserveIfFinite(activeOffer)).thenReturn(Optional.empty());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(offerStockService, times(1)).reserveIfFinite(activeOffer);
        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        assertNull(captor.getValue().getStockReservationId());
    }

    @Test
    @DisplayName("createOrder: snapshots the offer's item type (issue #81), name, units (US-1051 T02) and icon "
            + "(Task #13385) on the persisted order")
    void createOrder_shouldSnapshotOfferItemType() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.LIFE);
        activeOffer.setCustomName("Pack de vidas");
        activeOffer.setLivesGranted(3);
        activeOffer.setIconShape(2);
        activeOffer.setIconVariant("crimson");
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(offerStockService.reserveIfFinite(activeOffer)).thenReturn(Optional.empty());
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        assertEquals(ItemType.LIFE, captor.getValue().getItemType());
        assertEquals("Pack de vidas", captor.getValue().getOfferName());
        assertEquals(3, captor.getValue().getQuantity());
        assertEquals(2, captor.getValue().getIconShape());
        assertEquals("crimson", captor.getValue().getIconVariant());
    }

    @Test
    @DisplayName("createOrder: finite offer with a successful reservation -> stockReservationId equals the "
            + "reserved value (9.2)")
    void createOrder_shouldPersistStockReservationId_whenReservationSucceeds() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(offerStockService.reserveIfFinite(activeOffer)).thenReturn(Optional.of("stk-rsv-abc123"));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        assertEquals("stk-rsv-abc123", captor.getValue().getStockReservationId());
    }

    // ---- 2.6: appliedPrice = OrderEntity.normalizePrice(coinPrice) (item 10 / FD7, single normalization rule) ----

    @Test
    @DisplayName("createOrder: appliedPrice is coinPrice normalized via OrderEntity.normalizePrice (AD6/N3, item 10/FD7)")
    void createOrder_shouldSnapshotAppliedPriceAtScaleTwo() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        BigDecimal expected = OrderEntity.normalizePrice(BigDecimal.valueOf(activeOffer.getCoinPrice()));
        assertEquals(0, expected.compareTo(captor.getValue().getAppliedPrice()));
    }

    // ---- 2.7: successful path persists CREATED; method is @Transactional ----

    @Test
    @DisplayName("createOrder: successful path persists exactly one CREATED order and maps the response")
    void createOrder_shouldPersistCreatedOrder_whenAllGatesPass() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        PurchaseOrderResponseDto expectedResponse = PurchaseOrderResponseDto.builder().orderId("42").build();
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(expectedResponse);

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);
        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository, times(1)).save(captor.capture());
        OrderEntity saved = captor.getValue();
        assertEquals(OrderStatus.CREATED, saved.getStatus());
        assertNotNull(saved.getOrderRef());
        assertEquals(COURSE_ID, saved.getCourseId());
        assertEquals(STUDENT_ID, saved.getStudentId());
        assertEquals(OFFER_ID, saved.getOfferId());
        assertEquals(request.getIdempotencyKey(), saved.getIdempotencyKey());
        assertEquals(expectedResponse, response);
    }

    // ---- US-139 / Task-986: idempotency wiring ----

    @Test
    @DisplayName("createOrder: builds the idempotency context from the normalized studentId and the request")
    void createOrder_shouldBuildIdempotencyContext_fromNormalizedStudentIdAndRequest() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "  " + STUDENT_ID + "  ", request);

        ArgumentCaptor<PurchaseIdempotencyContext> captor = ArgumentCaptor.forClass(PurchaseIdempotencyContext.class);
        verify(purchaseIdempotencyService).executeOnce(captor.capture(), any(), any());
        PurchaseIdempotencyContext ctx = captor.getValue();
        assertEquals(request.getIdempotencyKey(), ctx.idempotencyKey());
        assertEquals(STUDENT_ID, ctx.studentId());
        assertEquals(COURSE_ID, ctx.courseId());
        assertEquals(OFFER_ID, ctx.offerId());
    }

    @Test
    @DisplayName("createOrder: the fingerprint computed by the idempotency service reaches the persisted order")
    void createOrder_shouldPassComputedFingerprintThroughToPlaceOrder() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        assertEquals("stub-fingerprint", captor.getValue().getRequestFingerprint());
    }

    @Test
    @DisplayName("createOrder: delegates entirely to the idempotency service's replay branch, never touches placeOrder")
    void createOrder_shouldDelegateReplayToMapper_whenIdempotencyServiceReplays() {
        OrderEntity existing = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey(request.getIdempotencyKey())
                .requestFingerprint("f".repeat(64))
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        PurchaseOrderResponseDto replayedResponse = PurchaseOrderResponseDto.builder().orderId("42").build();
        when(mapper.toResponse(existing)).thenReturn(replayedResponse);
        when(purchaseIdempotencyService.executeOnce(any(), any(), any())).thenAnswer(invocation -> {
            Function<OrderEntity, Object> replay = invocation.getArgument(2);
            return replay.apply(existing);
        });

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertEquals(replayedResponse, response);
        verifyNoInteractions(purchaseValidationService);
        verifyNoInteractions(offerRepository);
        verifyNoInteractions(orderHoldService);
        verify(orderRepository, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: replay succeeds without invoking enrollment validation even if Course service is unavailable")
    void createOrder_shouldNotInvokeValidationOnReplay_evenIfServiceFails() {
        lenient().doThrow(new CourseServiceUnavailableException())
                .when(purchaseValidationService).validateStudentCanPurchase(any(), any());

        OrderEntity existing = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey(request.getIdempotencyKey())
                .requestFingerprint("f".repeat(64))
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        PurchaseOrderResponseDto replayedResponse = PurchaseOrderResponseDto.builder().orderId("42").build();
        when(mapper.toResponse(existing)).thenReturn(replayedResponse);
        when(purchaseIdempotencyService.executeOnce(any(), any(), any())).thenAnswer(invocation -> {
            Function<OrderEntity, Object> replay = invocation.getArgument(2);
            return replay.apply(existing);
        });

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertEquals(replayedResponse, response);
        verifyNoInteractions(purchaseValidationService);
        verifyNoInteractions(offerRepository);
        verifyNoInteractions(orderHoldService);
        verify(orderRepository, never()).save(any());
    }

    // ---- Phase 3 (US-138 T03, HD3): createOrder wires into OrderHoldService ----

    @Test
    @DisplayName("createOrder: 202 response is built while the order is still CREATED, "
            + "then requestHold is called exactly once (HD3, D1)")
    void createOrder_shouldMapResponseWhileCreated_thenCallRequestHoldOnce() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity toSave = invocation.getArgument(0);
            toSave.setId(ORDER_ID);
            return toSave;
        });

        AtomicReference<OrderStatus> statusSeenByMapper = new AtomicReference<>();
        AtomicReference<OrderEntity> savedOrderRef = new AtomicReference<>();
        when(mapper.toResponse(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity mapped = invocation.getArgument(0);
            statusSeenByMapper.set(mapped.getStatus());
            savedOrderRef.set(mapped);
            return PurchaseOrderResponseDto.builder().orderId(String.valueOf(ORDER_ID)).status("PROCESSING").build();
        });
        // Simulates OrderHoldService transitioning the order after the response was already built.
        doAnswer(invocation -> {
            savedOrderRef.get().transitionTo(OrderStatus.HOLD_REQUESTED);
            return null;
        }).when(orderHoldService).requestHold(ORDER_ID);

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertEquals(OrderStatus.CREATED, statusSeenByMapper.get());
        assertEquals("PROCESSING", response.getStatus());
        verify(orderHoldService, times(1)).requestHold(ORDER_ID);
        InOrder inOrder = inOrder(mapper, orderHoldService);
        inOrder.verify(mapper).toResponse(any(OrderEntity.class));
        inOrder.verify(orderHoldService).requestHold(ORDER_ID);
    }

    @Test
    @DisplayName("createOrder: requestHold is not called when enrollment validation fails (403/503, no persistence)")
    void createOrder_shouldNotCallRequestHold_whenEnrollmentFails() {
        stubIdempotencyServiceToCreate();
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(orderHoldService);
    }

    @Test
    @DisplayName("createOrder: requestHold is not called when the offer gate fails before persistence (404/409)")
    void createOrder_shouldNotCallRequestHold_whenOfferGateFails() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.empty());

        assertThrows(CatalogOfferNotFoundException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verifyNoInteractions(orderHoldService);
    }

    // ---- Phase 5 (item 5 / FD4, reverses AD7): enrollment runs with no active transaction ----

    @Test
    @DisplayName("createOrder: the method is no longer annotated @Transactional (item 5, reverses AD7)")
    void createOrder_shouldNotBeAnnotatedTransactional() throws NoSuchMethodException {
        Method method = PurchaseOrderServiceImpl.class.getMethod(
                "createOrder", java.util.UUID.class, String.class, String.class, PurchaseOrderRequestDto.class);
        assertFalse(method.isAnnotationPresent(org.springframework.transaction.annotation.Transactional.class));
    }

    @Test
    @DisplayName("createOrder: enrollment validation runs before the transaction is opened")
    void createOrder_shouldRunEnrollmentValidation_beforeOpeningTransaction() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(mock(TransactionStatus.class));

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        InOrder inOrder = inOrder(purchaseValidationService, transactionManager);
        inOrder.verify(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);
        inOrder.verify(transactionManager).getTransaction(any(TransactionDefinition.class));
    }

    @Test
    @DisplayName("createOrder: a 403 from enrollment never opens a transaction")
    void createOrder_shouldNeverOpenTransaction_whenEnrollmentIsDenied() {
        stubIdempotencyServiceToCreate();
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                .when(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class,
                () -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request));

        verify(transactionManager, never()).getTransaction(any(TransactionDefinition.class));
    }

    // ---- 2.8: findOwnedOrder -> 404 / 403 ----

    @Test
    @DisplayName("findOwnedOrder: OrderNotFoundException when no matching order exists")
    void findOwnedOrder_shouldThrowOrderNotFound_whenAbsent() {
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("findOwnedOrder: OrderAccessDeniedException when the order belongs to another student (P6)")
    void findOwnedOrder_shouldThrowOrderAccessDenied_whenNotOwner() {
        OrderEntity foreignOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId("someone-else")
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(foreignOrder));

        assertThrows(OrderAccessDeniedException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
    }

    @Test
    @DisplayName("findOwnedOrder: returns the mapped response when the requester owns the order")
    void findOwnedOrder_shouldReturnResponse_whenOwner() {
        OrderEntity ownedOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(ownedOrder));
        OrderStatusEventDto expected = OrderStatusEventDto.builder().orderId("42").build();
        when(eventMapper.toEvent(ownedOrder)).thenReturn(expected);

        OrderStatusEventDto response = purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID);

        assertNotNull(response);
        assertEquals(expected, response);
        verify(accessGate).require(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("findOwnedOrder: the owner who is no longer a student of the course is denied, nothing mapped")
    void findOwnedOrder_shouldBeDenied_whenTheOwnerLeftTheCourse() {
        OrderEntity ownedOrder = OrderEntity.builder()
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(ownedOrder));
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
        verifyNoInteractions(eventMapper);
    }

    @Test
    @DisplayName("findOwnedOrder: another student's order is 403 before asking Cursos")
    void findOwnedOrder_shouldNotCallTheGate_whenNotOwner() {
        OrderEntity foreignOrder = OrderEntity.builder()
                .id(ORDER_ID)
                .studentId("usr-other")
                .courseId(COURSE_ID)
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(foreignOrder));

        assertThrows(OrderAccessDeniedException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, STUDENT_ID));
        verifyNoInteractions(accessGate);
    }

    // ---- Phase 4 (item 4 / FD3): normalizeRequesterId trims, no case fold ----

    @Test
    @DisplayName("findOwnedOrder: a padded X-User-Id (\"  usr-1  \") is treated as owning the trimmed studentId")
    void findOwnedOrder_shouldTreatPaddedRequesterIdAsOwner_whenTrimmedMatches() {
        OrderEntity ownedOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId("usr-1")
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(ownedOrder));
        OrderStatusEventDto expected = OrderStatusEventDto.builder().orderId("42").build();
        when(eventMapper.toEvent(ownedOrder)).thenReturn(expected);

        OrderStatusEventDto response = purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, "  usr-1  ");

        assertEquals(expected, response);
    }

    @Test
    @DisplayName("findOwnedOrder: a null requester id yields OrderAccessDeniedException, not an NPE")
    void findOwnedOrder_shouldThrowOrderAccessDenied_whenRequesterIsNull() {
        OrderEntity ownedOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(ownedOrder));

        assertThrows(OrderAccessDeniedException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, null));
    }

    @Test
    @DisplayName("createOrder: the trimmed requester id reaches enrollment validation and the persisted studentId")
    void createOrder_shouldUseTrimmedRequesterId_forEnrollmentAndPersistence() {
        stubIdempotencyServiceToCreate();
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(OrderEntity.class))).thenReturn(PurchaseOrderResponseDto.builder().build());

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "  " + STUDENT_ID + "  ", request);

        verify(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);
        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderRepository).save(captor.capture());
        assertEquals(STUDENT_ID, captor.getValue().getStudentId());
    }

    @Test
    @DisplayName("findOwnedOrder: comparison is case-sensitive, no case folding")
    void findOwnedOrder_shouldNotFoldCase_duringOwnershipComparison() {
        OrderEntity foreignOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId("abc123")
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(foreignOrder));

        assertThrows(OrderAccessDeniedException.class,
                () -> purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, ORDER_ID, "ABC123"));
    }

    // ---- Phase 6 (item 1 / FD1+FD2): findOrder(orderId), no ownership check ----

    @Test
    @DisplayName("findOrder: returns the mapped response for an existing order regardless of owner")
    void findOrder_shouldReturnResponse_regardlessOfOwner() {
        OrderEntity foreignOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .studentId("someone-else")
                .status(OrderStatus.CREATED)
                .courseId(COURSE_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("10.00"))
                .idempotencyKey("k")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.of(foreignOrder));
        OrderStatusEventDto expected = OrderStatusEventDto.builder().orderId("42").build();
        when(eventMapper.toEvent(foreignOrder, true)).thenReturn(expected);

        OrderStatusEventDto response = purchaseOrderService.findOrder(TestOrganizations.ORG_A, ORDER_ID);

        assertEquals(expected, response);
    }

    @Test
    @DisplayName("findOrder: OrderNotFoundException when no matching order exists")
    void findOrder_shouldThrowOrderNotFound_whenAbsent() {
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_ID)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class,
                () -> purchaseOrderService.findOrder(TestOrganizations.ORG_A, ORDER_ID));
    }

    @Test
    @DisplayName("createOrder: AI credits offer when reservation is PENDING -> rejects order without hold")
    void createOrder_aiCredits_whenReservationPending_rejectsOrderWithoutHold() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.AI_CREDITS);
        activeOffer.setCapacityPoolId(UUID.randomUUID());
        activeOffer.setCreditsQuantity(100);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AiCreditOrderEntity pendingReservation = AiCreditOrderEntity.builder()
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(aiCreditOrderService.reserve(any())).thenReturn(pendingReservation);

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderClosureEffects).closeUnsuccessfully(captor.capture());
        assertEquals(OrderStatus.REJECTED, captor.getValue().getStatus());
        assertEquals(OrderRejectionReason.AI_CREDITS_UNAVAILABLE, captor.getValue().getRejectionReason());
        verifyNoInteractions(orderHoldService);
    }

    @Test
    @DisplayName("createOrder: AI credits offer without capacity pool or credits -> rejects immediately without reserve")
    void createOrder_aiCredits_whenOfferMissingPoolOrCredits_rejectsImmediatelyWithoutCallingReserve() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.AI_CREDITS);
        activeOffer.setCapacityPoolId(null);
        activeOffer.setCreditsQuantity(null);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderClosureEffects).closeUnsuccessfully(captor.capture());
        assertEquals(OrderStatus.REJECTED, captor.getValue().getStatus());
        assertEquals(OrderRejectionReason.AI_CREDITS_UNAVAILABLE, captor.getValue().getRejectionReason());
        verifyNoInteractions(aiCreditOrderService, orderHoldService);
    }

    @Test
    @DisplayName("createOrder: AI credits offer when reservation succeeds -> requests hold")
    void createOrder_aiCredits_whenReservationSucceeds_requestsHold() {
        stubIdempotencyServiceToCreate();
        activeOffer.setItemType(ItemType.AI_CREDITS);
        activeOffer.setCapacityPoolId(UUID.randomUUID());
        activeOffer.setCreditsQuantity(100);
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, OFFER_ID, COURSE_ID))
                .thenReturn(Optional.of(activeOffer));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(activeOffer));
        when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AiCreditOrderEntity reserved = AiCreditOrderEntity.builder()
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .build();
        when(aiCreditOrderService.reserve(any())).thenReturn(reserved);

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        verify(orderHoldService).requestHold(any());
        verifyNoInteractions(orderClosureEffects);
    }
}
