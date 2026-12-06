package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.IsolationHttp;
import ar.edu.utn.frc.tup.p4.support.OrganizationPermissionTestConfig;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With valid permissions in both directions, A &lt;-&gt; B isolation of orders: an order of organization A cannot be listed,
 * read, cancelled, streamed or counted by organization B, and it answers the
 * very same 404 as an order that does not exist. Not even a user id that
 * happens to be the same opens it.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Orders: organization isolation")
class OrderOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_ORDERS";
    private static final String STUDENT = TestUsers.id("student-iso-1");
    private static final String ORDERS_URL = "/api/market/orders";
    private static final String SALES_URL = "/api/market/courses/" + COURSE + "/sales/summary";
    private static final String SALES_HISTORY_URL = "/api/market/courses/" + COURSE + "/sales/history";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private OrderRepository orders;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    OrderOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    @Autowired
    private OutboxEventRepository outbox;

    private MockMvc mvc;

    private OrderEntity ownedOrder;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ownedOrder = save(OrderStatus.CREATED);
    }

    @AfterEach
    void cleanUp() {
        orders.findAll().stream().filter(order -> COURSE.equals(order.getCourseId())).forEach(orders::delete);
    }

    @Test
    @DisplayName("a student lists only the orders of the caller's organization")
    void listIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(ORDERS_URL).param("courseId", COURSE), ownerOrganization, STUDENT,
                "STUDENT")).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(ORDERS_URL).param("courseId", COURSE), otherOrganization, STUDENT,
                "STUDENT")).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(IsolationHttp.as(get(ORDERS_URL).param("courseId", COURSE)
                        .param("order_ref", ownedOrder.getOrderRef().toString()), otherOrganization, STUDENT,
                "STUDENT")).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    @DisplayName("the detail by id of a foreign order is the 404 of a missing one")
    void detailByIdIsNotFound() throws Exception {
        mvc.perform(IsolationHttp.as(get(ORDERS_URL + "/" + ownedOrder.getId()), ownerOrganization, STUDENT,
                "STUDENT")).andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(ORDERS_URL + "/" + ownedOrder.getId()),
                otherOrganization, STUDENT, "STUDENT"), "order-not-found");
    }

    @Test
    @DisplayName("the detail by orderRef of a foreign order is the 404 of a missing one")
    void detailByOrderRefIsNotFound() throws Exception {
        String url = ORDERS_URL + "/" + ownedOrder.getOrderRef();
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, STUDENT, "STUDENT"))
                .andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, STUDENT,
                "STUDENT"), "order-not-found");
    }

    @Test
    @DisplayName("a foreign order cannot be cancelled and keeps its state")
    void cancelIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(ORDERS_URL + "/" + ownedOrder.getId() + "/cancel"),
                        otherOrganization, STUDENT, "STUDENT"), "order-not-found",
                () -> assertThat(orders.findById(ownedOrder.getId()).orElseThrow().getStatus())
                        .isEqualTo(OrderStatus.CREATED));
    }

    @Test
    @DisplayName("a foreign order cannot be streamed, not even by an administrator of another organization")
    void streamIsNotFoundForEveryRole() throws Exception {
        String url = ORDERS_URL + "/stream/" + ownedOrder.getId();
        mvc.perform(IsolationHttp.as(get(url), ownerOrganization, TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk());

        for (String[] caller : new String[][] {{STUDENT, "STUDENT"}, {TestUsers.id("admin-1"), "ADMIN"}, {TestUsers.id("gestor-1"), "GESTOR"}}) {
            mvc.perform(IsolationHttp.as(get(url), otherOrganization, caller[0], caller[1]))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "order-not-found"));
        }
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(url), otherOrganization, STUDENT, "STUDENT"),
                "order-not-found");
    }

    @Test
    @DisplayName("the sales summary counts only the orders of the caller's organization")
    void salesSummaryIsScopedByOrganization() throws Exception {
        save(OrderStatus.CONFIRMED);

        mvc.perform(IsolationHttp.as(get(SALES_URL), ownerOrganization, TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmed_orders").value(1));
        mvc.perform(IsolationHttp.as(get(SALES_URL), otherOrganization, TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.confirmed_orders").value(0))
                .andExpect(jsonPath("$.total_coins_spent").value(0));
    }

    @Test
    @DisplayName("the sales history lists only the orders of the caller's organization")
    void salesHistoryIsScopedByOrganization() throws Exception {
        OrderEntity confirmed = save(OrderStatus.CONFIRMED);

        mvc.perform(IsolationHttp.as(get(SALES_HISTORY_URL), ownerOrganization, TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].order_id").value(confirmed.getId()))
                .andExpect(jsonPath("$.totals.orders").value(1))
                .andExpect(jsonPath("$.facets.students", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(SALES_HISTORY_URL), otherOrganization, TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totals.orders").value(0))
                .andExpect(jsonPath("$.facets.students", hasSize(0)))
                .andExpect(jsonPath("$.facets.items", hasSize(0)));
    }

    @Test
    @DisplayName("without an organization every order route answers the 404 of an unknown route")
    void withoutOrganizationEveryRouteIsRouteNotFound() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get(ORDERS_URL).param("courseId", COURSE), get(ORDERS_URL + "/" + ownedOrder.getId()),
                post(ORDERS_URL + "/" + ownedOrder.getId() + "/cancel"),
                get(ORDERS_URL + "/stream/" + ownedOrder.getId()), get(SALES_URL), get(SALES_HISTORY_URL)}) {
            mvc.perform(IsolationHttp.as(request, null, TestUsers.id("admin-1"), "ADMIN"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        }
        assertThat(orders.findById(ownedOrder.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    private OrderEntity save(OrderStatus status) {
        return orders.saveAndFlush(OrderEntity.builder().organizationId(ownerOrganization).courseId(COURSE)
                .studentId(STUDENT).offerId(1L).itemType(ItemType.SHIELD).appliedPrice(BigDecimal.TEN)
                .status(status).idempotencyKey(UUID.randomUUID().toString()).deleted(false).build());
    }

    /**
     * Sends the foreign request, deletes the order so it truly does not exist, sends it again, and
     * requires both answers to be the same 404.
     */
    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug)
            throws Exception {
        assertForeignAnswersLikeMissing(request, slug, () -> { });
    }

    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug,
                                                 Runnable unchangedCheck) throws Exception {
        long outboxBefore = outbox.count();
        MvcResult foreign = mvc.perform(request.get()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + slug)).andReturn();
        unchangedCheck.run();
        assertThat(outbox.count()).as("foreign request emits nothing").isEqualTo(outboxBefore);

        orders.deleteById(ownedOrder.getId());
        MvcResult missing = mvc.perform(request.get()).andExpect(status().isNotFound()).andReturn();

        assertThat(outbox.count()).as("missing request emits nothing").isEqualTo(outboxBefore);
        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }
}
