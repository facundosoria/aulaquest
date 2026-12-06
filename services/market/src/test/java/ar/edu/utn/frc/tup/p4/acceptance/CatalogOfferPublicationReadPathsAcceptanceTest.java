package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CatalogOfferNoticeService;
import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Acceptance tests of the read and purchase paths of Task #9331 (B3b) over
 * real JSON and the in-memory database: the storefront and the purchase read
 * the current cohort cutoff (decision 19) and never show or sell an offer past
 * its own deadline, its stored cutoff, the current cutoff or its final-expiry
 * marker; summaries and notices use stored data only.
 */
@SpringBootTest
@Tag("integration")
@DisplayName("Task #9331 B3b: read and purchase paths on the effective deadline")
class CatalogOfferPublicationReadPathsAcceptanceTest {

    private static final String COURSE_ID = "COURSE_T9331_READ_PATHS";
    private static final String STUDENT_ID = TestUsers.id("usr-student-t9331-reads");
    private static final String ADMIN_ID = TestUsers.id("admin-t9331-reads");
    private static final String CATALOG_URL = "/api/market/courses/" + COURSE_ID + "/catalog";
    private static final String ORDERS_URL = "/api/market/courses/" + COURSE_ID + "/orders";
    private static final String SUMMARY_URL = "/api/market/courses/catalog/summary";
    private static final Instant BASE = Instant.parse("2026-10-01T10:00:00Z");
    private static final LocalDateTime BASE_TIME = LocalDateTime.ofInstant(BASE, ZoneOffset.UTC);
    /** End date 2026-10-01: cutoff 2026-10-02T00:00 Buenos Aires = 03:00 UTC. */
    private static final LocalDate SAME_DAY_END = LocalDate.of(2026, 10, 1);
    private static final LocalDateTime SAME_DAY_CUTOFF = LocalDateTime.of(2026, 10, 2, 3, 0);
    /** End date moved later by Cursos: offers keep their stored cutoff (decision 17). */
    private static final LocalDate EXTENDED_END = LocalDate.of(2026, 10, 10);
    /** Stored cutoff of the stub end date 2099-12-31. */
    private static final LocalDateTime FAR_CUTOFF = LocalDateTime.of(2100, 1, 1, 3, 0);
    private static final long THREE_DAYS = 3L * 24 * 3600;
    private static final int STOCK = 5;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private Clock clock;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private CourseCatalogOfferRepository offers;

    @Autowired
    private OrderRepository orders;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private CatalogOfferNoticeService noticeService;

    private MockMvc mvc;

