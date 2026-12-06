package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferExpiredException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderAccessDeniedException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.services.PurchaseOrderService;
import ar.edu.utn.frc.tup.p4.support.OrganizationMvc;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderControllerTest {

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    @Mock
    private PurchaseOrderService purchaseOrderService;

    @InjectMocks
    private PurchaseOrderController purchaseOrderController;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";
    private static final String STREAM_URL = "/api/market/orders/stream/{orderId}";

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.standaloneSetup(purchaseOrderController)
                .setCustomArgumentResolvers(OrganizationMvc.resolver())
                .defaultRequest(OrganizationMvc.callerRequest())
                .setMessageConverters(RestWire.converter())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addPlaceholderValue("app.api.private-path", "/api/market")
                .build();
    }

    // ---- POST /courses/{courseId}/orders ----

    @Test
    @DisplayName("POST /orders - 202 Accepted con el orderId persistido y status PROCESSING")
    void createOrderShouldReturn202WithPersistedOrder() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-uuid-1234")
                .build();

        PurchaseOrderResponseDto response = PurchaseOrderResponseDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .message("Orden creada correctamente.")
                .sseStreamUrl("/api/market/orders/stream/42")
                .createdAt(LocalDateTime.now())
                .build();

        when(purchaseOrderService.createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any(PurchaseOrderRequestDto.class)))
                .thenReturn(response);

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.course_id").value(COURSE_ID))
                .andExpect(jsonPath("$.offer_id").value(1L))
                .andExpect(jsonPath("$.order_id").value("42"))
                .andExpect(jsonPath("$.sse_stream_url").value("/api/market/orders/stream/42"));
    }

    @Test
    @DisplayName("POST /orders - 403 Forbidden cuando el alumno NO está matriculado en el curso")
    void createOrderShouldReturn403WhenStudentIsNotEnrolled() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String unenrolledStudent = "student-not-enrolled";
        doThrow(new StudentNotEnrolledException(unenrolledStudent, COURSE_ID))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(unenrolledStudent), any());

        String expectedMessage = "El alumno con id '" + unenrolledStudent + "' no está matriculado en el curso '" + COURSE_ID + "'.";

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, unenrolledStudent)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-not-enrolled"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 503 Service Unavailable cuando Cursos no responde o da timeout")
    void createOrderWhenCourseServiceTimesOutShouldReturn503() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String timeoutStudent = "student-timeout";
        doThrow(new CourseServiceUnavailableException())
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(timeoutStudent), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, timeoutStudent)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/course-service-unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.title").value("Service Unavailable"))
                .andExpect(jsonPath("$.detail").value(CourseServiceUnavailableException.DEFAULT_MESSAGE))
                .andExpect(jsonPath("$.message").value(CourseServiceUnavailableException.DEFAULT_MESSAGE));
    }

    @Test
    @DisplayName("POST /orders - 404 Not Found cuando la oferta no existe, fue eliminada o es de otro curso")
    void createOrderShouldReturn404WhenOfferNotFound() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(99L)
                .idempotencyKey("idemp-1")
                .build();

        String expectedMessage = "La oferta con id '99' no existe en el curso 'COURSE_PROG4_2026'.";
        doThrow(new CatalogOfferNotFoundException(expectedMessage))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/catalog-offer-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 409 Conflict con type catalog-offer-inactive cuando la oferta no está publicada")
    void createOrderShouldReturn409WhenOfferInactive() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String expectedMessage = "La oferta con id '1' no está publicada actualmente.";
        doThrow(new CatalogOfferInactiveException(expectedMessage))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/catalog-offer-inactive"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 409 Conflict con type catalog-offer-out-of-stock cuando no hay stock (distinto de inactive)")
    void createOrderShouldReturn409WhenOfferOutOfStock() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String expectedMessage = "La oferta con id '1' no tiene stock disponible.";
        doThrow(new CatalogOfferOutOfStockException(expectedMessage))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/catalog-offer-out-of-stock"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 409 Conflict con type ttl-boost-unavailable cuando el boost TTL está deshabilitado")
    void createOrderShouldReturn409WhenTtlBoostUnavailable() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String expectedMessage = new TtlBoostUnavailableException(1L).getMessage();
        doThrow(new TtlBoostUnavailableException(1L))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/ttl-boost-unavailable"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 409 Conflict con type catalog-offer-expired cuando la oferta ha caducado")
    void createOrderShouldReturn409WhenOfferExpired() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        String expectedMessage = "La oferta con id '1' ha caducado.";
        doThrow(new CatalogOfferExpiredException(expectedMessage))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/catalog-offer-expired"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request cuando falta el header X-User-Id obligatorio")
    void createOrderShouldReturn400WhenUserIdHeaderIsMissing() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-1")
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request cuando el offerId es nulo/inválido o el idempotencyKey está en blanco")
    void createOrderShouldReturn400WhenRequestIsInvalid() throws Exception {
        PurchaseOrderRequestDto nullOfferRequest = PurchaseOrderRequestDto.builder()
                .offerId(null)
                .idempotencyKey("idemp-1")
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(nullOfferRequest)))
                .andExpect(status().isBadRequest());

        PurchaseOrderRequestDto blankKeyRequest = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("  ")
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(blankKeyRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("idempotencyKey"));
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request cuando el offerId es negativo")
    void createOrderShouldReturn400WhenOfferIdIsNegative() throws Exception {
        PurchaseOrderRequestDto negativeOfferRequest = PurchaseOrderRequestDto.builder()
                .offerId(-1L)
                .idempotencyKey("idemp-1")
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(negativeOfferRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("offerId"));
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request cuando el idempotencyKey supera los 100 caracteres")
    void createOrderShouldReturn400WhenIdempotencyKeyExceeds100Chars() throws Exception {
        PurchaseOrderRequestDto oversizedKeyRequest = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("k".repeat(101))
                .build();

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(oversizedKeyRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("idempotencyKey"));
    }

    @Test
    @DisplayName("POST /orders - 409 Conflict con type idempotency-key-conflict cuando la clave está en conflicto")
    void createOrderShouldReturn409WhenIdempotencyServiceThrowsConflict() throws Exception {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(1L)
                .idempotencyKey("idemp-reused")
                .build();

        String expectedMessage = "La clave de idempotencia 'idemp-reused' ya fue utilizada para una compra distinta.";
        doThrow(new IdempotencyKeyConflictException("idemp-reused"))
                .when(purchaseOrderService).createOrder(eq(TestOrganizations.ORG_A), eq(COURSE_ID), eq(STUDENT_ID), any());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/idempotency-key-conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    // ---- GET /orders/stream/{orderId} ----
    // FD1: the header param is removed; identity/roles come from Authentication.

    private static Authentication studentPrincipal(String studentId) {
        return new UsernamePasswordAuthenticationToken(
                studentId, null, List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    private static Authentication privilegedPrincipal(String principalId, String role) {
        return new UsernamePasswordAuthenticationToken(
                principalId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - 200 con un único evento order-status y el stream completo (P7/N2)")
    void streamOrderShouldReturnSingleEventAndComplete() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();

        when(purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("retry:200")))
                .andExpect(content().string(containsString("order-status")))
                .andExpect(content().string(containsString("\"order_id\":\"42\"")));
    }

    // ---- Phase 6 (HD8, US-138 T03 Slice 2): frame content per status ----

    @Test
    @DisplayName("GET /orders/stream/{orderId} - REJECTED_INSUFFICIENT_FUNDS: frame carries reason and message")
    void streamOrderShouldCarryReasonAndMessage_whenRejectedInsufficientFunds() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("REJECTED_INSUFFICIENT_FUNDS")
                .courseId(COURSE_ID)
                .offerId(1L)
                .reason(OrderRejectionReason.INSUFFICIENT_FUNDS.name())
                .message("No tenés monedas suficientes para esta compra.")
                .build();

        when(purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"reason\":\"INSUFFICIENT_FUNDS\"")))
                .andExpect(content().string(containsString("\"message\":\"No ten")));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - EXPIRED: frame carries only the generic message, no reason")
    void streamOrderShouldCarryOnlyMessage_whenExpired() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("EXPIRED")
                .courseId(COURSE_ID)
                .offerId(1L)
                .message("La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.")
                .build();

        when(purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"message\":\"La reserva de monedas expir")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("\"reason\""))));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - HOLD_GRANTED: frame carries neither reason nor message")
    void streamOrderShouldCarryNeitherField_whenHoldGranted() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("HOLD_GRANTED")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();

        when(purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("\"reason\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("\"message\""))));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - 403 Forbidden cuando la orden pertenece a otro alumno")
    void streamOrderShouldReturn403WhenNotOwner() throws Exception {
        String expectedMessage = "La orden con id '42' no pertenece al alumno solicitante.";
        doThrow(new OrderAccessDeniedException(expectedMessage))
                .when(purchaseOrderService).findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID);

        mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-access-denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - 404 Not Found cuando la orden no existe")
    void streamOrderShouldReturn404WhenOrderNotFound() throws Exception {
        String expectedMessage = "No existe una orden con id '999'.";
        doThrow(new OrderNotFoundException(expectedMessage))
                .when(purchaseOrderService).findOwnedOrder(TestOrganizations.ORG_A, 999L, STUDENT_ID);

        mockMvc.perform(get(STREAM_URL, 999L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/order-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value(expectedMessage))
                .andExpect(jsonPath("$.message").value(expectedMessage));
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - 400 Bad Request con type invalid-path-parameter cuando orderId no es numérico (AD12)")
    void streamOrderShouldReturn400WhenOrderIdIsNotNumeric() throws Exception {
        mockMvc.perform(get(STREAM_URL, "abc").principal(studentPrincipal(STUDENT_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-path-parameter"));
    }

    // ---- Phase 6 (item 1 / FD1+FD2): privileged-role bypass on the stream ----

    @Test
    @DisplayName("GET /orders/stream/{orderId} - un principal ROLE_ADMIN llama a findOrder (sin ownership check)")
    void streamOrderShouldCallFindOrder_whenPrincipalIsAdmin() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();
        when(purchaseOrderService.findOrder(TestOrganizations.ORG_A, 42L)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(privilegedPrincipal("admin-1", "ADMIN")))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("order-status")));

        org.mockito.Mockito.verify(purchaseOrderService).findOrder(TestOrganizations.ORG_A, 42L);
        org.mockito.Mockito.verify(purchaseOrderService, org.mockito.Mockito.never()).findOwnedOrder(any(), any(), any());
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - un principal ROLE_GESTOR llama a findOrder (sin ownership check)")
    void streamOrderShouldCallFindOrder_whenPrincipalIsGestor() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();
        when(purchaseOrderService.findOrder(TestOrganizations.ORG_A, 42L)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(privilegedPrincipal("gestor-1", "GESTOR")))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(purchaseOrderService).findOrder(TestOrganizations.ORG_A, 42L);
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - un principal ROLE_MS llama a findOrder (sin ownership check)")
    void streamOrderShouldCallFindOrder_whenPrincipalIsMs() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();
        when(purchaseOrderService.findOrder(TestOrganizations.ORG_A, 42L)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(privilegedPrincipal("svc-1", "MS")))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(purchaseOrderService).findOrder(TestOrganizations.ORG_A, 42L);
    }

    @Test
    @DisplayName("GET /orders/stream/{orderId} - un principal ROLE_STUDENT llama a findOwnedOrder (con ownership check)")
    void streamOrderShouldCallFindOwnedOrder_whenPrincipalIsStudent() throws Exception {
        OrderStatusEventDto response = OrderStatusEventDto.builder()
                .orderId("42")
                .status("PROCESSING")
                .courseId(COURSE_ID)
                .offerId(1L)
                .build();
        when(purchaseOrderService.findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID)).thenReturn(response);

        var mvcResult = mockMvc.perform(get(STREAM_URL, 42L).principal(studentPrincipal(STUDENT_ID)))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(purchaseOrderService).findOwnedOrder(TestOrganizations.ORG_A, 42L, STUDENT_ID);
        org.mockito.Mockito.verify(purchaseOrderService, org.mockito.Mockito.never()).findOrder(any(), any());
    }
}
