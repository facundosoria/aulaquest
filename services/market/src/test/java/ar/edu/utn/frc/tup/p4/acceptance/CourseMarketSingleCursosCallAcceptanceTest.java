package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer.CapturedRequest;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end proof of AC-5 of US-7362 (T06): one HTTP call to Cursos per request. The real application runs with
 * the real {@code GatewayCourseCohortClient} pointed at a fake Cursos, so the market availability check
 * ({@code requireEnabled}) and the role checks of the same request ({@code requireProfessor},
 * {@code requireStudent}) must share a single
 * {@code GET /course-cohorts/{id}/membership}, and a second request must ask again (the memo lives per request).
 *
 * <p>Task #9331 decision 19: management writes also read the cohort end date (approved exception to AC-5). An
 * offer edit or status change makes exactly one membership call and exactly one {@code GET /course-cohorts/{id}}
 * call, each memoized per request. The storefront (list and offer detail) and the purchase do the same; the
 * management list keeps the single call.</p>
 */
@SpringBootTest
@DisplayName("US-7362 T06 (AC-5): una sola llamada a Cursos por request")
class CourseMarketSingleCursosCallAcceptanceTest {

    private static final String COURSE_ID = "COURSE_T06_ONE_CALL";
    private static final String PROFESSOR_ID = TestUsers.id("prof-t06-one-call");
    private static final String STUDENT_ID = TestUsers.id("usr-student-t06-one-call");
    private static final String MANAGE_URL = "/api/market/courses/{courseId}/catalog/manage";
    private static final String JSON = "application/json";
    private static final String DECISION_19 = "Task #9331 decision 19: the storefront and the purchase also read "
            + "the cohort end date (approved exception to AC-5)";

    @RegisterExtension
    static final FakeCursosServer CURSOS = new FakeCursosServer();

    @MockitoBean
    private ServiceTokenProvider tokenProvider;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

    private MockMvc mockMvc;

    private final List<Long> persistedOfferIds = new ArrayList<>();

    private final AtomicInteger membershipCalls = new AtomicInteger();

    private final AtomicInteger cohortDetailCalls = new AtomicInteger();

    private volatile String membershipReply = "{}";

    @DynamicPropertySource
    static void useFakeCursos(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", CURSOS::baseUrl);
    }

    @BeforeEach
    void setUp() {
        when(tokenProvider.token(anyString(), anyCollection(), any(), any())).thenReturn("stub-token");
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    @Test
    @DisplayName("Editar una oferta como profesor hace 1 llamada de membresía y 1 de fecha de fin (Task #9331 "
            + "decision 19: management writes also read the cohort end date (approved exception to AC-5))")
    void editOffer_asProfessor_callsMembershipOnceAndCohortDetailOnce() throws Exception {
        Long offerId = persistOffer();
        replyMembership("ACTIVE", "PROFESSOR");

        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coin_price\":321}"))
                .andExpect(status().isOk());

