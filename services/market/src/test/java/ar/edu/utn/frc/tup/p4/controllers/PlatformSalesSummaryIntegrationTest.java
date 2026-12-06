package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the platform sales summary (issue #272) through the real Spring
 * Security filter chain, the real services and the database, and checks the
 * acceptance criterion against the real course summary: the platform total
 * grows by exactly the sum of the course totals. The context and its database
 * are shared with other tests, so the check compares the platform summary
 * before and after seeding two courses of its own.
 */
@SpringBootTest
@DisplayName("Resumen de ventas de la plataforma (#272): roles y suma de los cursos")
class PlatformSalesSummaryIntegrationTest {

    private static final String URL = "/api/market/sales/summary";
    private static final String COURSE_A = "COURSE_PLATFORM_SALES_A";
    private static final String COURSE_B = "COURSE_PLATFORM_SALES_B";
    private static final String ADMIN_ID = "60000000-0000-4000-8000-000000000001";
    private static final String GESTOR_ID = "60000000-0000-4000-8000-000000000002";
    private static final String OTHER_ID = "60000000-0000-4000-8000-000000000003";
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 10, 12, 0);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    private final List<Long> seeded = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @AfterEach
    void removeSeededOrders() {
        orderRepository.deleteAllById(seeded);
        seeded.clear();
    }

    private void seed(String course, long offerId, OrderStatus status, OrderCancellationReason reason, String price) {
        seed(TestOrganizations.ORG_A, course, offerId, status, reason, price);
    }

    private void seed(UUID organizationId, String course, long offerId, OrderStatus status,
            OrderCancellationReason reason, String price) {
        OrderEntity order = OrderEntity.builder()
                .organizationId(organizationId)
                .courseId(course)
                .studentId("STUDENT_PLATFORM_" + seeded.size())
                .offerId(offerId)
                .appliedPrice(new BigDecimal(price))
                .status(status)
                .cancellationReason(reason)
                .idempotencyKey("platform-sales-" + UUID.randomUUID())
                .build();
        order.setCreatedAt(CREATED_AT);
        order.setUpdatedAt(CREATED_AT);
        seeded.add(orderRepository.saveAndFlush(order).getId());
    }

    private String getAsAdmin(String url) throws Exception {
        return mockMvc.perform(get(url)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, ADMIN_ID)
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static BigDecimal coins(String json) {
        return new BigDecimal(JsonPath.read(json, "$.total_coins_spent").toString());
    }

    private static long count(String json, String field) {
        return ((Number) JsonPath.read(json, "$." + field)).longValue();
    }

    @Test
    @DisplayName("El total de la plataforma crece exactamente la suma de los resúmenes de los cursos")
    void platformTotalShouldBeTheSumOfTheCourseTotals() throws Exception {
        String before = getAsAdmin(URL);

        seed(COURSE_A, 9_272_001L, OrderStatus.CONFIRMED, null, "10.00");
        seed(COURSE_A, 9_272_001L, OrderStatus.CONFIRMED, null, "10.00");
        seed(COURSE_A, 9_272_002L, OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, "30.00");
        seed(COURSE_A, 9_272_002L, OrderStatus.HOLD_GRANTED, null, "30.00");
        seed(COURSE_B, 9_272_003L, OrderStatus.CONFIRMED, null, "7.50");
        seed(COURSE_B, 9_272_003L, OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED, "7.50");
        seed(TestOrganizations.ORG_B, COURSE_A, 9_272_004L, OrderStatus.CONFIRMED, null, "500.00");

        String after = getAsAdmin(URL);
        String courseA = getAsAdmin("/api/market/courses/" + COURSE_A + "/sales/summary");
        String courseB = getAsAdmin("/api/market/courses/" + COURSE_B + "/sales/summary");

        assertThat(coins(after).subtract(coins(before)))
                .isEqualByComparingTo(coins(courseA).add(coins(courseB)))
                .isEqualByComparingTo("27.50");
        for (String field : List.of("confirmed_orders", "failed_orders")) {
            assertThat(count(after, field) - count(before, field))
                    .as(field)
                    .isEqualTo(count(courseA, field) + count(courseB, field));
        }
        assertThat(count(after, "confirmed_orders") - count(before, "confirmed_orders")).isEqualTo(3L);
        assertThat(count(after, "failed_orders") - count(before, "failed_orders")).isEqualTo(2L);
        assertThat(count(after, "courses_with_sales") - count(before, "courses_with_sales")).isEqualTo(2L);
        assertThat(JsonPath.<String>read(after, "$.status")).isEqualTo("OK");
        assertThat(JsonPath.<String>read(after, "$.generated_at")).endsWith("Z");
    }

    @Test
    @DisplayName("La respuesta va en snake_case y no expone alumnos")
    void responseShouldCarryOnlyAggregates() throws Exception {
        seed(COURSE_A, 9_272_004L, OrderStatus.CONFIRMED, null, "5.00");

        String json = getAsAdmin(URL + "?from=2026-09-01&to=2026-09-30");

        assertThat(json).doesNotContain("student", "STUDENT_PLATFORM_");
        assertThat(JsonPath.<String>read(json, "$.from")).isEqualTo("2026-09-01");
        assertThat(JsonPath.<String>read(json, "$.to")).isEqualTo("2026-09-30");
        assertThat(JsonPath.<List<Object>>read(json, "$.top_offers")).isNotEmpty();
    }

    @Test
    @DisplayName("GESTOR recibe 200")
    void gestorShouldBeAllowed() throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, GESTOR_ID)
                        .header(IdentityHeaders.USER_ROLES, "GESTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed_orders").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "STUDENT", "PROFESSOR,NOT_ADMIN"})
    @DisplayName("Otro rol recibe 403 sin datos")
    void otherRolesShouldBeForbidden(String roles) throws Exception {
        mockMvc.perform(get(URL)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, OTHER_ID)
                        .header(IdentityHeaders.USER_ROLES, roles))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.confirmed_orders").doesNotExist());
    }

    @Test
    @DisplayName("'from' posterior a 'to' recibe 400")
    void invertedPeriodShouldBeBadRequest() throws Exception {
        mockMvc.perform(get(URL + "?from=2026-10-02&to=2026-10-01")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ID, ADMIN_ID)
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Sin identidad del Gateway recibe 401")
    void anonymousShouldBeUnauthorized() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }
}
