package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Buying an AI credits offer whose pool LLM reports as exhausted: the purchase
 * answers and the order ends rejected, never left in {@code CREATED}.
 */
@SpringBootTest(properties = "market.ai-credits.enabled=true")
@Tag("integration")
@DisplayName("Compra de créditos de IA con el cupo agotado")
class AiCreditsSoldOutPurchaseAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = TestUsers.id("usr-student-001");
    private static final String ORDERS_URL = "/api/market/courses/{courseId}/orders";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private LlmCreditMarketClient llmClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

    private final ObjectMapper objectMapper = RestWire.requestMapper();

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("LLM rechaza la reserva por cupo insuficiente: la orden queda rechazada")
    void soldOutPoolRejectsTheOrder() throws Exception {
        UUID pool = UUID.randomUUID();
        CourseCatalogOfferEntity offer = persistAiCreditsOffer(pool);
        when(llmClient.reserve(any(), any())).thenAnswer(call -> {
            UUID llmOrderId = call.getArgument(0);
            return new LlmOrderDto("b8-candidate-1", llmOrderId, null, pool, TestOrganizations.ORG_A,
                    COURSE_ID, UUID.fromString(STUDENT_ID), 10, "REJECTED", null, null, 1L, null);
        });

        PurchaseOrderRequestDto request = new PurchaseOrderRequestDto();
        request.setOfferId(offer.getId());
        request.setIdempotencyKey(UUID.randomUUID().toString());

        mockMvc.perform(post(ORDERS_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().is2xxSuccessful());

        List<OrderEntity> orders = orderRepository.findAll().stream()
                .filter(order -> offer.getId().equals(order.getOfferId()))
                .toList();
        // H2 builds the schema from the entities (Flyway is disabled in tests), so the orders_rejection_reason_check
        // regression is covered by OrderEnumChecksMigrationPostgresTest, not here.
        assertThat(orders).singleElement().satisfies(order -> {
            assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(order.getRejectionReason()).isEqualTo(OrderRejectionReason.AI_CREDITS_UNAVAILABLE);
        });
    }

    private CourseCatalogOfferEntity persistAiCreditsOffer(UUID pool) {
        LocalDateTime now = LocalDateTime.now();
        return offerRepository.saveAndFlush(CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-ai-credits")
                .itemType(ItemType.AI_CREDITS)
                .customName("Créditos agotados")
                .coinPrice(10)
                .active(true)
                .deleted(false)
                .creditsQuantity(10)
                .capacityPoolId(pool)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }
}
