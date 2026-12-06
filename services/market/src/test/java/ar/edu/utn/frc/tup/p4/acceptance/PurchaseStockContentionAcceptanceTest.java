package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end proof that stock exhaustion is enforced correctly under real
 * HTTP concurrency, at the saga entry point (US-138 T06, Taiga #981 DoD
 * case 5), complementing the repository-level proof in
 * {@code OfferStockConcurrencyTest}. Runs on a random port, matching
 * {@code PurchaseIdempotencyAcceptanceTest} and
 * {@code PurchaseOfferRejectionAcceptanceTest}'s configuration so all three
 * classes share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-138 T06: agotamiento de stock bajo concurrencia real, de punta a punta")
class PurchaseStockContentionAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course cohort the fixture offer belongs to.
     */
    private static final String COURSE_ID = "COURSE_T06_STOCK_RACE";

    /**
     * Number of racer threads contending for the offer's stock (N).
     */
    private static final int RACERS = 8;

    /**
     * Initial stock the fixture offer starts each repetition with (K).
     */
    private static final int INITIAL_STOCK = 3;

    /**
     * Maximum time to wait for the race's latches and futures.
     */
    private static final long TIMEOUT_SECONDS = 15L;

    /**
     * Prefix for each racer's student identity, suffixed with its index.
     */
    private static final String STUDENT_PREFIX = "usr-t06-student-racer-";

    /**
     * Random-assigned port of the running test server.
     */
    @LocalServerPort
    private int port;

    /**
     * Repository used to assert on persisted orders after each repetition.
     */
    @Autowired
    private OrderRepository orderRepository;

    /**
     * Repository used to persist and reload the fixture offer each repetition races.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Id of the fresh fixture offer persisted for the current repetition.
     */
    private Long offerId;

    @BeforeEach
    void setUp() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_T06_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06 contencion")
                .coinPrice(150)
                .active(true)
                .deleted(false)
                .totalStock(INITIAL_STOCK)
                .availableStock(INITIAL_STOCK)
                .build();
        offerId = offerRepository.save(offer).getId();
    }

    @AfterEach
    void cleanUp() {
        orderRepository.findAll().stream()
                .filter(order -> offerId.equals(order.getOfferId()))
                .forEach(order -> orderRepository.deleteById(order.getId()));
        offerRepository.deleteById(offerId);
    }

    /**
     * Posts a purchase request for the given student, never throwing on a
     * 4xx/5xx response: the assertions decide what each status means.
     *
     * @param studentId requester identity, sent as {@code X-User-Id}
     * @param idempotencyKey idempotency key to send
     * @return the raw HTTP response
     */
    private ResponseEntity<String> postOrder(String studentId, String idempotencyKey) {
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

    @RepeatedTest(10)
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("RACERS purchases contra una oferta con stock K aceptan exactamente K y rechazan el resto con 409")
    void concurrentPurchases_shouldAcceptExactlyStockAndRejectTheRestWith409() throws Exception {
        CountDownLatch ready = new CountDownLatch(RACERS);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        try {
            List<Future<ResponseEntity<String>>> futures = IntStream.range(0, RACERS)
                    .mapToObj(i -> pool.submit(() -> {
                        ready.countDown();
                        if (!start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timed out waiting for the race start latch");
                        }
                        return postOrder(TestUsers.id(STUDENT_PREFIX + i), UUID.randomUUID().toString());
                    }))
                    .collect(Collectors.toList());

            assertTrue(ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "not every racer reached the ready latch in time");
            start.countDown();

            List<ResponseEntity<String>> responses = futures.stream()
                    .map(future -> {
                        try {
                            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        } catch (Exception e) {
                            throw new IllegalStateException("A racer failed or timed out", e);
                        }
                    })
                    .collect(Collectors.toList());

            long acceptedCount = responses.stream()
                    .filter(response -> response.getStatusCode() == HttpStatus.ACCEPTED)
                    .count();
            long rejectedCount = responses.stream()
                    .filter(response -> response.getStatusCode() == HttpStatus.CONFLICT)
                    .count();

            assertThat(acceptedCount).isEqualTo(INITIAL_STOCK);
            assertThat(rejectedCount).isEqualTo(RACERS - INITIAL_STOCK);
            assertThat(acceptedCount + rejectedCount).isEqualTo(RACERS);
            responses.stream()
                    .filter(response -> response.getStatusCode() == HttpStatus.CONFLICT)
                    .forEach(response -> assertThat(response.getBody()).contains("catalog-offer-out-of-stock"));

            CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offerId).orElseThrow();
            assertThat(reloadedOffer.getAvailableStock()).isZero();

            List<OrderEntity> persistedOrders = orderRepository.findAll().stream()
                    .filter(order -> offerId.equals(order.getOfferId()))
                    .collect(Collectors.toList());
            assertThat(persistedOrders).hasSize(INITIAL_STOCK);

            // The winning 202s are accepted synchronously; each saga completes asynchronously off
            // the request thread (US-138 T07, D4 revised), so the terminal CONFIRMED status of all
            // K winners is awaited, bounded, rather than read right after the futures complete.
            await().atMost(Duration.ofSeconds(TIMEOUT_SECONDS)).pollInterval(Duration.ofMillis(50))
                    .untilAsserted(() -> {
                        List<OrderEntity> reloadedOrders = orderRepository.findAll().stream()
                                .filter(order -> offerId.equals(order.getOfferId()))
                                .collect(Collectors.toList());
                        assertThat(reloadedOrders).allMatch(order -> order.getStatus() == OrderStatus.CONFIRMED);
                    });
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }
}
