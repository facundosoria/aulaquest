package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With valid permissions in both directions, A &lt;-&gt; B isolation of the catalog: an offer of organization A is invisible to
 * organization B on every route, and a foreign offer answers the very same 404
 * as one that does not exist.
 */
@SpringBootTest(properties = "authz.mode=on")
@Import(OrganizationPermissionTestConfig.class)
@ParameterizedClass(name = "owner={0}, foreign={1}")
@MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
@DisplayName("Offers: organization isolation")
class OfferOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "COURSE_ORG_ISOLATION_OFFERS";
    private static final String CATALOG_URL = "/api/market/courses/" + COURSE + "/catalog";
    private static final String MANAGE_URL = CATALOG_URL + "/manage";
    private static final String ORDERS_URL = "/api/market/courses/" + COURSE + "/orders";
    private static final String SUMMARY_URL = "/api/market/courses/catalog/summary";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String PUBLISH_BODY = "{\"template_id\":\"tpl-shield-base\",\"item_type\":\"SHIELD\","
            + "\"custom_name\":\"Escudo B\",\"coin_price\":250,\"total_stock\":10,"
            + "\"configuration\":{\"charges\":2,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}}";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private BankHoldClient bank;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CourseCatalogOfferRepository offers;

    @Autowired
    private OrderRepository orders;

    private final UUID ownerOrganization;
    private final UUID otherOrganization;

    OfferOrganizationIsolationAcceptanceTest(UUID ownerOrganization, UUID otherOrganization) {
        this.ownerOrganization = ownerOrganization;
        this.otherOrganization = otherOrganization;
    }

    @Autowired
    private OutboxEventRepository outbox;

    private MockMvc mvc;

    private Long ownedOfferId;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ownedOfferId = offers.saveAndFlush(CourseCatalogOfferEntity.builder()
                .organizationId(ownerOrganization).courseId(COURSE).templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).customName("Escudo A").coinPrice(100).totalStock(5).availableStock(5)
                .unitsSold(0).active(true).deleted(false).charges(1).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        orders.findAll().stream().filter(order -> COURSE.equals(order.getCourseId())).forEach(orders::delete);
        offers.findAll().stream().filter(offer -> COURSE.equals(offer.getCourseId())).forEach(offers::delete);
    }

    @Test
    @DisplayName("the storefront lists only the offers of the caller's organization")
    void storefrontListIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(CATALOG_URL).param("itemType", "SHIELD"), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(CATALOG_URL).param("itemType", "SHIELD"), otherOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("the management list shows only the offers of the caller's organization")
    void managementListIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(MANAGE_URL), ownerOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(IsolationHttp.as(get(MANAGE_URL), otherOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("the summary counts only the offers of the caller's organization")
    void summaryIsScopedByOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(get(SUMMARY_URL).param("courseIds", COURSE), ownerOrganization,
                        TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].active_offers").value(1));
        mvc.perform(IsolationHttp.as(get(SUMMARY_URL).param("courseIds", COURSE), otherOrganization,
                        TestUsers.id("admin-1"), "ADMIN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].active_offers").value(0));
    }

    @Test
    @DisplayName("the detail of a foreign offer in its course is the 404 of a missing one")
    void courseDetailOfForeignOfferIsNotFound() throws Exception {
        mvc.perform(IsolationHttp.as(get(CATALOG_URL + "/" + ownedOfferId), ownerOrganization, TestUsers.id("student-1"),
                "STUDENT")).andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(CATALOG_URL + "/" + ownedOfferId),
                otherOrganization, TestUsers.id("student-1"), "STUDENT"), "item-not-found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/market/offers/", "/api/v1/market/offers/"})
    @DisplayName("the detail of a foreign offer by id is the 404 of a missing one, on both routes")
    void detailByIdOfForeignOfferIsNotFound(String base) throws Exception {
        mvc.perform(IsolationHttp.as(get(base + ownedOfferId), ownerOrganization, TestUsers.id("student-1"), "STUDENT"))
                .andExpect(status().isOk());

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(get(base + ownedOfferId), otherOrganization,
                TestUsers.id("student-1"), "STUDENT"), "item-not-found");
    }

    @Test
    @DisplayName("a professor of another organization cannot edit a foreign offer")
    void editOfForeignOfferIsNotFound() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(patch(MANAGE_URL + "/" + ownedOfferId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"coin_price\":1}"),
                otherOrganization, TestUsers.id("201"), "PROFESSOR"), "catalog-offer-not-found", () -> assertThat(
                        offers.findById(ownedOfferId).orElseThrow().getCoinPrice()).isEqualTo(100));
    }

    @Test
    @DisplayName("an administrator of another organization cannot pause a foreign offer through the edit route")
    void pauseOfForeignOfferIsNotFoundAndChangesNothing() throws Exception {
        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(patch(MANAGE_URL + "/" + ownedOfferId)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"),
                otherOrganization, TestUsers.id("admin-1"), "ADMIN"), "catalog-offer-not-found", () -> assertThat(
                        offers.findById(ownedOfferId).orElseThrow().getActive()).isTrue());
    }

    @Test
    @DisplayName("a student of another organization cannot buy a foreign offer and no order is created")
    void purchaseOfForeignOfferIsNotFoundAndCreatesNoOrder() throws Exception {
        long before = orders.count();

        assertForeignAnswersLikeMissing(() -> IsolationHttp.as(post(ORDERS_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":" + ownedOfferId + ",\"idempotency_key\":\"" + UUID.randomUUID() + "\"}"),
                otherOrganization, TestUsers.id("student-1"), "STUDENT"), "catalog-offer-not-found");

        assertThat(orders.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("the same student and idempotency key create independent purchases in each organization")
    void purchasesAndRetriesAreScopedByOrganization() throws Exception {
        Long otherOffer = offers.saveAndFlush(CourseCatalogOfferEntity.builder()
                .organizationId(otherOrganization).courseId(COURSE).templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).customName("Other shield").coinPrice(100).totalStock(5).availableStock(5)
                .unitsSold(0).active(true).deleted(false).charges(1).build()).getId();
        String key = UUID.randomUUID().toString();
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(IsolationHttp.as(post(ORDERS_URL).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"offer_id\":" + ownedOfferId + ",\"idempotency_key\":\"" + key + "\"}"),
                    ownerOrganization, TestUsers.id("student-1"), "STUDENT")).andExpect(status().isAccepted());
            mvc.perform(IsolationHttp.as(post(ORDERS_URL).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"offer_id\":" + otherOffer + ",\"idempotency_key\":\"" + key + "\"}"),
                    otherOrganization, TestUsers.id("student-1"), "STUDENT")).andExpect(status().isAccepted());
        }

        assertThat(orders.findAll().stream().filter(order -> key.equals(order.getIdempotencyKey()))
                .map(OrderEntity::getOrganizationId)).containsExactlyInAnyOrder(ownerOrganization, otherOrganization);
        assertThat(offers.findById(ownedOfferId).orElseThrow().getAvailableStock()).isEqualTo(4);
        assertThat(offers.findById(otherOffer).orElseThrow().getAvailableStock()).isEqualTo(4);
        verify(bank, times(1)).requestHold(argThat(routing -> ownerOrganization.equals(routing.organizationId())), any());
        verify(bank, times(1)).requestHold(argThat(routing -> otherOrganization.equals(routing.organizationId())), any());
    }

    @Test
    @DisplayName("an offer is published in the organization of the publisher and only that one sees it")
    void publishedOfferBelongsToThePublisherOrganization() throws Exception {
        mvc.perform(IsolationHttp.as(post(MANAGE_URL).contentType(MediaType.APPLICATION_JSON).content(PUBLISH_BODY),
                        otherOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(status().isCreated());

        assertThat(offers.findAll().stream().filter(offer -> "Escudo B".equals(offer.getCustomName()))
                .map(CourseCatalogOfferEntity::getOrganizationId)).containsExactly(otherOrganization);
        mvc.perform(IsolationHttp.as(get(MANAGE_URL), ownerOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].name").value("Escudo A"));
        mvc.perform(IsolationHttp.as(get(MANAGE_URL), otherOrganization, TestUsers.id("201"), "PROFESSOR"))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].name").value("Escudo B"));
    }

    @Test
    @DisplayName("without an organization every catalog route answers the 404 of an unknown route")
    void withoutOrganizationEveryRouteIsRouteNotFound() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get(CATALOG_URL), get(CATALOG_URL + "/" + ownedOfferId), get("/api/market/offers/" + ownedOfferId),
                get("/api/v1/market/offers/" + ownedOfferId), get(MANAGE_URL), get(SUMMARY_URL).param("courseIds", COURSE),
                patch(MANAGE_URL + "/" + ownedOfferId).contentType(MediaType.APPLICATION_JSON).content("{}"),
                patch(MANAGE_URL + "/" + ownedOfferId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"),
                post(MANAGE_URL).contentType(MediaType.APPLICATION_JSON).content(PUBLISH_BODY),
                post(ORDERS_URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":" + ownedOfferId + ",\"idempotency_key\":\"k\"}")}) {
            mvc.perform(IsolationHttp.as(request, null, TestUsers.id("admin-1"), "ADMIN"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(ERRORS + "route-not-found"));
        }
        assertThat(offers.findById(ownedOfferId).orElseThrow().getActive()).isTrue();
    }

    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug)
            throws Exception {
        assertForeignAnswersLikeMissing(request, slug, () -> { });
    }

    /**
     * Sends the foreign request, deletes the offer so it truly does not exist, sends it again, and
     * requires both answers to be the same 404.
     */
    private void assertForeignAnswersLikeMissing(Supplier<MockHttpServletRequestBuilder> request, String slug,
                                                 Runnable unchangedCheck) throws Exception {
        long outboxBefore = outbox.count();
        MvcResult foreign = mvc.perform(request.get()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(ERRORS + slug)).andReturn();
        unchangedCheck.run();
        assertThat(outbox.count()).as("foreign request emits nothing").isEqualTo(outboxBefore);

        offers.deleteById(ownedOfferId);
        MvcResult missing = mvc.perform(request.get()).andExpect(status().isNotFound()).andReturn();

        assertThat(outbox.count()).as("missing request emits nothing").isEqualTo(outboxBefore);
        assertThat(IsolationHttp.comparable(foreign.getResponse().getContentAsString(StandardCharsets.UTF_8)))
                .isEqualTo(IsolationHttp.comparable(missing.getResponse().getContentAsString(StandardCharsets.UTF_8)));
    }
}
