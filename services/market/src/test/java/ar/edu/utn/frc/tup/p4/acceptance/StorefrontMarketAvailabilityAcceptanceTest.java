package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertCoursesUnavailable;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertMarketDisabled;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.msService;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * US-7362 T06, storefront family: the course listing, the course offer detail and the legacy {@code /offers/{id}}
 * detail answer {@code 403 COURSE_MARKET_DISABLED} for a {@code DRAFT}, {@code ARCHIVED} or deactivated (404)
 * cohort, {@code 503} when Cursos is down, and keep working for an {@code ACTIVE} cohort. The market check runs
 * before the enrollment check, and a blank {@code X-User-Id} keeps its own error without asking Cursos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7362 T06: la tienda solo se ve con la cohorte ACTIVE")
class StorefrontMarketAvailabilityAcceptanceTest {

    private static final String ACTIVE_COURSE_ID = "COURSE_T06_STOREFRONT";
    private static final String STUDENT_ID = TestUsers.id("usr-student-t06");

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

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
    @DisplayName("Listado de la tienda con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED")
    void listing_marketDisabled_returns403(String courseId) {
        persistOffer(courseId);

        assertMarketDisabled(get("/api/market/courses/" + courseId + "/catalog", student()));
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Detalle por curso con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED")
    void courseDetail_marketDisabled_returns403(String courseId) {
        Long offerId = persistOffer(courseId);

        assertMarketDisabled(get("/api/market/courses/" + courseId + "/catalog/" + offerId, student()));
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Detalle legacy /offers/{id} con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED (D7)")
    void legacyDetail_marketDisabled_returns403(String courseId) {
        Long offerId = persistOffer(courseId);

        assertMarketDisabled(get("/api/market/offers/" + offerId, student()));
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Un ADMIN, que saltea la matrícula, tampoco ve la tienda deshabilitada (D5)")
    void listing_adminOnDisabledMarket_returns403(String courseId) {
        assertMarketDisabled(get("/api/market/courses/" + courseId + "/catalog", user(TestUsers.id("usr-admin-t06"), "ADMIN")));
    }

    @Test
    @DisplayName("Con Cursos caído el listado, el detalle y el detalle legacy responden 503")
    void storefront_coursesUnavailable_returns503() {
        String courseId = CourseCohortClientStub.TIMEOUT_COURSE_ID;
        Long offerId = persistOffer(courseId);

        assertCoursesUnavailable(get("/api/market/courses/" + courseId + "/catalog", student()));
        assertCoursesUnavailable(get("/api/market/courses/" + courseId + "/catalog/" + offerId, student()));
        assertCoursesUnavailable(get("/api/market/offers/" + offerId, student()));
    }

    @Test
    @DisplayName("Con la cohorte ACTIVE el listado, el detalle y el detalle legacy siguen respondiendo 200")
    void storefront_activeCohort_returns200() {
        Long offerId = persistOffer(ACTIVE_COURSE_ID);

        ResponseEntity<String> listing = get("/api/market/courses/" + ACTIVE_COURSE_ID + "/catalog", student());
        assertThat(listing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(listing).findValuesAsText("id")).contains(offerId.toString());

        ResponseEntity<String> detail = get("/api/market/courses/" + ACTIVE_COURSE_ID + "/catalog/" + offerId,
                student());
        assertThat(detail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(detail).path("id").asLong()).isEqualTo(offerId);

        ResponseEntity<String> legacy = get("/api/market/offers/" + offerId, student());
        assertThat(legacy.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(legacy).path("course_id").asText()).isEqualTo(ACTIVE_COURSE_ID);
    }

    @Test
    @DisplayName("Orden: un alumno no matriculado en un curso deshabilitado recibe COURSE_MARKET_DISABLED, "
            + "no student-not-enrolled")
    void unenrolledStudentOnDisabledMarket_getsMarketDisabled() {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        Consumer<HttpHeaders> unenrolled = user(CourseCohortClientStub.UNENROLLED_STUDENT_ID, "STUDENT");

        assertMarketDisabled(get("/api/market/courses/" + courseId + "/catalog", unenrolled));
        assertMarketDisabled(get("/api/market/courses/" + courseId + "/catalog/" + offerId, unenrolled));
        assertMarketDisabled(get("/api/market/offers/" + offerId, unenrolled));
    }

    @Test
    @DisplayName("Orden: una oferta inexistente en un curso deshabilitado da 403 COURSE_MARKET_DISABLED, no 404")
    void missingOfferOnDisabledMarket_getsMarketDisabled() {
        assertMarketDisabled(get("/api/market/courses/" + CourseCohortClientStub.ARCHIVED_COURSE_ID
                + "/catalog/" + Long.MAX_VALUE, student()));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/catalog", "/catalog/{offerId}", "/offers/{offerId}"})
    @DisplayName("Un X-User-Id vacío conserva su error (student-not-enrolled) y no consulta a Cursos")
    void blankUserId_keepsItsErrorWithoutCallingCourses(String route) {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        String path = route.startsWith("/offers")
                ? "/api/market" + route.replace("{offerId}", offerId.toString())
                : "/api/market/courses/" + courseId + route.replace("{offerId}", offerId.toString());

        assertProblem(get(path, msService("  ")), HttpStatus.FORBIDDEN, "student-not-enrolled");
        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    private Consumer<HttpHeaders> student() {
        return user(STUDENT_ID, "STUDENT");
    }

    private ResponseEntity<String> get(String uri, Consumer<HttpHeaders> headers) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET, uri, headers, null);
    }

    private Long persistOffer(String courseId) {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06 tienda")
                .coinPrice(150)
                .totalStock(5)
                .availableStock(5)
                .active(true)
                .deleted(false)
                .charges(2)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build()).getId();
        persistedOfferIds.add(id);
        return id;
    }
}
