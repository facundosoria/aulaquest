package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end proof that no read endpoint assumes a user identity (US-5214
 * T03, Taiga #5217): a user without {@code X-User-Id} is not authenticated
 * (401), a service principal with {@code MS} that reaches a storefront read
 * without it gets {@code 400 missing-header} instead of being evaluated as a
 * default student, a blank one is denied instead of skipping the enrollment
 * check (PR #93 review), and the OpenAPI description lists the header as
 * required.
 * Runs on a random port with no bean overrides, the same configuration as the
 * other acceptance classes, so they share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-5214: sin X-User-Id ninguna lectura asume un usuario por defecto")
class MissingUserIdAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course cohort the mock enrollment client treats as enrolling every regular student.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * A student the mock enrollment client treats as enrolled.
     */
    private static final String STUDENT_ID = TestUsers.id("usr-student-002");

    /**
     * Random-assigned port of the running test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Repository used to persist the fixture offers.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Ids of every offer persisted by the current test method.
     */
    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    @Test
    @DisplayName("Un usuario sin X-User-Id no está autenticado: 401 y no recibe órdenes")
    void userWithoutUserId_onOrders_returns401() {
        ResponseEntity<String> response = get("/api/market/orders?courseId=" + COURSE_ID + "&page=0&size=10",
                h -> {
                    h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
                    h.set(IdentityHeaders.USER_ROLES, "STUDENT");
                });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).contains("not-authenticated").doesNotContain("\"content\"");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "/api/market/courses/" + COURSE_ID + "/catalog",
        "/api/market/courses/" + COURSE_ID + "/catalog/1",
        "/api/market/courses/" + COURSE_ID + "/catalog/chests",
        "/api/market/courses/" + COURSE_ID + "/catalog/chests/1",
        "/api/market/offers/1",
        "/api/market/courses/catalog/summary?courseIds=" + COURSE_ID
    })
    @DisplayName("Un servicio MS sin X-User-Id en la vitrina o en el resumen de vitrinas recibe 400 missing-header")
    void msServiceWithoutUserId_onStorefront_returns400(String path) {
        ResponseEntity<String> response = get(path, h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
            h.set(IdentityHeaders.SERVICE_ID, "svc-t03-identity");
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            h.set(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ);
        });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("missing-header").contains(IdentityHeaders.USER_ID);
    }

    @ParameterizedTest(name = "{0} con X-User-Id=''{1}''")
    @CsvSource(value = {
        "/api/market/offers/{id}, ''",
        "/api/market/offers/{id}, '  '",
        "/api/market/courses/{courseId}/catalog/{id}, ''",
        "/api/market/courses/{courseId}/catalog/{id}, '  '",
        "/api/market/courses/{courseId}/catalog/chests/{id}, ''",
        "/api/market/courses/{courseId}/catalog/chests/{id}, '  '"
    }, ignoreLeadingAndTrailingWhitespace = false)
    @DisplayName("Un servicio MS con X-User-Id vacía en el detalle recibe 403, sin saltear la matrícula")
    void msServiceWithBlankUserId_onOfferDetail_returns403(String template, String blankUserId) {
        Long offerId = persistActiveOffer();
        String path = template.replace("{courseId}", COURSE_ID).replace("{id}", offerId.toString());

        ResponseEntity<String> response = get(path, h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "service");
            h.set(IdentityHeaders.SERVICE_ID, "svc-t03-identity");
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            h.set(IdentityHeaders.SERVICE_SCOPES, "MS," + MarketServiceScopes.CATALOG_READ);
            h.set(IdentityHeaders.USER_ID, blankUserId);
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
        });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains("student-not-enrolled");
    }

    @Test
    @DisplayName("Un alumno con X-User-Id sigue viendo la vitrina del curso: 200")
    void studentWithUserId_onCatalog_returns200() {
        ResponseEntity<String> response = get("/api/market/courses/" + COURSE_ID + "/catalog", h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            h.set(IdentityHeaders.USER_ID, STUDENT_ID);
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            h.set(IdentityHeaders.USER_ROLES, "STUDENT");
        });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).startsWith("[");
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "get, /api/market/courses/{courseId}/catalog, true",
        "get, /api/market/courses/{courseId}/catalog/{itemId}, true",
        "get, /api/market/offers/{id}, true",
        "get, /api/market/orders, false",
        "get, /api/market/orders/{orderId}, false",
        "get, /api/market/courses/{courseId}/catalog/manage, true",
        "post, /api/market/courses/{courseId}/catalog/manage, true",
        "patch, /api/market/courses/{courseId}/catalog/manage/{offerId}, true",
        "get, /api/market/courses/catalog/summary, true",
        "get, /api/market/courses/{courseId}/sales/summary, true",
        "post, /api/market/courses/{courseId}/chests, true",
        "get, /api/market/courses/{courseId}/chests, true",
        "get, /api/market/courses/{courseId}/chests/{chestId}, true",
        "put, /api/market/courses/{courseId}/chests/{chestId}, true",
        "delete, /api/market/courses/{courseId}/chests/{chestId}, true",
        "post, /api/market/courses/{courseId}/chests/{chestId}/publish, true",
        "post, /api/market/courses/{courseId}/chests/{chestId}/deactivate, true",
        "get, /api/market/courses/{courseId}/catalog/chests, true",
        "get, /api/market/courses/{courseId}/catalog/chests/{chestId}, true"
    })
    @DisplayName("OpenAPI documenta X-User-Id obligatorio y las respuestas 400 y 401 (T03, T05)")
    void openApi_listsRequiredUserIdAnd400And401(String method, String path, boolean rolesFromPrincipal)
            throws Exception {
        String body = client.get().uri("/api/market/v3/api-docs").retrieve().body(String.class);
        JsonNode operation = new ObjectMapper().readTree(body).path("paths").path(path).path(method);

        assertThat(operation.isMissingNode()).as("operation %s %s", method, path).isFalse();
        JsonNode userIdHeader = null;
        boolean listsRolesHeader = false;
        for (JsonNode parameter : operation.path("parameters")) {
            boolean header = "header".equals(parameter.path("in").asText());
            String name = parameter.path("name").asText();
            if (header && IdentityHeaders.USER_ID.equals(name)) {
                userIdHeader = parameter;
            }
            listsRolesHeader |= header && IdentityHeaders.USER_ROLES.equals(name);
        }
        assertThat(userIdHeader).as("X-User-Id header on %s %s", method, path).isNotNull();
        assertThat(userIdHeader.path("required").asBoolean()).isTrue();
        assertThat(operation.path("responses").has("400")).as("400 on %s %s", method, path).isTrue();
        assertThat(operation.path("responses").has("401")).as("401 on %s %s", method, path).isTrue();
        if (rolesFromPrincipal) {
            assertThat(listsRolesHeader).as("X-User-Roles listed on %s %s", method, path).isFalse();
        }
    }

    /**
     * Persists an active, unlimited-stock fixture offer under {@link #COURSE_ID}.
     *
     * @return the persisted offer's id
     */
    private Long persistActiveOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_T03_ID_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T03 identidad")
                .coinPrice(100)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();
        persistedOfferIds.add(offerId);
        return offerId;
    }

    /**
     * Sends a GET with the scenario's gateway headers. Never throws on a
     * 4xx/5xx response.
     *
     * @param uri request path and query
     * @param headers adds the scenario's gateway headers
     * @return the raw HTTP response
     */
    private ResponseEntity<String> get(String uri, Consumer<HttpHeaders> headers) {
        return client.get()
                .uri(uri)
                .headers(headers)
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);
    }
}
