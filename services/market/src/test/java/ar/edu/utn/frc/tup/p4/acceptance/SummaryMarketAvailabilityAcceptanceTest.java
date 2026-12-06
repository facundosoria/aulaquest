package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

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
 * US-7362 T06, summaries family: the sales summary of a course answers {@code 403 COURSE_MARKET_DISABLED} for a
 * {@code DRAFT}, {@code ARCHIVED} or deactivated (404) cohort before its date and assignment checks, while the
 * multi-course catalog summary leaves those courses out instead (D6); both answer {@code 503} when Cursos is
 * down and keep working for an {@code ACTIVE} cohort.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7362 T06: los resúmenes respetan el estado de la cohorte")
class SummaryMarketAvailabilityAcceptanceTest {

    private static final String ACTIVE_COURSE_ID = "COURSE_T06_SUMMARY";
    private static final String OTHER_ACTIVE_COURSE_ID = "COURSE_T06_SUMMARY_2";
    private static final String PROFESSOR_ID = TestUsers.id("prof-t06-summary");
    private static final String CATALOG_SUMMARY_URL = "/api/market/courses/catalog/summary?courseIds=";
    private static final List<String> DISABLED_COURSE_IDS = List.of(CourseCohortClientStub.DRAFT_COURSE_ID,
            CourseCohortClientStub.ARCHIVED_COURSE_ID, CourseCohortClientStub.DISABLED_COURSE_ID);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    private RestClient client;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Resumen de ventas con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED (profesor y ADMIN)")
    void salesSummary_marketDisabled_returns403(String courseId) {
        assertMarketDisabled(get(salesUrl(courseId), professor()));
        assertMarketDisabled(get(salesUrl(courseId), user(TestUsers.id("usr-admin-t06"), "ADMIN")));
    }

    @Test
    @DisplayName("Con Cursos caído el resumen de ventas responde 503")
    void salesSummary_coursesUnavailable_returns503() {
        assertCoursesUnavailable(get(salesUrl(CourseCohortClientStub.TIMEOUT_COURSE_ID), professor()));
    }

    @Test
    @DisplayName("Con la cohorte ACTIVE el resumen de ventas sigue respondiendo 200")
    void salesSummary_activeCohort_returns200() {
        ResponseEntity<String> response = get(salesUrl(ACTIVE_COURSE_ID), professor());

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(parse(response).path("course_id").asText()).isEqualTo(ACTIVE_COURSE_ID);
    }

    @Test
    @DisplayName("Orden: un profesor no asignado en un curso deshabilitado recibe COURSE_MARKET_DISABLED, "
            + "no professor-not-assigned")
    void salesSummary_unassignedProfessorOnDisabledMarket_getsMarketDisabled() {
        assertMarketDisabled(get(salesUrl(CourseCohortClientStub.DRAFT_COURSE_ID),
                user(CourseCohortClientStub.UNAUTHORIZED_PROFESSOR_ID, "PROFESSOR")));
    }

    @Test
    @DisplayName("Orden: un rango de fechas inválido en un curso deshabilitado da 403 COURSE_MARKET_DISABLED, no 400")
    void salesSummary_invalidRangeOnDisabledMarket_getsMarketDisabled() {
        assertMarketDisabled(get(salesUrl(CourseCohortClientStub.ARCHIVED_COURSE_ID)
                + "?from=2026-12-31&to=2026-01-01", professor()));
    }

    @Test
    @DisplayName("Un usuario sin X-User-Id en el resumen de ventas no está autenticado (401) y no consulta a Cursos")
    void salesSummary_missingUserId_returns401WithoutCallingCourses() {
        ResponseEntity<String> response = get(salesUrl(CourseCohortClientStub.DRAFT_COURSE_ID), headers -> {
            headers.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            headers.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
        });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    @Test
    @DisplayName("Resumen de catálogo: los cursos con el mercado deshabilitado se omiten, sin 403 (D6)")
    void catalogSummary_omitsDisabledCourses() {
        List<String> requested = new ArrayList<>(DISABLED_COURSE_IDS);
        requested.add(1, ACTIVE_COURSE_ID);
        requested.add(OTHER_ACTIVE_COURSE_ID);

        ResponseEntity<String> response = get(CATALOG_SUMMARY_URL + String.join(",", requested), professor());

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(courseIdsOf(response)).containsExactly(ACTIVE_COURSE_ID, OTHER_ACTIVE_COURSE_ID);
    }

    @Test
    @DisplayName("Resumen de catálogo de un ADMIN: también omite los cursos deshabilitados (D5, D6)")
    void catalogSummary_admin_omitsDisabledCourses() {
        List<String> requested = new ArrayList<>(DISABLED_COURSE_IDS);
        requested.add(ACTIVE_COURSE_ID);

        ResponseEntity<String> response = get(CATALOG_SUMMARY_URL + String.join(",", requested),
                user(TestUsers.id("usr-admin-t06"), "ADMIN"));

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(courseIdsOf(response)).containsExactly(ACTIVE_COURSE_ID);
    }

    @Test
    @DisplayName("Resumen de catálogo solo con cursos deshabilitados: 200 con lista vacía")
    void catalogSummary_onlyDisabledCourses_returnsEmptyList() {
        ResponseEntity<String> response = get(CATALOG_SUMMARY_URL + String.join(",", DISABLED_COURSE_IDS),
                professor());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(courseIdsOf(response)).isEmpty();
    }

    @Test
    @DisplayName("Resumen de catálogo con Cursos caído en uno de los cursos (ADMIN): 503 para todo el pedido (D6)")
    void catalogSummary_coursesUnavailableForOneCourse_returns503() {
        String courseIds = String.join(",", ACTIVE_COURSE_ID, CourseCohortClientStub.TIMEOUT_COURSE_ID,
                CourseCohortClientStub.DRAFT_COURSE_ID);

        assertCoursesUnavailable(get(CATALOG_SUMMARY_URL + courseIds, user(TestUsers.id("usr-admin-t06"), "ADMIN")));
    }

    @Test
    @DisplayName("US-7373 T05: resumen de catálogo con Cursos caído en el listado de profesor: 503 para todo el pedido")
    void catalogSummary_coursesUnavailableForProfessor_returns503() {
        assertCoursesUnavailable(get(CATALOG_SUMMARY_URL + ACTIVE_COURSE_ID,
                user(CourseCohortClientStub.TIMEOUT_STUDENT_ID, "PROFESSOR")));
    }

    @Test
    @DisplayName("Resumen de catálogo con X-User-Id vacío (servicio MS): conserva su error y no consulta a Cursos")
    void catalogSummary_blankUserId_keepsItsErrorWithoutCallingCourses() {
        ResponseEntity<String> response = get(CATALOG_SUMMARY_URL + CourseCohortClientStub.DRAFT_COURSE_ID,
                msService("  "));

        assertProblem(response, HttpStatus.FORBIDDEN, "professor-not-assigned");
        verify(courseCohortClient, never()).findMembership(any(), any());
    }

    private static List<String> courseIdsOf(ResponseEntity<String> response) {
        List<String> ids = new ArrayList<>();
        for (JsonNode summary : parse(response)) {
            ids.add(summary.path("course_id").asText());
        }
        return ids;
    }

    private static String salesUrl(String courseId) {
        return "/api/market/courses/" + courseId + "/sales/summary";
    }

    private static Consumer<HttpHeaders> professor() {
        return user(PROFESSOR_ID, "PROFESSOR");
    }

    private ResponseEntity<String> get(String uri, Consumer<HttpHeaders> headers) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET, uri, headers, null);
    }
}
