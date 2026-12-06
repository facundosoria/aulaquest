package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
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
 * Integration tests (Phase 7) proving the {@code order-progress-stream}
 * spec's SSE payload content for the two US-138 T05 end states: a
 * successful confirmation ({@code CONFIRMED}, no {@code reason}/{@code
 * message}) and a hold that could not be settled after the item was
 * delivered ({@code CANCELLED}/{@code HOLD_NOT_SETTLED}, new truthful
 * text) versus the legacy provisioning-failure text
 * ({@code CANCELLED}/{@code ITEM_PROVISION_FAILED} or {@code null}).
 * Uses the real Spring Security filter chain, same rationale as
 * {@link PurchaseOrderStreamSecurityIntegrationTest} (AD13).
 */
@SpringBootTest
@DisplayName("US-138 T05: el stream SSE refleja CONFIRMED y los dos motivos de CANCELLED")
class PurchaseOrderStreamStatusIntegrationTest {

    /** Cursos double: the course of the order is active and its owner enrolled. */
    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    private static final String OWNER_STUDENT_ID = TestUsers.id("usr-student-001");
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private Long persistOrder(OrderStatus status, OrderCancellationReason cancellationReason) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(OWNER_STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(status)
                .idempotencyKey("idemp-sse-status-" + UUID.randomUUID())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        Long orderId = orderRepository.save(order).getId();
        if (cancellationReason != null) {
            OrderEntity persisted = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            persisted.cancel(cancellationReason);
            orderRepository.save(persisted);
        }
        return orderId;
    }

    private MvcResult performStream(Long orderId) throws Exception {
        return mockMvc.perform(get("/api/market/orders/stream/{orderId}", orderId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, OWNER_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(request().asyncStarted())
                .andReturn();
    }

    @Test
    @DisplayName("una orden CONFIRMED emite status:CONFIRMED sin reason/message y completa el stream")
    void confirmedOrder_shouldEmitConfirmedStatus_withNoReasonOrMessage() throws Exception {
        Long orderId = persistOrder(OrderStatus.CONFIRMED, null);

        MvcResult asyncResult = performStream(orderId);

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"status\":\"CONFIRMED\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("\"reason\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("\"message\""))));
    }

    @Test
    @DisplayName("CANCELLED con HOLD_NOT_SETTLED emite el mensaje nuevo y verdadero, sin la frase legacy")
    void cancelledHoldNotSettled_shouldEmitNewTruthfulMessage() throws Exception {
        Long orderId = persistOrder(OrderStatus.ITEM_PROVISIONED, null);
        OrderEntity persisted = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        persisted.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        orderRepository.save(persisted);

        MvcResult asyncResult = performStream(orderId);

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"status\":\"CANCELLED\"")))
                .andExpect(content().string(containsString("inventario")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("No se pudo acreditar"))));
    }

    @Test
    @DisplayName("CANCELLED con ITEM_PROVISION_FAILED emite el mensaje legacy, byte-identico")
    void cancelledItemProvisionFailed_shouldEmitLegacyMessage() throws Exception {
        Long orderId = persistOrder(OrderStatus.ITEM_PROVISIONED, null);
        OrderEntity persisted = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        persisted.cancel(OrderCancellationReason.ITEM_PROVISION_FAILED);
        orderRepository.save(persisted);

        MvcResult asyncResult = performStream(orderId);

        mockMvc.perform(asyncDispatch(asyncResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"status\":\"CANCELLED\"")))
                .andExpect(content().string(containsString("se te devolvieron las monedas.")))
                .andExpect(content().string(containsString("No se pudo acreditar el")));
    }
}
