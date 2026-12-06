package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertCoursesUnavailable;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertMarketDisabled;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.outboxEventsSince;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * US-7362 T06, catalog management family: listing, publishing, editing and changing the status of an offer (by
 * course) answer {@code 403 COURSE_MARKET_DISABLED} for a
 * {@code DRAFT}, {@code ARCHIVED} or deactivated (404) cohort and change nothing (no offer, no edit, no outbox
 * event), answer {@code 503} when Cursos is down, and keep working for an {@code ACTIVE} cohort. The market check
 * runs before the assignment and write-access checks, and a blank {@code X-User-Id} keeps its own error without
 * asking Cursos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7362 T06: la gestión del catálogo solo opera con la cohorte ACTIVE")
class CatalogManageMarketAvailabilityAcceptanceTest {

    private static final String ACTIVE_COURSE_ID = "COURSE_T06_MANAGE";
    private static final String PROFESSOR_ID = TestUsers.id("prof-t06-manage");
    private static final String ADMIN_ID = TestUsers.id("usr-admin-t06");
    private static final int ORIGINAL_PRICE = 250;
    private static final int NEW_PRICE = 400;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private RestClient client;

    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Listado de gestión con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED")
    void listing_marketDisabled_returns403(String courseId) {
        persistOffer(courseId);

        assertMarketDisabled(send(HttpMethod.GET, manageUrl(courseId), professor(), null));
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Alta con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED, sin oferta ni outbox")
    void publish_marketDisabled_returns403AndCreatesNothing(String courseId) {
        int offersBefore = offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, courseId).size();
        Instant start = Instant.now();

        assertMarketDisabled(send(HttpMethod.POST, manageUrl(courseId), professor(), publishBody()));

        assertThat(offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, courseId)).as("offers of %s", courseId)
                .hasSize(offersBefore);
        assertThat(outboxEventsSince(outboxEventRepository, start, courseId)).as("outbox events").isZero();
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Edición con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED y la oferta queda intacta")
    void edit_marketDisabled_returns403AndLeavesOfferUnchanged(String courseId) {
        Long offerId = persistOffer(courseId);
        Instant start = Instant.now();

        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, professor(),
                Map.of("coin_price", NEW_PRICE, "active", false)));

        assertUnchanged(offerId, courseId, start);
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Cambio de estado por curso con el mercado deshabilitado: 403 y la oferta queda intacta")
    void courseStatus_marketDisabled_returns403AndLeavesOfferUnchanged(String courseId) {
        Long offerId = persistOffer(courseId);
        Instant start = Instant.now();

        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId,
                professor(), Map.of("active", false)));

        assertUnchanged(offerId, courseId, start);
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Cambio de estado por curso (ADMIN) con el mercado deshabilitado: 403 (D5, D7)")
    void adminCourseStatus_marketDisabled_returns403AndLeavesOfferUnchanged(String courseId) {
        Long offerId = persistOffer(courseId);
        Instant start = Instant.now();

        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, admin(),
                Map.of("active", false)));

        assertUnchanged(offerId, courseId, start);
    }

    @Test
    @DisplayName("Con Cursos caído el listado, el alta, la edición y los cambios de estado responden 503")
    void manage_coursesUnavailable_returns503() {
        String courseId = CourseCohortClientStub.TIMEOUT_COURSE_ID;
        Long offerId = persistOffer(courseId);

        assertCoursesUnavailable(send(HttpMethod.GET, manageUrl(courseId), professor(), null));
        assertCoursesUnavailable(send(HttpMethod.POST, manageUrl(courseId), professor(), publishBody()));
        assertCoursesUnavailable(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, professor(),
                Map.of("coin_price", NEW_PRICE)));
        assertCoursesUnavailable(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId,
                professor(), Map.of("active", false)));
        assertCoursesUnavailable(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, admin(),
                Map.of("active", false)));
        assertThat(offerRepository.findById(offerId).orElseThrow().getCoinPrice()).isEqualTo(ORIGINAL_PRICE);
    }

    @Test
    @DisplayName("Con la cohorte ACTIVE el listado, el alta, la edición y los cambios de estado siguen funcionando")
    void manage_activeCohort_keepsWorking() {
        Long offerId = persistOffer(ACTIVE_COURSE_ID);

        ResponseEntity<String> listing = send(HttpMethod.GET, manageUrl(ACTIVE_COURSE_ID), professor(), null);
        assertThat(listing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(listing).findValuesAsText("id")).contains(offerId.toString());

        ResponseEntity<String> published = send(HttpMethod.POST, manageUrl(ACTIVE_COURSE_ID), professor(),
                publishBody());
        assertThat(published.getStatusCode()).as("body %s", published.getBody()).isEqualTo(HttpStatus.CREATED);
        persistedOfferIds.add(parse(published).path("id").asLong());

        ResponseEntity<String> edited = send(HttpMethod.PATCH, manageUrl(ACTIVE_COURSE_ID) + "/" + offerId,
                professor(), Map.of("coin_price", NEW_PRICE));
        assertThat(edited.getStatusCode()).as("body %s", edited.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(offerRepository.findById(offerId).orElseThrow().getCoinPrice()).isEqualTo(NEW_PRICE);

        ResponseEntity<String> deactivated = send(HttpMethod.PATCH,
                manageUrl(ACTIVE_COURSE_ID) + "/" + offerId, professor(),
                Map.of("active", false));
        assertThat(deactivated.getStatusCode()).as("body %s", deactivated.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(offerRepository.findById(offerId).orElseThrow().getActive()).isFalse();

        ResponseEntity<String> reactivated = send(HttpMethod.PATCH, manageUrl(ACTIVE_COURSE_ID) + "/" + offerId,
                admin(), Map.of("active", true));
        assertThat(reactivated.getStatusCode()).as("body %s", reactivated.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(offerRepository.findById(offerId).orElseThrow().getActive()).isTrue();
    }

    @Test
    @DisplayName("Orden: un profesor no asignado en un curso deshabilitado recibe COURSE_MARKET_DISABLED, "
            + "no professor-not-assigned")
    void unassignedProfessorOnDisabledMarket_getsMarketDisabled() {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        Consumer<HttpHeaders> unassigned = user(CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID, "PROFESSOR");

        assertMarketDisabled(send(HttpMethod.GET, manageUrl(courseId), unassigned, null));
        assertMarketDisabled(send(HttpMethod.POST, manageUrl(courseId), unassigned, publishBody()));
        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, unassigned,
                Map.of("coin_price", NEW_PRICE)));
        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId,
                unassigned, Map.of("active", false)));
    }

    @Test
    @DisplayName("Orden: un profesor de solo lectura en un curso deshabilitado recibe COURSE_MARKET_DISABLED, "
            + "no professor-read-only")
    void readOnlyProfessorOnDisabledMarket_getsMarketDisabled() {
        String courseId = CourseCohortClientStub.ARCHIVED_COURSE_ID;
        Long offerId = persistOffer(courseId);
        Consumer<HttpHeaders> readOnly = user(CourseCohortClientStub.READ_ONLY_PROFESSOR_ID, "PROFESSOR");

        assertMarketDisabled(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, readOnly,
                Map.of("coin_price", NEW_PRICE)));
    }

    @Test
    @DisplayName("Orden: editar una oferta inexistente en un curso deshabilitado da 403 COURSE_MARKET_DISABLED, no 404")
    void missingOfferOnDisabledMarket_getsMarketDisabled() {
        assertMarketDisabled(send(HttpMethod.PATCH,
                manageUrl(CourseCohortClientStub.DISABLED_COURSE_ID) + "/" + Long.MAX_VALUE, professor(),
                Map.of("coin_price", NEW_PRICE)));
    }

    @Test
    @DisplayName("Un usuario sin X-User-Id conserva su error (401 not-authenticated) y no consulta a Cursos")
    void missingUserId_keepsItsErrorWithoutCallingCourses() {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        Consumer<HttpHeaders> withoutUserId = headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            headers.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
        };

        assertProblem(send(HttpMethod.GET, manageUrl(courseId), withoutUserId, null),
                HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertProblem(send(HttpMethod.POST, manageUrl(courseId), withoutUserId, publishBody()),
                HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertProblem(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId, withoutUserId,
                Map.of("coin_price", NEW_PRICE)), HttpStatus.UNAUTHORIZED, "not-authenticated");
        assertProblem(send(HttpMethod.PATCH, manageUrl(courseId) + "/" + offerId,
                withoutUserId, Map.of("active", false)), HttpStatus.UNAUTHORIZED, "not-authenticated");
        verify(courseCohortClient, never()).findMembership(any(), any());
        assertUnchanged(offerId, courseId, Instant.now());
    }

    private void assertUnchanged(Long offerId, String courseId, Instant start) {
        CourseCatalogOfferEntity reloaded = offerRepository.findById(offerId).orElseThrow();
        assertThat(reloaded.getCoinPrice()).as("coin price").isEqualTo(ORIGINAL_PRICE);
        assertThat(reloaded.getActive()).as("active").isTrue();
        assertThat(outboxEventsSince(outboxEventRepository, start, courseId)).as("outbox events").isZero();
    }

    private static String manageUrl(String courseId) {
        return "/api/market/courses/" + courseId + "/catalog/manage";
    }

    private static Consumer<HttpHeaders> professor() {
        return user(PROFESSOR_ID, "PROFESSOR");
    }

    private static Consumer<HttpHeaders> admin() {
        return user(ADMIN_ID, "ADMIN");
    }

    private static Map<String, Object> publishBody() {
        return Map.of(
                "template_id", "tpl-shield-base",
                "item_type", "SHIELD",
                "custom_name", "Escudo T06 gestión",
                "coin_price", 300,
                "total_stock", 5,
                "configuration", Map.of("charges", 2, "applicable_challenges", "ALL", "usable_in_exams", true));
    }

    private ResponseEntity<String> send(HttpMethod method, String uri, Consumer<HttpHeaders> headers, Object body) {
        return MarketAvailabilityHttp.send(client, method, uri, headers, body);
    }

    private Long persistOffer(String courseId) {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06 gestión")
                .coinPrice(ORIGINAL_PRICE)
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
