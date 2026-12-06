package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end proof that purchase idempotency (US-139 / Task-986) holds under
 * real HTTP concurrency, not only at the Mockito-level decision-logic tests
 * already covering {@code PurchaseIdempotencyServiceImpl} (Task-986) or the
 * database-level constraint test covering the unique index directly
 * (Task-987, {@code OrderIdempotencyConcurrencyTest}). Runs on a random port
 * so each request is handled by a genuine container thread with its own
 * transaction (US-139 / Task-989's own DoD).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-139 (T04): doble envio en paralelo y conflicto de idempotencia, de punta a punta")
class PurchaseIdempotencyAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course cohort every fixture offer and order belongs to.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * First student identity used across scenarios.
     */
    private static final String STUDENT_A = TestUsers.id("usr-student-001");

    /**
     * Second student identity, used only by the cross-student conflict scenario.
     */
    private static final String STUDENT_B = TestUsers.id("usr-student-002");

    /**
     * Number of worker threads racing through a parallel scenario.
     */
    private static final int WORKERS = 2;

    /**
     * Maximum time to wait for a racing request to complete.
     */
    private static final long TIMEOUT_SECONDS = 15L;

    /**
     * Random-assigned port of the running test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Repository used to assert on persisted orders after each scenario.
     */
    @Autowired
    private OrderRepository orderRepository;

    /**
     * Repository used to persist the fixture offers each scenario purchases.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Id of the first fixture offer, persisted fresh in {@link #setUp()}.
     */
    private Long offerAId;

    /**
     * Id of the second fixture offer, persisted fresh in {@link #setUp()}.
     */
    private Long offerBId;

    /**
     * Used only to read individual fields out of a response body, never to
     * compare bodies wholesale: {@code status} legitimately advances between
     * two responses for the same order once the saga (US-138 T03+) starts
     * processing it, so "the same response" is verified field by field
     * (matching the exact wording of the {@code order-creation} spec
     * scenarios), not as full-body equality.
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @BeforeEach
    void setUp() {
        // Also cleans up orders left behind by another @SpringBootTest class that shares this
        // JVM fork's H2 in-memory database without cleaning up after itself (code review finding):
        // otherwise missingOrOversizedKey_shouldReturn400's "no order was created" assertion would
        // depend on which test classes happened to run earlier.
        orderRepository.deleteAll();
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        offerAId = offerRepository.save(activeOffer()).getId();
        offerBId = offerRepository.save(activeOffer()).getId();
    }

    /**
     * Order statuses reachable while the saga is still running asynchronously
     * off the request thread (US-138 T07, D4/KD2). Every order created by
     * this suite's default students eventually leaves all of these, either
     * granted through to {@code CONFIRMED} or compensated to a terminal
     * rejection/cancellation.
     */
    private static final Set<OrderStatus> IN_FLIGHT_STATUSES = EnumSet.of(OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED);

    private static final Duration SAGA_SETTLE_TIMEOUT = Duration.ofSeconds(5);

    @AfterEach
    void cleanUp() {
        // Since S2 (D4/KD2), provisioning keeps running asynchronously on the
        // sagaLoopbackExecutor after createOrder returns; deleting an order
        // while that background delivery is still mutating it races the
        // entity's optimistic-locking version. Await every order out of the
        // in-flight window before deleting (code review finding).
        await().atMost(SAGA_SETTLE_TIMEOUT).untilAsserted(() -> assertThat(orderRepository.findAll())
                .noneMatch(order -> IN_FLIGHT_STATUSES.contains(order.getStatus())));
        orderRepository.deleteAll();
        offerRepository.deleteAllById(List.of(offerAId, offerBId));
    }

    /**
     * Posts a purchase request as the given student, never throwing on a
     * 4xx/5xx response: the scenario itself decides what a given status
     * means, instead of unwrapping a {@code RestClientResponseException}.
     *
     * @param studentId requester identity, sent as {@code X-User-Id}
     * @param offerId catalog offer to purchase
     * @param idempotencyKey idempotency key to send
     * @return the raw HTTP response
     */
    private ResponseEntity<String> postOrder(String studentId, Long offerId, String idempotencyKey) {
        return client.post()
                .uri("/api/market/courses/{courseId}/orders", COURSE_ID)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, studentId)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("offer_id", offerId, "idempotency_key", idempotencyKey))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);
    }

    /**
     * Runs two calls on two independent threads, released together by a
     * shared latch so both HTTP requests are submitted as close to
     * simultaneously as the JVM scheduler allows (US-139 / Task-989's DoD:
     * a genuine race, not two sequential calls).
     *
     * @param first the first racing call
     * @param second the second racing call
     * @return the two responses, in the order their callables were supplied
     * @throws Exception if either call fails or times out
     */
    private ResponseEntity<String>[] raceInParallel(
            Callable<ResponseEntity<String>> first, Callable<ResponseEntity<String>> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        try {
            Future<ResponseEntity<String>> f1 = pool.submit(() -> {
                start.await();
                return first.call();
            });
            Future<ResponseEntity<String>> f2 = pool.submit(() -> {
                start.await();
                return second.call();
            });
            start.countDown();
            @SuppressWarnings("unchecked")
            ResponseEntity<String>[] results = new ResponseEntity[] {
                    f1.get(TIMEOUT_SECONDS, TimeUnit.SECONDS), f2.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            };
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @RepeatedTest(10)
    @DisplayName("Doble envio realmente en paralelo con la misma clave y contenido crea una unica orden y respuestas identicas")
    void parallelDoubleSubmit_shouldCreateOneOrderAndReturnIdenticalResponses() throws Exception {
        String key = UUID.randomUUID().toString();

        ResponseEntity<String>[] responses = raceInParallel(
                () -> postOrder(STUDENT_A, offerAId, key), () -> postOrder(STUDENT_A, offerAId, key));

        assertThat(responses[0].getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(responses[1].getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(extractField(responses[1].getBody(), "order_id"))
                .isEqualTo(extractField(responses[0].getBody(), "order_id"));
        assertThat(countOrdersWithKey(key)).isEqualTo(1L);
    }

    @Test
    @DisplayName("Un reintento secuencial con la misma clave y contenido repite la respuesta original")
    void sequentialRetry_shouldReplayOriginalResponse() throws Exception {
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = postOrder(STUDENT_A, offerAId, key);
        ResponseEntity<String> second = postOrder(STUDENT_A, offerAId, key);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(extractField(second.getBody(), "order_id")).isEqualTo(extractField(first.getBody(), "order_id"));
        assertThat(extractField(second.getBody(), "created_at"))
                .isEqualTo(extractField(first.getBody(), "created_at"));
        assertThat(countOrdersWithKey(key)).isEqualTo(1L);
    }

    @Test
    @DisplayName("La misma clave con otra oferta es un conflicto: 409, sin crear una segunda orden")
    void sameKeyDifferentOffer_shouldReturn409AndCreateNothing() {
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = postOrder(STUDENT_A, offerAId, key);
        ResponseEntity<String> second = postOrder(STUDENT_A, offerBId, key);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(second.getBody()).contains("idempotency-key-conflict");
        assertThat(countOrdersWithKey(key)).isEqualTo(1L);
    }

    @Test
    @DisplayName("La misma clave usada por otro alumno crea una orden independiente con 202 (US-5219 T05)")
    void sameKeyAnotherStudent_shouldCreateIndependentOrders() throws Exception {
        String key = UUID.randomUUID().toString();

        ResponseEntity<String> first = postOrder(STUDENT_A, offerAId, key);
        ResponseEntity<String> second = postOrder(STUDENT_B, offerAId, key);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(extractField(first.getBody(), "order_id"))
                .isNotEqualTo(extractField(second.getBody(), "order_id"));
        assertThat(countOrdersWithKey(key)).isEqualTo(2L);
    }

    @RepeatedTest(10)
    @DisplayName("Conflicto en paralelo: exactamente una respuesta 202 y una 409, una unica orden persistida")
    void parallelConflict_shouldYieldOne202AndOne409() throws Exception {
        String key = UUID.randomUUID().toString();

        ResponseEntity<String>[] responses = raceInParallel(
                () -> postOrder(STUDENT_A, offerAId, key), () -> postOrder(STUDENT_A, offerBId, key));

        List<Integer> statuses = List.of(responses[0].getStatusCode().value(), responses[1].getStatusCode().value());
        assertThat(statuses).containsExactlyInAnyOrder(HttpStatus.ACCEPTED.value(), HttpStatus.CONFLICT.value());
        ResponseEntity<String> conflictResponse =
                responses[0].getStatusCode() == HttpStatus.CONFLICT ? responses[0] : responses[1];
        assertThat(conflictResponse.getBody()).contains("idempotency-key-conflict");
        assertThat(countOrdersWithKey(key)).isEqualTo(1L);
    }

    @ParameterizedTest
    @MethodSource("invalidIdempotencyKeys")
    @DisplayName("Una clave vacia, en blanco o de mas de 100 caracteres es rechazada con 400")
    void missingOrOversizedKey_shouldReturn400(String invalidKey) {
        ResponseEntity<String> response = postOrder(STUDENT_A, offerAId, invalidKey);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"field\":\"idempotencyKey\"");
        assertThat(orderRepository.findAll()).isEmpty();
    }

    /**
     * Supplies the invalid {@code idempotencyKey} values Scenario 6 covers:
     * blank, whitespace-only, and one character past the 100-character limit.
     *
     * @return the invalid key values
     */
    private static Stream<String> invalidIdempotencyKeys() {
        return Stream.of("", "   ", "a".repeat(101));
    }

    /**
     * Reads a single top-level field out of a JSON response body.
     *
     * @param json the raw response body
     * @param field the field name to read
     * @return the field's text value
     * @throws Exception if the body is not valid JSON
     */
    private static String extractField(String json, String field) throws Exception {
        return OBJECT_MAPPER.readTree(json).get(field).asText();
    }

    /**
     * Counts persisted, non-deleted orders carrying the given idempotency key
     * (0 or 1 in every scenario this suite exercises correctly).
     *
     * @param idempotencyKey the key to count rows for
     * @return the number of persisted orders carrying that key
     */
    private long countOrdersWithKey(String idempotencyKey) {
        return orderRepository.findAll().stream()
                .filter(order -> idempotencyKey.equals(order.getIdempotencyKey()))
                .count();
    }

    /**
     * Builds a minimal, always-in-stock, always-published fixture offer.
     *
     * @return an unsaved offer entity ready for {@code offerRepository.save}
     */
    private static CourseCatalogOfferEntity activeOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Idempotency test offer")
                .coinPrice(100)
                .active(true)
                .deleted(false)
                .build();
    }
}