    private final List<Long> persisted = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        at(BASE_TIME);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        orders.findAll().stream()
                .filter(order -> persisted.contains(order.getOfferId()))
                .forEach(order -> orders.deleteById(order.getId()));
        offers.deleteAllById(persisted);
        // The first storefront read of the course creates its robot skin offers; they are not part of what a test persisted.
        offers.deleteAll(offers.findAll().stream().filter(offer -> offer.getItemType() == ItemType.ROBOT_SKIN).toList());
    }

    @Test
    @DisplayName("Own deadline passed: hidden from the storefront, detail 409 and purchase 409 without effects")
    void ownDeadlineHidesAndRejects() throws Exception {
        long id = activeOffer(3600L, FAR_CUTOFF, BASE_TIME.plusHours(1));
        at(BASE_TIME.plusMinutes(61));

        expectHiddenAndUnsellable(id);
    }

    @Test
    @DisplayName("Stored cutoff passed while Cursos extended the end: hidden and purchase 409 (decision 17)")
    void storedCutoffHidesAndRejects() throws Exception {
        long id = activeOffer(THREE_DAYS, SAME_DAY_CUTOFF, SAME_DAY_CUTOFF);
        endsOn(EXTENDED_END);
        at(SAME_DAY_CUTOFF.plusMinutes(30));

        expectHiddenAndUnsellable(id);
    }

    @Test
    @DisplayName("Current cutoff moved earlier by Cursos (stored cutoff later): hidden and purchase 409")
    void currentCutoffMovedEarlierHidesAndRejects() throws Exception {
        long id = activeOffer(THREE_DAYS, FAR_CUTOFF, BASE_TIME.plusSeconds(THREE_DAYS));
        endsOn(SAME_DAY_END);
        at(SAME_DAY_CUTOFF.plusMinutes(30));

        expectHiddenAndUnsellable(id);
    }

    @Test
    @DisplayName("At or after the current cutoff the storefront shows nothing, even an offer without deadline")
    void storefrontEmptyOnceTheCurrentCutoffIsReached() throws Exception {
        activeOffer(THREE_DAYS, FAR_CUTOFF, BASE_TIME.plusSeconds(THREE_DAYS));
        long legacy = persist(offer(true).publicationExpiresAt(null).build());
        endsOn(SAME_DAY_END);
        at(SAME_DAY_CUTOFF);

        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        expectPurchaseExpired(legacy);
    }

    @Test
    @DisplayName("Final-expiry marker hides the offer even with a future publication_expires_at")
    void finalExpiryMarkerHides() throws Exception {
        long id = persist(offer(true)
                .publicationExpiresAt(BASE_TIME.plusDays(1))
                .publicationExpiredAt(BASE_TIME.minusHours(1))
                .build());

        expectHiddenAndUnsellable(id);
    }

    @Test
    @DisplayName("A paused offer expired by the cutoff stays hidden from students")
    void pausedOfferExpiredByTheCutoffStaysHidden() throws Exception {
        long id = persist(offer(false)
                .publicationRemainingSeconds(3600L)
                .publicationCohortCutoffAt(FAR_CUTOFF)
                .build());
        endsOn(SAME_DAY_END);
        at(SAME_DAY_CUTOFF.plusMinutes(1));

        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")]", hasSize(0)));
        mvc.perform(student(get(CATALOG_URL + "/" + id)))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("Storefront publication_expires_at shows the effective deadline: min with the current cutoff")
    void storefrontShowsTheEffectiveDeadline() throws Exception {
        long id = activeOffer(20L * 3600, FAR_CUTOFF, BASE_TIME.plusHours(20));
        endsOn(SAME_DAY_END);

        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")].publication_expires_at")
                        .value("2026-10-02T03:00:00"));
        mvc.perform(student(get(CATALOG_URL + "/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publication_expires_at", is("2026-10-02T03:00:00")));
    }

    @Test
    @DisplayName("Cursos unavailable for the end date: storefront and purchase fail closed with 503")
    void cursosUnavailableFailsClosed() throws Exception {
        long id = activeOffer(3600L, FAR_CUTOFF, BASE_TIME.plusHours(1));
        when(courseCohortClient.findCohortEndDate(any())).thenThrow(new CourseServiceUnavailableException());

        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type", endsWith("/course-service-unavailable")));
        mvc.perform(student(get(CATALOG_URL + "/" + id)))
                .andExpect(status().isServiceUnavailable());
        expectPurchaseRejected(id, 503);
    }

    @Test
    @DisplayName("Cohort not active for the end date: storefront and purchase answer 403 market disabled")
    void inactiveCohortDisablesTheMarket() throws Exception {
        long id = activeOffer(3600L, FAR_CUTOFF, BASE_TIME.plusHours(1));
        when(courseCohortClient.findCohortEndDate(any())).thenReturn(Optional.empty());

        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(CourseMarketDisabledException.CODE));
        mvc.perform(student(get(CATALOG_URL + "/" + id)))
                .andExpect(status().isForbidden());
        expectPurchaseRejected(id, 403);
    }

    @Test
    @DisplayName("Summary counts a marked offer as inactive without calling Cursos for the end date")
    void summaryRespectsTheMarkerWithoutCursos() throws Exception {
        persist(offer(true).publicationExpiresAt(BASE_TIME.plusDays(1))
                .publicationExpiredAt(BASE_TIME.minusHours(1)).build());
        persist(offer(true).publicationExpiresAt(BASE_TIME.plusDays(1)).build());
        clearInvocations(courseCohortClient);

        mvc.perform(get(SUMMARY_URL).param("courseIds", COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].active_offers", is(1)))
                .andExpect(jsonPath("$[0].inactive_offers", is(1)));
        verify(courseCohortClient, never()).findCohortEndDate(any());
    }

    @Test
    @DisplayName("No availability notice for a marked offer, and no Cursos end date call")
    void noticeRespectsTheMarkerWithoutCursos() {
        long id = persist(offer(true).publicationExpiresAt(BASE_TIME.plusDays(1))
                .publicationExpiredAt(BASE_TIME.minusHours(1)).build());
        CourseCatalogOfferEntity marked = offers.findById(id).orElseThrow();
        long before = outbox.count();
        clearInvocations(courseCohortClient);

        noticeService.noticeReactivated(marked, false, Set.of(UserRole.PROFESSOR));
        noticeService.noticePublished(marked, Set.of(UserRole.PROFESSOR));

        assertThat(outbox.count()).isEqualTo(before);
        verify(courseCohortClient, never()).findCohortEndDate(any());
    }

    private void expectHiddenAndUnsellable(long id) throws Exception {
        mvc.perform(student(get(CATALOG_URL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")]", hasSize(0)));
        mvc.perform(student(get(CATALOG_URL + "/" + id)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type", endsWith("/catalog-offer-expired")));
        expectPurchaseExpired(id);
    }

    private void expectPurchaseExpired(long id) throws Exception {
        expectPurchaseRejected(id, 409)
                .andExpect(jsonPath("$.type", endsWith("/catalog-offer-expired")));
    }

    private ResultActions expectPurchaseRejected(long id, int status) throws Exception {
        long outboxBefore = outbox.count();
        String key = "t9331-reads-" + UUID.randomUUID();
        ResultActions result = mvc.perform(student(post(ORDERS_URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":" + id + ",\"idempotency_key\":\"" + key + "\"}"))
                .andExpect(status().is(status));
        assertThat(OrderLookups.byIdempotencyKey(orders, key)).as("no order").isEmpty();
        assertThat(offers.findById(id).orElseThrow().getAvailableStock()).as("stock unchanged").isEqualTo(STOCK);
        assertThat(outbox.count()).as("no outbox row").isEqualTo(outboxBefore);
        return result;
    }

    private long activeOffer(long remainingSeconds, LocalDateTime storedCutoff, LocalDateTime expiresAt) {
        return persist(offer(true)
                .publicationActivatedAt(BASE_TIME)
                .publicationRemainingSeconds(remainingSeconds)
                .publicationCohortCutoffAt(storedCutoff)
                .publicationExpiresAt(expiresAt)
                .build());
    }

    private CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder offer(boolean active) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-t9331-" + UUID.randomUUID().toString().substring(0, 8))
                .itemType(ItemType.SHIELD)
                .customName("Escudo B3b")
                .coinPrice(100)
                .totalStock(STOCK)
                .availableStock(STOCK)
                .active(active)
                .deleted(false)
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(BASE_TIME)
                .updatedAt(BASE_TIME);
    }

    private long persist(CourseCatalogOfferEntity entity) {
        long id = offers.save(entity).getId();
        persisted.add(id);
        return id;
    }

    private void at(LocalDateTime time) {
        when(clock.instant()).thenReturn(time.toInstant(ZoneOffset.UTC));
    }

    private void endsOn(LocalDate endDate) {
        when(courseCohortClient.findCohortEndDate(any())).thenReturn(Optional.of(endDate));
    }

    private static MockHttpServletRequestBuilder student(MockHttpServletRequestBuilder builder) {
        return builder.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