        assertMembershipAndCohortDetailOnce();
        assertThat(offerRepository.findById(offerId).orElseThrow().getCoinPrice()).isEqualTo(321);
    }

    @Test
    @DisplayName("Cambiar el estado como profesor hace 1 llamada de membresía y 1 de fecha de fin (Task #9331 "
            + "decision 19: management writes also read the cohort end date (approved exception to AC-5))")
    void changeStatus_asProfessor_callsMembershipOnceAndCohortDetailOnce() throws Exception {
        Long offerId = persistOffer();
        replyMembership("ACTIVE", "PROFESSOR");

        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk());

        assertMembershipAndCohortDetailOnce();
    }

    @Test
    @DisplayName("Listar la gestión como profesor (requireEnabled + requireProfessor READ) hace exactamente 1 llamada")
    void manageListing_asProfessor_callsCoursesExactlyOnce() throws Exception {
        persistOffer();
        replyMembership("ACTIVE", "PROFESSOR");

        mockMvc.perform(get(MANAGE_URL, COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR"))
                .andExpect(status().isOk());

        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(1);
    }

    @Test
    @DisplayName("El resumen de vitrinas como ADMIN hace exactamente 1 llamada y ninguna de fecha de fin (Task #9331 "
            + "decision 19: summaries use stored data)")
    void catalogSummary_asAdmin_callsCoursesExactlyOnce() throws Exception {
        persistOffer();
        replyMembership("ACTIVE", "PROFESSOR");

        mockMvc.perform(get("/api/market/courses/catalog/summary").param("courseIds", COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                .andExpect(status().isOk());

        assertThat(cohortDetailCalls.get()).as("cohort detail calls").isZero();
        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(1);
    }

    @Test
    @DisplayName("Ver la tienda como alumno hace 1 llamada de membresía y 1 de fecha de fin (" + DECISION_19 + ")")
    void storefront_asStudent_callsMembershipOnceAndCohortDetailOnce() throws Exception {
        persistOffer();
        replyMembership("ACTIVE", "STUDENT");

        mockMvc.perform(get("/api/market/courses/{courseId}/catalog", COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk());

        assertMembershipAndCohortDetailOnce();
    }

    @Test
    @DisplayName("Ver el detalle de una oferta como alumno hace 1 llamada de membresía y 1 de fecha de fin ("
            + DECISION_19 + ")")
    void offerDetail_asStudent_callsMembershipOnceAndCohortDetailOnce() throws Exception {
        Long offerId = persistOffer();
        replyMembership("ACTIVE", "STUDENT");

        mockMvc.perform(get("/api/market/courses/{courseId}/catalog/{itemId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk());

        assertMembershipAndCohortDetailOnce();
    }

    @Test
    @DisplayName("Comprar como alumno hace 1 llamada de membresía y 1 de fecha de fin (" + DECISION_19 + ")")
    void purchase_asStudent_callsMembershipOnceAndCohortDetailOnce() throws Exception {
        replyMembership("ACTIVE", "STUDENT");
        String key = "t06-one-call-" + UUID.randomUUID();

        mockMvc.perform(post("/api/market/courses/{courseId}/orders", COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer_id\":" + Long.MAX_VALUE + ",\"idempotency_key\":\"" + key + "\"}"))
                .andExpect(status().isNotFound());

        assertMembershipAndCohortDetailOnce();
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isEmpty();
    }

    @Test
    @DisplayName("Una cohorte ARCHIVED real de Cursos da 403 COURSE_MARKET_DISABLED con 1 llamada")
    void archivedCohort_overTheWire_returns403AfterOneCall() throws Exception {
        Long offerId = persistOffer();
        replyMembership("ARCHIVED", "PROFESSOR");

        mockMvc.perform(patch(MANAGE_URL + "/{offerId}", COURSE_ID, offerId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"coin_price\":321}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type", endsWith("/course-market-disabled")))
                .andExpect(jsonPath("$.error").value(CourseMarketDisabledException.CODE));

        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(1);
        assertThat(offerRepository.findById(offerId).orElseThrow().getCoinPrice()).isEqualTo(250);
    }

    @Test
    @DisplayName("Un 404 real de Cursos (cohorte desactivada) da 403 COURSE_MARKET_DISABLED con 1 llamada")
    void deactivatedCohort_overTheWire_returns403AfterOneCall() throws Exception {
        CURSOS.respond(404, JSON, "{\"status\":404,\"message\":\"Cohort not found\"}");

        mockMvc.perform(get("/api/market/courses/{courseId}/catalog", COURSE_ID)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value(CourseMarketDisabledException.CODE));

        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(1);
    }

    @Test
    @DisplayName("El memo es por request: dos requests seguidos repiten membresía y fecha de fin ("
            + DECISION_19 + ")")
    void twoRequests_callCoursesTwice() throws Exception {
        persistOffer();
        replyMembership("ACTIVE", "STUDENT");

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/api/market/courses/{courseId}/catalog", COURSE_ID)
                            .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, STUDENT_ID)
                            .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                            .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                    .andExpect(status().isOk());
        }

        assertThat(membershipCalls.get()).as("membership calls").isEqualTo(2);
        assertThat(cohortDetailCalls.get()).as("cohort detail calls").isEqualTo(2);
        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(4);
    }

    /**
     * Answers the membership path with the given status and role and the cohort detail path with an active cohort
     * ending in 2099, counting each path.
     */
    private void replyMembership(String cohortStatus, String role) {
        membershipReply = "{\"course_cohort_id\":\"" + COURSE_ID + "\",\"cohort_status\":\"" + cohortStatus
                + "\",\"role\":\"" + role + "\",\"can_read\":true,\"can_write\":"
                + "PROFESSOR".equals(role) + "}";
        CURSOS.respondWith(this::routeCursos);
    }

    /**
     * Routes one captured request by its path.
     */
    private String routeCursos(CapturedRequest request) {
        String path = request.path();
        if (path.endsWith("/course-cohorts/" + COURSE_ID + "/membership")) {
            membershipCalls.incrementAndGet();
            return membershipReply;
        }
        if (path.endsWith("/course-cohorts/" + COURSE_ID)) {
            cohortDetailCalls.incrementAndGet();
            return "{\"id\":\"" + COURSE_ID + "\",\"status\":\"ACTIVE\",\"end_date\":\"2099-12-31\"}";
        }
        return "{}";
    }

    /** Task #9331 decision 19: one membership call plus one cohort detail call, two in total. */
    private void assertMembershipAndCohortDetailOnce() {
        assertThat(membershipCalls.get()).as("membership calls").isEqualTo(1);
        assertThat(cohortDetailCalls.get()).as("cohort detail calls").isEqualTo(1);
        assertThat(CURSOS.requestCount()).as("requests that reached Cursos").isEqualTo(2);
    }

    private Long persistOffer() {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06 una llamada")
                .coinPrice(250)
                .totalStock(10)
                .availableStock(10)
                .active(true)
                .deleted(false)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build()).getId();
        persistedOfferIds.add(id);
        return id;
    }
}
