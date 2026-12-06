package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.OrderCancellationService;
import ar.edu.utn.frc.tup.p4.services.StudentOrderQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class StudentOrderControllerTest {

    private static final String BASE_URL = "/api/market/orders";
    private static final String DETAIL_URL = "/api/market/orders/{orderId}";
    private static final String CANCEL_URL = "/api/market/orders/{orderId}/cancel";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String PROBLEM_JSON = "application/problem+json";

    private MockMvc mockMvc;

    @Mock
    private StudentOrderQueryService studentOrderQueryService;

    @Mock
    private OrderCancellationService orderCancellationService;

    @Mock
    private StudentOrderAccessGate accessGate;

    @InjectMocks
    private StudentOrderController studentOrderController;

    @Captor
    private ArgumentCaptor<Pageable> pageableCaptor;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(studentOrderController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    private OrderSummaryDto buildSummary(OrderStatus status, String failureReason) {
        return OrderSummaryDto.builder()
                .orderId(42L)
                .offerId(7L)
                .customName("Escudo de Hierro")
                .coinPrice(new BigDecimal("150.00"))
                .status(status)
                .createdAt(LocalDateTime.of(2026, 9, 20, 10, 30))
                .failureReason(failureReason)
                .build();
    }

    @Test
    @DisplayName("GET /orders - 200 with the content + page envelope")
    void getMyOrders_shouldReturnPagedEnvelope_whenStudentHasPurchases() throws Exception {
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of(buildSummary(OrderStatus.CONFIRMED, null)), pageable, 37));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content[0].order_id").value(42))
                .andExpect(jsonPath("$.content[0].custom_name").value("Escudo de Hierro"))
                .andExpect(jsonPath("$.content[0].coin_price").value(150.00))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.total_elements").value(37))
                .andExpect(jsonPath("$.page.total_pages").value(2));
    }

    @Test
    @DisplayName("GET /orders - 200 with order_ref filter param")
    void getMyOrders_shouldFilterByOrderRef_whenParameterSupplied() throws Exception {
        UUID orderRef = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        OrderSummaryDto summary = buildSummary(OrderStatus.CONFIRMED, null);
        summary.setOrderRef(orderRef);
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(orderRef)), any()))
                .thenReturn(new PageImpl<>(List.of(summary)));

        mockMvc.perform(get(BASE_URL)
                        .param("courseId", COURSE_ID)
                        .param("order_ref", orderRef.toString())
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].order_ref").value(orderRef.toString()));

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(orderRef)), any());
    }

    @Test
    @DisplayName("GET /orders - a repeated order_ref passes every value to the query (#437)")
    void getMyOrders_shouldPassEveryOrderRef_whenParameterIsRepeated() throws Exception {
        UUID first = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        UUID second = UUID.fromString("9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77");
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(first, second)), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL)
                        .param("courseId", COURSE_ID)
                        .param("order_ref", first.toString(), second.toString())
                        .header(IdentityHeaders.USER_ID, STUDENT_ID))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(first, second)), any());
    }

    @Test
    @DisplayName("GET /orders - comma-separated order_ref values are split (#437)")
    void getMyOrders_shouldSplitOrderRefs_whenValuesAreCommaSeparated() throws Exception {
        UUID first = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        UUID second = UUID.fromString("9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77");
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(first, second)), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL)
                        .param("courseId", COURSE_ID)
                        .param("order_ref", first + "," + second)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID),
                eq(List.of(first, second)), any());
    }

    @Test
    @DisplayName("GET /orders - 400 when an order_ref is not a UUID (#437)")
    void getMyOrders_shouldReturn400_whenAnOrderRefIsNotAUuid() throws Exception {
        mockMvc.perform(get(BASE_URL)
                        .param("courseId", COURSE_ID)
                        .param("order_ref", "598b00cf-d186-422b-b1c6-3cee1e1a41c2", "not-a-uuid")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("order_ref"));

        verifyNoInteractions(studentOrderQueryService);
    }

    @Test
    @DisplayName("GET /orders - a chest order carries order_kind and chest_id in snake_case (#437)")
    void getMyOrders_shouldExposeOrderKindAndChestId_whenOrderIsAChest() throws Exception {
        OrderSummaryDto chest = OrderSummaryDto.builder()
                .orderId(43L)
                .orderKind(OrderKind.CHEST)
                .chestId(7L)
                .customName("Cofre de la semana")
                .coinPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CONFIRMED)
                .build();
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of(chest)));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].order_kind").value("CHEST"))
                .andExpect(jsonPath("$.content[0].chest_id").value(7))
                .andExpect(jsonPath("$.content[0].offer_id").doesNotExist());
    }

    @Test
    @DisplayName("GET /orders - the payload never carries internal saga tokens")
    void getMyOrders_shouldNotExposeInternalFields_whenSerializingTheEntry() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of(buildSummary(OrderStatus.CONFIRMED, null))));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].hold_id").doesNotExist())
                .andExpect(jsonPath("$.content[0].stock_reservation_id").doesNotExist())
                .andExpect(jsonPath("$.content[0].idempotency_key").doesNotExist())
                .andExpect(jsonPath("$.content[0].student_id").doesNotExist())
                .andExpect(jsonPath("$.content[0].deleted").doesNotExist());
    }

    @Test
    @DisplayName("GET /orders - a successful purchase omits failureReason entirely")
    void getMyOrders_shouldOmitFailureReason_whenPurchaseSucceeded() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of(buildSummary(OrderStatus.CONFIRMED, null))));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].failure_reason").doesNotExist());
    }

    @Test
    @DisplayName("GET /orders - a failed purchase carries its reason")
    void getMyOrders_shouldCarryFailureReason_whenPurchaseFailed() throws Exception {
        String reason = "No tenías monedas suficientes para completar la compra.";
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of(buildSummary(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, reason))));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].failure_reason").value(reason));
    }

    @Test
    @DisplayName("GET /orders - the page request forces createdAt descending")
    void getMyOrders_shouldForceCreatedAtDescending_whenBuildingThePageRequest() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), pageableCaptor.capture());
        Sort.Order order = pageableCaptor.getValue().getSort().getOrderFor("createdAt");
        assert order != null;
        org.junit.jupiter.api.Assertions.assertEquals(Sort.Direction.DESC, order.getDirection());
    }

    @Test
    @DisplayName("GET /orders - the page size defaults to 20 when the parameter is omitted")
    void getMyOrders_shouldDefaultToTwentyPerPage_whenNoSizeParameterIsSupplied() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), pageableCaptor.capture());
        org.junit.jupiter.api.Assertions.assertEquals(20, pageableCaptor.getValue().getPageSize());
        org.junit.jupiter.api.Assertions.assertEquals(0, pageableCaptor.getValue().getPageNumber());
    }

    @Test
    @DisplayName("GET /orders - an oversized page size is clamped instead of refused")
    void getMyOrders_shouldClampPageSize_whenRequestedSizeExceedsTheMaximum() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).param("size", "500").header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), pageableCaptor.capture());
        org.junit.jupiter.api.Assertions.assertEquals(100, pageableCaptor.getValue().getPageSize());
    }

    @Test
    @DisplayName("GET /orders - a supplied studentId parameter is ignored in favour of X-User-Id")
    void getMyOrders_shouldIgnoreSuppliedStudentId_whenTheParameterIsPresent() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL)
                        .param("courseId", COURSE_ID)
                        .param("studentId", "usr-student-999")
                        .header("X-User-Id", STUDENT_ID)
                        .header("X-Organization-Id", TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk());

        verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any());
    }

    @Test
    @DisplayName("GET /orders - omitting courseId is a 400, not a 500")
    void getMyOrders_shouldReturnBadRequest_whenCourseIdIsMissing() throws Exception {
        mockMvc.perform(get(BASE_URL).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("courseId"));
    }

    @Test
    @DisplayName("GET /orders/{orderId} - 200 with the detail payload")
    void getMyOrderDetail_shouldReturnDetail_whenOrderIsOwnedByTheCaller() throws Exception {
        OrderDetailDto detail = OrderDetailDto.builder()
                .orderId(42L)
                .courseId(COURSE_ID)
                .offerId(7L)
                .customName("Escudo de Hierro")
                .coinPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CONFIRMED)
                .createdAt(LocalDateTime.of(2026, 9, 20, 10, 30))
                .updatedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        when(studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, "42", STUDENT_ID)).thenReturn(detail);

        mockMvc.perform(get(DETAIL_URL, 42L).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_id").value(42))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.hold_id").doesNotExist())
                .andExpect(jsonPath("$.idempotency_key").doesNotExist())
                .andExpect(jsonPath("$.failure_reason").doesNotExist());
    }

    @Test
    @DisplayName("GET /orders/{orderId} - 200 when looked up by orderRef UUID")
    void getMyOrderDetail_shouldReturnDetail_whenLookedUpByUuid() throws Exception {
        UUID orderRef = UUID.fromString("598b00cf-d186-422b-b1c6-3cee1e1a41c2");
        OrderDetailDto detail = OrderDetailDto.builder()
                .orderId(42L)
                .orderRef(orderRef)
                .courseId(COURSE_ID)
                .offerId(7L)
                .customName("Escudo de Hierro")
                .coinPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CONFIRMED)
                .createdAt(LocalDateTime.of(2026, 9, 20, 10, 30))
                .updatedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        when(studentOrderQueryService.getStudentOrderDetail(TestOrganizations.ORG_A, orderRef.toString(), STUDENT_ID)).thenReturn(detail);

        mockMvc.perform(get(DETAIL_URL, orderRef.toString()).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_id").value(42))
                .andExpect(jsonPath("$.order_ref").value(orderRef.toString()))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID));
    }

    @Test
    @DisplayName("GET /orders/{orderId} - the three refusal causes produce one identical 404")
    void getMyOrderDetail_shouldReturnIndistinguishable404_whenOrderIsMissingForeignOrDeleted() throws Exception {
        String message = "La orden solicitada no existe o no pertenece al alumno.";
        when(studentOrderQueryService.getStudentOrderDetail(eq(TestOrganizations.ORG_A), any(String.class), eq(STUDENT_ID)))
                .thenThrow(new OrderNotFoundException(message));

        for (long orderId : new long[] {1L, 2L, 3L}) {
            mockMvc.perform(get(DETAIL_URL, orderId).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-not-found"))
                .andExpect(jsonPath("$.detail").value(message));
        }
    }

    @Test
    @DisplayName("GET /orders - 400 missing-header without X-User-Id, never a default user (US-5214 T03)")
    void getMyOrders_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(studentOrderQueryService);
    }

    @Test
    @DisplayName("GET /orders/{orderId} - 400 missing-header without X-User-Id (US-5214 T03)")
    void getMyOrderDetail_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(get(DETAIL_URL, 42L))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(studentOrderQueryService);
    }

    @Test
    @DisplayName("POST /orders/{orderId}/cancel - 200 with the cancelled detail payload (US-9733)")
    void cancelMyOrder_shouldReturnCancelledDetail_whenOrderCancelledSuccessfully() throws Exception {
        OrderDetailDto detail = OrderDetailDto.builder()
                .orderId(42L)
                .courseId(COURSE_ID)
                .offerId(7L)
                .customName("Escudo de Hierro")
                .coinPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CANCELLED)
                .cancellationReason(OrderCancellationReason.CANCELLED_BY_STUDENT)
                .failureReason("Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.")
                .createdAt(LocalDateTime.of(2026, 9, 20, 10, 30))
                .updatedAt(LocalDateTime.of(2026, 9, 20, 10, 35))
                .build();
        when(orderCancellationService.cancelOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(detail);

        mockMvc.perform(post(CANCEL_URL, 42L).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_id").value(42))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellation_reason").value("CANCELLED_BY_STUDENT"))
                .andExpect(jsonPath("$.failure_reason").value(
                        "Cancelaste la compra. Las monedas reservadas vuelven a tu saldo."));

        verify(orderCancellationService).cancelOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID);
    }

    @Test
    @DisplayName("POST /orders/{orderId}/cancel - 404 when order does not exist or not owned (US-9733)")
    void cancelMyOrder_shouldReturn404_whenOrderNotFound() throws Exception {
        String message = "La orden solicitada no existe o no pertenece al alumno.";
        when(orderCancellationService.cancelOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID))
                .thenThrow(new OrderNotFoundException(message));

        mockMvc.perform(post(CANCEL_URL, 42L).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-not-found"))
                .andExpect(jsonPath("$.detail").value(message));
    }

    @Test
    @DisplayName("POST /orders/{orderId}/cancel - 409 when order is not cancellable (US-9733)")
    void cancelMyOrder_shouldReturn409_whenOrderNotCancellable() throws Exception {
        when(orderCancellationService.cancelOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID))
                .thenThrow(new OrderNotCancellableException(42L, OrderStatus.ITEM_PROVISIONED));

        mockMvc.perform(post(CANCEL_URL, 42L).header(IdentityHeaders.USER_ID, STUDENT_ID).header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-not-cancellable"))
                .andExpect(jsonPath("$.error").value("ORDER_NOT_CANCELLABLE"))
                .andExpect(jsonPath("$.detail").value(
                        "La orden 42 no puede cancelarse porque su estado actual es ITEM_PROVISIONED."));
    }

    @Test
    @DisplayName("POST /orders/{orderId}/cancel - 400 missing-header without X-User-Id (US-9733)")
    void cancelMyOrder_withoutUserId_returns400MissingHeader() throws Exception {
        mockMvc.perform(post(CANCEL_URL, 42L))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/missing-header"))
                .andExpect(jsonPath("$.detail").value(containsString(IdentityHeaders.USER_ID)));

        verifyNoInteractions(orderCancellationService);
    }

    @Test
    @DisplayName("GET /orders - the course gate runs before the listing")
    void getMyOrders_shouldCheckTheCourse_beforeListing() throws Exception {
        when(studentOrderQueryService.getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any()))
                .thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isOk());

        InOrder order = inOrder(accessGate, studentOrderQueryService);
        order.verify(accessGate).require(COURSE_ID, STUDENT_ID);
        order.verify(studentOrderQueryService).getStudentOrders(eq(TestOrganizations.ORG_A), eq(STUDENT_ID), eq(COURSE_ID), any());
    }

    @Test
    @DisplayName("GET /orders - 403 when the user is not a student of the course, nothing listed")
    void getMyOrders_shouldReturnForbidden_whenNotEnrolled() throws Exception {
        doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));

        verifyNoInteractions(studentOrderQueryService);
    }

    @Test
    @DisplayName("GET /orders - 403 when the course market is not enabled, nothing listed")
    void getMyOrders_shouldReturnForbidden_whenMarketDisabled() throws Exception {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(accessGate).require(COURSE_ID, STUDENT_ID);

        mockMvc.perform(get(BASE_URL).param("courseId", COURSE_ID).header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));

        verifyNoInteractions(studentOrderQueryService);
    }
}
