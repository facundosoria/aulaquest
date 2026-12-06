package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test for AD13: {@code GatewayIdentityFilter} must re-run on the
 * ASYNC re-dispatch triggered by {@code SseEmitter} completion, through the
 * real Spring Security filter chain (unlike standalone {@code MockMvc}
 * controller tests, which never exercise the security filter chain at all
 * and would stay green even if AD13 were reverted).
 */
@SpringBootTest
@DisplayName("AD13: GatewayIdentityFilter se re-ejecuta en el redespacho ASYNC del stream SSE")
class PurchaseOrderStreamSecurityIntegrationTest {

    /** Cursos double: the course of the order is active and its owner enrolled. */
    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    private static final String OWNER_STUDENT_ID = TestUsers.id("usr-student-001");
    private static final String OTHER_STUDENT_ID = TestUsers.id("usr-student-999");
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private Long persistOwnedOrder() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(OWNER_STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idemp-integration-" + UUID.randomUUID())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order).getId();
    }

    @Test
    @DisplayName("El dueño de la orden recibe 200 + evento order-status en el redespacho ASYNC, autenticado por headers de Gateway")
    void ownerShouldReceiveEventOnAsyncRedispatch_authenticatedThroughGatewayHeaders() throws Exception {
        Long orderId = persistOwnedOrder();

        MvcResult asyncResult = mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, OWNER_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("order-status")))
                .andExpect(content().string(containsString("\"order_id\":\"" + orderId + "\"")));
    }

    @Test
    @DisplayName("Un X-User-Id con espacios ya no identifica al dueño: el starter de autorización lo rechaza (403), "
            + "a través del filtro de seguridad real")
    void paddedUserIdHeaderShouldBeRefusedByTheAuthorizationStarter_throughRealSecurityFilterChain() throws Exception {
        Long orderId = persistOwnedOrder();

        // The starter only accepts a bare UUID in X-User-Id (the gateway never pads it), where the controller used to
        // trim the value: a padded id is refused before the controller runs, in every authz.mode.
        mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "  " + OWNER_STUDENT_ID + "  ")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Un alumno que no es dueño de la orden recibe 403, incluso autenticado correctamente por Gateway")
    void nonOwnerShouldReceive403() throws Exception {
        Long orderId = persistOwnedOrder();

        mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, OTHER_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Sin headers de identidad del Gateway, el stream responde 401 Not Authenticated")
    void anonymousRequestShouldReceive401() throws Exception {
        Long orderId = persistOwnedOrder();

        mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId))
                .andExpect(status().isUnauthorized());
    }

    // ---- Phase 6 (item 1 / FD1+FD2): privileged-role bypass, MS included ----

    @Test
    @DisplayName("Un principal MS (X-Service-Id, sin X-User-Id) recibe 200 al seguir cualquier orden")
    void msPrincipalShouldReceive200_withNoUserIdHeader() throws Exception {
        Long orderId = persistOwnedOrder();

        MvcResult asyncResult = mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("order-status")));
    }

    @Test
    @DisplayName("Un ADMIN que no es dueno de la orden recibe 200 (bypass de ownership)")
    void adminPrincipalShouldReceive200_evenWhenNotOwner() throws Exception {
        Long orderId = persistOwnedOrder();

        MvcResult asyncResult = mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("admin-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("order-status")));
    }

    @Test
    @DisplayName("Un GESTOR que no es dueno de la orden recibe 200 (bypass de ownership)")
    void gestorPrincipalShouldReceive200_evenWhenNotOwner() throws Exception {
        Long orderId = persistOwnedOrder();

        MvcResult asyncResult = mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, TestUsers.id("gestor-1"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "GESTOR"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("order-status")));
    }

    @Test
    @DisplayName("Un STUDENT ajeno sigue recibiendo 403 (el bypass no aplica a STUDENT)")
    void foreignStudentShouldStillReceive403() throws Exception {
        Long orderId = persistOwnedOrder();

        mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, OTHER_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
    }
}
