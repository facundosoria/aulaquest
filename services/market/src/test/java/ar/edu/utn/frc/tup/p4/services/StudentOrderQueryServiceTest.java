package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRefFilter;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderQueryServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentOrderQueryServiceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "STUDENT_501";
    private static final String OFFER_NAME = "Escudo de Hierro";
    private static final UUID ORDER_REF = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
    private static final Pageable FIRST_PAGE =
            PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private StudentOrderAccessGate accessGate;

    @Captor
    private ArgumentCaptor<Collection<Long>> offerIdsCaptor;

    private StudentOrderQueryService studentOrderQueryService;

    @BeforeEach
    void setUp() {
        studentOrderQueryService =
                new StudentOrderQueryServiceImpl(orderRepository, offerRepository, new OrderMapper(),
                        org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView.class),
                        accessGate, null);
    }

    private OrderEntity buildOrder(Long id, Long offerId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .orderRef(ORDER_REF)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .itemType(ItemType.SHIELD)
                .appliedPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CONFIRMED)
                .idempotencyKey("idem-" + id)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(Boolean.FALSE)
                .build();
    }

    private CourseCatalogOfferEntity buildOffer(Long id, String customName) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId(COURSE_ID)
                .templateId("TEMPLATE_1")
                .itemType(ItemType.SHIELD)
                .customName(customName)
                .coinPrice(150)
                .build();
    }

    @Test
    @DisplayName("Listing queries the repository scoped to the caller and the course")
    void getStudentOrders_shouldQueryScopedToCallerAndCourse_whenListingIsRequested() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(buildOrder(1L, 7L)), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of(buildOffer(7L, OFFER_NAME)));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        verify(orderRepository).findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);
        assertEquals(1, page.getTotalElements());
        assertEquals(1L, page.getContent().get(0).getOrderId());
        assertEquals(ORDER_REF, page.getContent().get(0).getOrderRef());
        assertEquals(OFFER_NAME, page.getContent().get(0).getCustomName());
        assertEquals(ItemType.SHIELD, page.getContent().get(0).getItemType());
    }

    @Test
    @DisplayName("Listing filtered by orderRef queries the repository with orderRef")
    void getStudentOrders_shouldFilterByOrderRef_whenOrderRefProvided() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, Set.of(ORDER_REF), FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(buildOrder(1L, 7L)), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of(buildOffer(7L, OFFER_NAME)));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A,
                STUDENT_ID, COURSE_ID, List.of(ORDER_REF), FIRST_PAGE);

        verify(orderRepository).findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, Set.of(ORDER_REF), FIRST_PAGE);
        assertEquals(1, page.getTotalElements());
        assertEquals(ORDER_REF, page.getContent().get(0).getOrderRef());
    }

    @Test
    @DisplayName("Repeated and blank orderRefs are dropped before querying (#437)")
    void getStudentOrders_shouldQueryDistinctRefs_whenOrderRefsRepeat() {
        UUID other = UUID.fromString("9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77");
        List<UUID> requested = new ArrayList<>(List.of(ORDER_REF, other, ORDER_REF));
        requested.add(null);
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, Set.of(ORDER_REF, other), FIRST_PAGE))
                .thenReturn(Page.empty(FIRST_PAGE));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A,
                STUDENT_ID, COURSE_ID, requested, FIRST_PAGE);

        assertTrue(page.isEmpty());
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Only blank orderRefs mean no filter, as an empty order_ref did before (#437)")
    void getStudentOrders_shouldListEverything_whenOnlyBlankOrderRefsArrive() {
        List<UUID> requested = new ArrayList<>();
        requested.add(null);
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(Page.empty(FIRST_PAGE));

        studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, requested,
                FIRST_PAGE);

        verify(orderRepository).findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);
    }

    @Test
    @DisplayName("More than 100 distinct orderRefs answer 400 without querying (#437)")
    void getStudentOrders_shouldRejectRequest_whenMoreThanMaxDistinctOrderRefs() {
        List<UUID> requested = new ArrayList<>();
        for (int i = 0; i <= OrderRefFilter.MAX_VALUES; i++) {
            requested.add(UUID.randomUUID());
        }

        InvalidRequestException error = assertThrows(InvalidRequestException.class,
                () -> studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID,
                        requested, FIRST_PAGE));

        assertEquals("order_ref", error.getField());
        assertEquals(MarketErrorCode.VALIDATION_OUT_OF_RANGE, error.getFieldCode());
        verifyNoInteractions(orderRepository);
    }

    @Test
    @DisplayName("Exactly 100 distinct orderRefs are accepted (#437)")
    void getStudentOrders_shouldAcceptRequest_whenExactlyMaxDistinctOrderRefs() {
        List<UUID> requested = new ArrayList<>();
        for (int i = 0; i < OrderRefFilter.MAX_VALUES; i++) {
            requested.add(UUID.randomUUID());
        }
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndOrderRefInAndDeletedFalse(
                eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any(), eq(FIRST_PAGE)))
                .thenReturn(Page.empty(FIRST_PAGE));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A,
                STUDENT_ID, COURSE_ID, requested, FIRST_PAGE);

        assertTrue(page.isEmpty());
    }

    @Test
    @DisplayName("A student with no purchases gets an empty page and no offer lookup")
    void getStudentOrders_shouldReturnEmptyPage_whenStudentHasNoOrders() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(), FIRST_PAGE, 0));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        assertTrue(page.getContent().isEmpty());
        assertEquals(0, page.getTotalElements());
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Names for a page of 20 orders over 12 offers are resolved in a single deduplicated call")
    void getStudentOrders_shouldResolveNamesInASingleCall_whenPageReferencesRepeatedOffers() {
        List<OrderEntity> orders = new ArrayList<>();
        List<CourseCatalogOfferEntity> offers = new ArrayList<>();
        for (long i = 0; i < 20; i++) {
            orders.add(buildOrder(i + 1, i % 12 + 1));
        }
        for (long offerId = 1; offerId <= 12; offerId++) {
            offers.add(buildOffer(offerId, "Oferta " + offerId));
        }
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(orders, FIRST_PAGE, 20));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(offers);

        studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        verify(offerRepository, times(1)).findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), offerIdsCaptor.capture(), eq(COURSE_ID));
        assertEquals(12, offerIdsCaptor.getValue().size());
    }

    @Test
    @DisplayName("A soft-deleted offer still resolves its display name")
    void getStudentOrders_shouldResolveName_whenReferencedOfferWasSoftDeleted() {
        CourseCatalogOfferEntity softDeleted = buildOffer(7L, OFFER_NAME);
        softDeleted.setDeleted(Boolean.TRUE);
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(buildOrder(1L, 7L)), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of(softDeleted));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        assertEquals(OFFER_NAME, page.getContent().get(0).getCustomName());
    }

    @Test
    @DisplayName("An order whose offer row is absent is still listed, without a name")
    void getStudentOrders_shouldStillListOrder_whenReferencedOfferRowIsAbsent() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(buildOrder(1L, 99L)), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of());

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        assertEquals(1, page.getContent().size());
        assertNull(page.getContent().get(0).getCustomName());
        assertEquals(ItemType.SHIELD, page.getContent().get(0).getItemType());
        assertEquals(0, new BigDecimal("150.00").compareTo(page.getContent().get(0).getCoinPrice()));
        assertEquals(OrderStatus.CONFIRMED, page.getContent().get(0).getStatus());
    }

    @Test
    @DisplayName("An offer with a null display name does not break the page")
    void getStudentOrders_shouldNotFail_whenReferencedOfferHasNullCustomName() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(buildOrder(1L, 7L)), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of(buildOffer(7L, null)));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        assertEquals(1, page.getContent().size());
        assertNull(page.getContent().get(0).getCustomName());
        assertEquals(ItemType.SHIELD, page.getContent().get(0).getItemType());
    }

    @Test
    @DisplayName("The purchase-time item type wins over a later offer edit")
    void getStudentOrders_shouldUseSnapshottedItemType_whenOfferTypeChanges() {
        OrderEntity order = buildOrder(1L, 7L);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(new PageImpl<>(List.of(order), FIRST_PAGE, 1));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(TestOrganizations.ORG_A), any(), eq(COURSE_ID))).thenReturn(List.of(buildOffer(7L, OFFER_NAME)));

        Page<OrderSummaryDto> page = studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        assertEquals(ItemType.LIFE, page.getContent().get(0).getItemType());
    }

    @Test
    @DisplayName("The listing leaves the course check to the controller, outside the transaction")
    void getStudentOrders_shouldNotCallTheGate_becauseTheControllerChecksTheCourse() {
        when(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE))
                .thenReturn(Page.empty(FIRST_PAGE));

        studentOrderQueryService.getStudentOrders(TestOrganizations.ORG_A, STUDENT_ID, COURSE_ID, FIRST_PAGE);

        verifyNoInteractions(accessGate);
    }

    @Test
    @DisplayName("Detail checks the course of the order before mapping it")
    void getStudentOrderDetail_shouldCheckTheCourseOfTheOrder() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 1L, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 7L)));

        studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID);

        verify(accessGate).require(COURSE_ID, STUDENT_ID);
    }

    @Test
    @DisplayName("Detail of an order whose course the student left is denied, no offer read")
    void getStudentOrderDetail_shouldPropagateTheDenial_whenNoLongerEnrolled() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 1L, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 7L)));
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        assertThrows(StudentNotEnrolledException.class,
                () -> studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID));
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("Detail of an order whose course market is disabled is denied")
    void getStudentOrderDetail_shouldPropagateTheDenial_whenMarketDisabled() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 1L, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 7L)));
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        assertThrows(CourseMarketDisabledException.class,
                () -> studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID));
    }

    @Test
    @DisplayName("Detail resolves through the ownership-scoped finder by numeric string")
    void getStudentOrderDetail_shouldReturnDetail_whenOrderIsOwnedByTheCaller() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 1L, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 7L)));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 7L, COURSE_ID)).thenReturn(Optional.of(buildOffer(7L, OFFER_NAME)));

        OrderDetailDto detail = studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID);

        assertEquals(1L, detail.getOrderId());
        assertEquals(ORDER_REF, detail.getOrderRef());
        assertEquals(COURSE_ID, detail.getCourseId());
        assertEquals(OFFER_NAME, detail.getCustomName());
        assertEquals(ItemType.SHIELD, detail.getItemType());
    }

    @Test
    @DisplayName("Detail resolves through the ownership-scoped finder by UUID orderRef string")
    void getStudentOrderDetail_shouldReturnDetail_whenLookedUpByOrderRefUuid() {
        when(orderRepository.findByOrganizationIdAndOrderRefAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, ORDER_REF, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 7L)));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 7L, COURSE_ID)).thenReturn(Optional.of(buildOffer(7L, OFFER_NAME)));

        OrderDetailDto detail = studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, ORDER_REF.toString(), STUDENT_ID);

        assertEquals(1L, detail.getOrderId());
        assertEquals(ORDER_REF, detail.getOrderRef());
        assertEquals(COURSE_ID, detail.getCourseId());
        assertEquals(OFFER_NAME, detail.getCustomName());
    }

    @Test
    @DisplayName("Detail throws when the ownership-scoped finder resolves empty")
    void getStudentOrderDetail_shouldThrowOrderNotFound_whenFinderResolvesEmpty() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(eq(TestOrganizations.ORG_A), eq(1L), eq(STUDENT_ID)))
                .thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class,
                () -> studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID));
    }

    @Test
    @DisplayName("Detail throws when the identifier is null or empty")
    void getStudentOrderDetail_shouldThrowOrderNotFound_whenIdentifierIsBlank() {
        assertThrows(OrderNotFoundException.class,
                () -> studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "   ", STUDENT_ID));
    }

    @Test
    @DisplayName("Detail is returned without a name when the referenced offer row is absent")
    void getStudentOrderDetail_shouldReturnDetailWithoutName_whenReferencedOfferRowIsAbsent() {
        when(orderRepository.findByOrganizationIdAndIdAndStudentIdAndDeletedFalse(TestOrganizations.ORG_A, 1L, STUDENT_ID))
                .thenReturn(Optional.of(buildOrder(1L, 99L)));
        when(offerRepository.findIncludingLegacyByIdAndCourseId(TestOrganizations.ORG_A, 99L, COURSE_ID)).thenReturn(Optional.empty());

        OrderDetailDto detail = studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "1", STUDENT_ID);

        assertEquals(1L, detail.getOrderId());
        assertEquals(ORDER_REF, detail.getOrderRef());
        assertNull(detail.getCustomName());
        assertEquals(ItemType.SHIELD, detail.getItemType());
    }
}
