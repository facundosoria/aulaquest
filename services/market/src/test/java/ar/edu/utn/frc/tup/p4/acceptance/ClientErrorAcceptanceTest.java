package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * End-to-end inventory of the client errors that Spring MVC raises before any
 * controller method runs (US-5219 T03, Taiga #5222): a wrong HTTP method, a
 * body whose {@code Content-Type} the endpoint does not consume, an unknown
 * route (including a known one with a trailing slash) and an {@code Accept}
 * header that excludes JSON. Before T03 all of them fell through to the
 * catch-all handler and answered {@code 500 unexpected-error}; each must now
 * answer its 4xx with {@code application/problem+json}. A purchase rejected
 * for its {@code Content-Type} or its {@code Accept} must not create an order
 * nor reserve stock: the mutating endpoints declare {@code produces} JSON, so
 * the 406 is decided before the controller runs (PR #133 review).
 * Runs on a random port with no bean overrides, the same configuration as the
 * other acceptance classes, so they share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-5219 T03: los errores del cliente que Spring rechaza antes del controller no responden 500")
class ClientErrorAcceptanceTest {

    /**
     * Stubbed Cursos client: the catalog 406 is raised after the enrollment check, so the student must be enrolled.
     */
    @MockitoBean
    private CourseCohortClient courseCohortClient;

    /**
     * Course cohort the stubbed course client treats as enrolling every regular student.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Base URI of every Mercado error {@code type}.
     */
    private static final String ERRORS = "https://tpi.utn.frc/errors/";

    /**
     * Purchase route: only {@code POST} is mapped.
     */
    private static final String ORDERS_URL = "/api/market/courses/" + COURSE_ID + "/orders";

    /**
     * Storefront listing route: only {@code GET} is mapped, and it produces JSON.
     */
    private static final String CATALOG_URL = "/api/market/courses/" + COURSE_ID + "/catalog";

    /**
     * Stock of the offer the purchase scenarios try to buy.
     */
    private static final int STOCK = 5;

    /**
     * Random-assigned port of the running test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Repository used to prove that a rejected purchase created no order.
     */
    @Autowired
    private OrderRepository orderRepository;

    /**
     * Repository used to persist the offer to buy and reload its stock.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Student id unique to the current test method.
     */
    private String studentId;

    /**
     * Ids of every offer persisted by the current test method.
     */
    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        studentId = TestUsers.id("usr-student-t03-" + System.nanoTime());
    }

    @AfterEach
    void cleanUp() {
        offerRepository.deleteAllById(persistedOfferIds);
    }

    /**
     * The inventory of {@code explore.md}: every request that answered
     * {@code 500 unexpected-error} on {@code develop@fb5f82d9}, plus the
     * purchase with a non-JSON {@code Accept} from the PR #133 review.
     */
    static Stream<Arguments> inventory() {
        return Stream.of(
                arguments("GET sobre la compra (solo POST)", HttpMethod.GET, ORDERS_URL, null, null, null,
                        HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed"),
                arguments("DELETE sobre la vitrina (solo GET)", HttpMethod.DELETE, CATALOG_URL, null, null, null,
                        HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed"),
                arguments("Compra con Content-Type text/plain", HttpMethod.POST, ORDERS_URL,
                        MediaType.TEXT_PLAIN_VALUE, null, "x",
                        HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type"),
                arguments("Publicación con Content-Type application/xml", HttpMethod.POST,
                        "/api/market/courses/" + COURSE_ID + "/catalog/manage", MediaType.APPLICATION_XML_VALUE,
                        null, "<a/>", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type"),
                arguments("Ruta inexistente", HttpMethod.GET, "/api/market/nope", null, null, null,
                        HttpStatus.NOT_FOUND, "route-not-found"),
                arguments("Ruta conocida con barra final", HttpMethod.GET, "/api/market/orders/", null, null, null,
                        HttpStatus.NOT_FOUND, "route-not-found"),
                arguments("Vitrina pidiendo Accept application/xml", HttpMethod.GET, CATALOG_URL, null,
                        MediaType.APPLICATION_XML_VALUE, null, HttpStatus.NOT_ACCEPTABLE, "not-acceptable"),
                arguments("Compra pidiendo Accept application/xml", HttpMethod.POST, ORDERS_URL,
                        MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE, "{}",
                        HttpStatus.NOT_ACCEPTABLE, "not-acceptable"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("inventory")
    @DisplayName("Cada error del cliente responde su 4xx con problem+json y no 500")
    void clientError_answersItsStatusWithProblemJson(String label, HttpMethod method, String uri, String contentType,
                                                     String accept, String body, HttpStatus expectedStatus,
                                                     String expectedSlug) throws Exception {
        String requestId = "req-t03-" + UUID.randomUUID();

        ResponseEntity<String> response = send(method, uri, contentType, accept, body, requestId);

        assertThat(response.getStatusCode()).as(label).isEqualTo(expectedStatus);
        assertThat(response.getHeaders().getContentType()).as(label).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .as("Content-Type de %s: %s", label, response.getHeaders().getContentType()).isTrue();
        JsonNode problem = new ObjectMapper().readTree(response.getBody());
        assertThat(problem.path("type").asText()).as(label).isEqualTo(ERRORS + expectedSlug);
        assertThat(problem.path("status").asInt()).as(label).isEqualTo(expectedStatus.value());
        assertThat(problem.path("title").asText()).as(label).isEqualTo(expectedStatus.getReasonPhrase());
        assertThat(problem.path("detail").asText()).as(label).isNotBlank();
        assertThat(problem.path("instance").asText()).as(label).isEqualTo(uri);
        assertThat(problem.path("request_id").asText()).as(label).isEqualTo(requestId);
    }

    @Test
    @DisplayName("El 405 informa en Allow y en el detail los métodos que acepta la ruta")
    void methodNotAllowed_listsSupportedMethods() throws Exception {
        ResponseEntity<String> response = send(HttpMethod.GET, ORDERS_URL, null, null, null, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getHeaders().getAllow()).contains(HttpMethod.POST);
        assertThat(new ObjectMapper().readTree(response.getBody()).path("detail").asText()).contains("POST");
    }

    @Test
    @DisplayName("El 415 informa en Accept los tipos admitidos y el detail no repite el tipo recibido")
    void unsupportedMediaType_listsSupportedTypesWithoutEchoingTheRequest() throws Exception {
        String received = "text/x-t03-probe";

        ResponseEntity<String> response = send(HttpMethod.POST, ORDERS_URL, received, null, "x", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getHeaders().getAccept()).anyMatch(type -> type.includes(MediaType.APPLICATION_JSON));
        assertThat(new ObjectMapper().readTree(response.getBody()).path("detail").asText())
                .contains(MediaType.APPLICATION_JSON_VALUE)
                .doesNotContain(received);
    }

    @Test
    @DisplayName("Una compra válida enviada como text/plain responde 415 sin crear orden ni reservar stock")
    void unsupportedMediaType_onValidPurchase_createsNoOrderAndKeepsStock() {
        Long offerId = persistFiniteStockOffer();

        ResponseEntity<String> response = send(HttpMethod.POST, ORDERS_URL, MediaType.TEXT_PLAIN_VALUE, null,
                purchaseBody(offerId), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertNoOrderAndStockUntouched(offerId);
    }

    @Test
    @DisplayName("Una compra válida que pide Accept application/xml responde 406 sin crear orden ni reservar stock")
    void notAcceptable_onValidPurchase_createsNoOrderAndKeepsStock() {
        Long offerId = persistFiniteStockOffer();

        ResponseEntity<String> response = send(HttpMethod.POST, ORDERS_URL, MediaType.APPLICATION_JSON_VALUE,
                MediaType.APPLICATION_XML_VALUE, purchaseBody(offerId), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertNoOrderAndStockUntouched(offerId);
    }

    /**
     * Asserts that the current student has no order in {@link #COURSE_ID} and
     * that the offer kept its whole stock.
     *
     * @param offerId the offer the rejected purchase targeted
     */
    private void assertNoOrderAndStockUntouched(Long offerId) {
        assertThat(orderRepository.findByOrganizationIdAndStudentIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, studentId, COURSE_ID, Pageable.unpaged()))
                .isEmpty();
        assertThat(offerRepository.findById(offerId).orElseThrow().getAvailableStock()).isEqualTo(STOCK);
    }

    /**
     * Builds a well-formed purchase body for the given offer, valid enough to
     * create an order if the request reached the controller.
     *
     * @param offerId the offer to buy
     * @return the raw JSON body
     */
    private static String purchaseBody(Long offerId) {
        return "{\"offer_id\":" + offerId + ",\"idempotency_key\":\"t03-" + UUID.randomUUID() + "\"}";
    }

    /**
     * Persists an active offer under {@link #COURSE_ID} with {@link #STOCK} units.
     *
     * @return the persisted offer's id
     */
    private Long persistFiniteStockOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_T03_ERR_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T03 errores del cliente")
                .coinPrice(100)
                .totalStock(STOCK)
                .availableStock(STOCK)
                .unitsSold(0)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();
        persistedOfferIds.add(offerId);
        return offerId;
    }

    /**
     * Sends a request as an authenticated student, never throwing on an error status.
     *
     * @param method HTTP method
     * @param uri path under the server root
     * @param contentType value for {@code Content-Type}, or {@code null} to omit it
     * @param accept value for {@code Accept}, or {@code null} to omit it
     * @param body raw request body, or {@code null} for none
     * @param requestId value for {@code X-Request-Id}, or {@code null} to omit it
     * @return the response with its body as text
     */
    private ResponseEntity<String> send(HttpMethod method, String uri, String contentType, String accept,
                                        String body, String requestId) {
        RestClient.RequestBodySpec spec = client.method(method).uri(uri).headers(h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            h.set(IdentityHeaders.USER_ID, studentId);
            h.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
            h.set(IdentityHeaders.USER_ROLES, "STUDENT");
            if (contentType != null) {
                h.set(HttpHeaders.CONTENT_TYPE, contentType);
            }
            if (accept != null) {
                h.set(HttpHeaders.ACCEPT, accept);
            }
            if (requestId != null) {
                h.set(IdentityHeaders.REQUEST_ID, requestId);
            }
        });
        if (body != null) {
            spec.body(body);
        }
        return spec.retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);
    }
}
