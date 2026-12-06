package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end proof that a purchase request against an invalid or unavailable
 * offer is rejected before reserving stock or persisting an order (US-138
 * T06, Taiga #981 DoD case 3, plus the expired-offer case per proposal
 * Q2). Runs on a random port so each request is handled by a genuine
 * container thread, matching {@code PurchaseIdempotencyAcceptanceTest}'s
 * configuration so both classes share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-138 T06: ofertas inexistentes, de otro curso, inactivas o caducadas se rechazan antes de reservar")
class PurchaseOfferRejectionAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Course cohort every fixture offer belongs to and every request targets.
     */
    private static final String COURSE_ID = "COURSE_T06_OFFER_REJECTION";

    /**
     * A different course cohort, used only by the wrong-course fixture.
     */
    private static final String OTHER_COURSE_ID = "COURSE_T06_OTHER_COURSE";

    /**
     * Requester identity used by every scenario in this class.
     */
    private static final String STUDENT_ID = TestUsers.id("usr-t06-student-rejection");

    /**
     * Initial stock every finite-stock fixture offer starts with.
     */
    private static final int INITIAL_STOCK = 5;

    /**
     * An {@code offerId} that is never persisted, used by the nonexistent-offer scenario.
     */
    private static final Long NONEXISTENT_OFFER_ID = Long.MAX_VALUE;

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
     * Repository used to persist and reload the fixture offers each scenario targets.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Real HTTP client pointed at the running server's random port.
     */
    private RestClient client;

    /**
     * Ids of every offer persisted by the current test method, cleaned up in
     * {@link #cleanUp()}.
     */
    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        for (Long offerId : persistedOfferIds) {
            orderRepository.findAll().stream()
                    .filter(order -> offerId.equals(order.getOfferId()))
                    .forEach(order -> orderRepository.deleteById(order.getId()));
        }
        offerRepository.deleteAllById(persistedOfferIds);
    }

    /**
     * Posts a purchase request as {@link #STUDENT_ID}, never throwing on a
     * 4xx/5xx response: the scenario itself decides what a given status
     * means.
     *
     * @param courseId course cohort the request targets
     * @param offerId catalog offer to purchase
     * @param idempotencyKey idempotency key to send
     * @return the raw HTTP response
     */
    private ResponseEntity<String> postOrder(String courseId, Long offerId, String idempotencyKey) {
        return client.post()
                .uri("/api/market/courses/{courseId}/orders", courseId)
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STUDENT_ID)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("offer_id", offerId, "idempotency_key", idempotencyKey))
                .retrieve()
                .onStatus(status -> true, (req, res) -> { })
                .toEntity(String.class);
    }

    /**
     * Asserts the shared rejection contract (D3): the response carries the
     * expected status and problem-details {@code type} slug (TD7); no order
     * was persisted with the idempotency key sent; and, when the fixture
     * offer exists, no order was persisted for it and its
     * {@code availableStock} is unchanged.
     *
     * @param response the raw HTTP response returned by {@link #postOrder}
     * @param status expected HTTP status
     * @param typeSlug expected problem-details {@code type} slug
     * @param key idempotency key sent with the rejected request
     * @param offerIdOrNull the fixture offer's id, or {@code null} for the nonexistent-offer case
     */
    private void assertRejectedBeforeReservation(ResponseEntity<String> response, HttpStatus status,
            String typeSlug, String key, Long offerIdOrNull) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).contains(typeSlug);
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isEmpty();

        if (offerIdOrNull != null) {
            long ordersForOffer = orderRepository.findAll().stream()
                    .filter(order -> offerIdOrNull.equals(order.getOfferId()))
                    .count();
            assertThat(ordersForOffer).isZero();
            CourseCatalogOfferEntity reloaded = offerRepository.findById(offerIdOrNull).orElseThrow();
            assertThat(reloaded.getAvailableStock()).isEqualTo(INITIAL_STOCK);
        }
    }

    /**
     * Persists a finite-stock fixture offer under the given course.
     *
     * @param courseId course cohort the offer belongs to
     * @param active whether the offer is currently published
     * @param publicationExpiresAt publication expiry instant, or {@code null} for no expiry
     * @return the persisted offer's id
     */
    private Long persistOffer(String courseId, boolean active, LocalDateTime publicationExpiresAt) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("TPL_T06_" + UUID.randomUUID())
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06")
                .coinPrice(200)
                .active(active)
                .deleted(false)
                .totalStock(INITIAL_STOCK)
                .availableStock(INITIAL_STOCK)
                .publicationExpiresAt(publicationExpiresAt)
                .build();
        Long offerId = offerRepository.save(offer).getId();
        persistedOfferIds.add(offerId);
        return offerId;
    }

    @Test
    @DisplayName("Una oferta inexistente se rechaza con 404 y no persiste nada")
    void nonexistentOffer_shouldReturn404AndPersistNothing() {
        String key = "t06-rejection-nonexistent-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(COURSE_ID, NONEXISTENT_OFFER_ID, key);

        assertRejectedBeforeReservation(response, HttpStatus.NOT_FOUND, "catalog-offer-not-found", key, null);
    }

    @Test
    @DisplayName("Una oferta de otro curso se rechaza con 404 y no reserva nada")
    void offerFromAnotherCourse_shouldReturn404AndReserveNothing() {
        Long offerId = persistOffer(OTHER_COURSE_ID, true, null);
        String key = "t06-rejection-other-course-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(COURSE_ID, offerId, key);

        assertRejectedBeforeReservation(response, HttpStatus.NOT_FOUND, "catalog-offer-not-found", key, offerId);
    }

    @Test
    @DisplayName("Una oferta inactiva se rechaza con 409 y no reserva nada")
    void inactiveOffer_shouldReturn409AndReserveNothing() {
        Long offerId = persistOffer(COURSE_ID, false, null);
        String key = "t06-rejection-inactive-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(COURSE_ID, offerId, key);

        assertRejectedBeforeReservation(response, HttpStatus.CONFLICT, "catalog-offer-inactive", key, offerId);
    }

    @Test
    @DisplayName("Una oferta caducada se rechaza con 409 y no reserva nada")
    void expiredOffer_shouldReturn409AndReserveNothing() {
        Long offerId = persistOffer(COURSE_ID, true, LocalDateTime.now().minusDays(1));
        String key = "t06-rejection-expired-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(COURSE_ID, offerId, key);

        assertRejectedBeforeReservation(response, HttpStatus.CONFLICT, "catalog-offer-expired", key, offerId);
    }
}
