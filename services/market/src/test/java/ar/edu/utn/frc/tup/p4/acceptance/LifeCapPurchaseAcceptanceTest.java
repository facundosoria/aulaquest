package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end proof that a life purchase over the cap (PAR-12) is rejected
 * with 422 before any order or hold exists (US-6268 T02), using the mock
 * Accounting client's sentinels. Same configuration as the other acceptance
 * tests, so they share the cached Spring context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-6268 T02: la compra de vidas se valida contra el tope antes de crear el hold")
class LifeCapPurchaseAcceptanceTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
        org.mockito.Mockito.lenient().when(courseLifeParametersClient.getMaxLives(COURSE_ID))
                .thenReturn(3);
    }


    private static final String COURSE_ID = "COURSE_6268_LIFE_CAP";

    /** Order states a saga can still be moving through; same set as the idempotency acceptance test. */
    private static final Set<OrderStatus> IN_FLIGHT_STATUSES = EnumSet.of(OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED);

    private static final Duration SAGA_SETTLE_TIMEOUT = Duration.ofSeconds(5);

    @LocalServerPort
    private int port;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private RestClient client;

    private final List<Long> persistedOfferIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        // The saga keeps provisioning asynchronously after the POST returns; deleting an
        // order while it is still being updated races its optimistic-locking version.
        // Wait until no order is in flight before deleting.
        await().atMost(SAGA_SETTLE_TIMEOUT).untilAsserted(() -> assertThat(orderRepository.findAll())
                .noneMatch(order -> IN_FLIGHT_STATUSES.contains(order.getStatus())));
        for (Long offerId : persistedOfferIds) {
            orderRepository.findAll().stream()
                    .filter(order -> offerId.equals(order.getOfferId()))
                    .forEach(order -> orderRepository.deleteById(order.getId()));
        }
        offerRepository.deleteAllById(persistedOfferIds);
    }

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

    private Long persistLifeOffer(int livesGranted) {
        return persistLifeOffer(livesGranted, true);
    }

    private Long persistLifeOffer(int livesGranted, boolean active) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("TPL_6268_" + UUID.randomUUID())
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(livesGranted)
                .active(active)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();
        persistedOfferIds.add(offerId);
        return offerId;
    }

    private void assertNothingPersisted(String key) {
        // No order means no HOLD_CREATE_REQUESTED either: the hold is only requested for a persisted order.
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isEmpty();
    }

    @Test
    @DisplayName("Dado un alumno en el tope, cuando compra una vida, entonces 422 LIFE_CAP_REACHED y no se crea orden ni hold")
    void atCap_shouldReturn422AndPersistNothing() {
        Long offerId = persistLifeOffer(1);
        String key = "6268-at-cap-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody())
                .contains("life-cap-reached")
                .contains("LIFE_CAP_REACHED")
                .contains("No se te cobró nada");
        assertNothingPersisted(key);
    }

    @Test
    @DisplayName("Given all lives are reserved awaiting correction, when buying a life, then 422 explains it and charges nothing")
    void allLivesReserved_shouldReturn422WithReservedMessage() {
        Long offerId = persistLifeOffer(1);
        String key = "377-reserved-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.ALL_LIVES_RESERVED_STUDENT_ID,
                offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody())
                .contains("LIFE_CAP_REACHED")
                .contains("MARKET_LIFE_CAP_REACHED")
                .contains("3 están reservadas por intentos que esperan la corrección del docente")
                .contains("\"reservedLives\":3")
                .contains("No se te cobró nada");
        assertNothingPersisted(key);
    }

    @Test
    @DisplayName("Dado un alumno con una vida de margen, cuando compra una oferta de 2 vidas, entonces 422 y no se crea orden")
    void partialFit_shouldReturn422() {
        Long offerId = persistLifeOffer(2);
        String key = "6268-partial-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID,
                offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody()).contains("solo podés sumar 1 más");
        assertNothingPersisted(key);
    }

    @Test
    @DisplayName("Dado un alumno bajo el tope, cuando compra una vida, entonces 202 y la orden se crea")
    void underCap_shouldReturn202() {
        Long offerId = persistLifeOffer(1);
        String key = "6268-under-cap-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID,
                offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isPresent();
    }

    @Test
    @DisplayName("Three lives plus two fits when the effective cohort maximum is five")
    void courseMaximumFive_shouldAllowTwoMoreLives() {
        org.mockito.Mockito.when(courseLifeParametersClient.getMaxLives(COURSE_ID)).thenReturn(5);
        Long offerId = persistLifeOffer(2);
        String key = "course-five-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isPresent();
    }

    @Test
    @DisplayName("Courses failure rejects the purchase before creating an order or hold")
    void courseParametersUnavailable_shouldReturn503AndPersistNothing() {
        org.mockito.Mockito.when(courseLifeParametersClient.getMaxLives(COURSE_ID))
                .thenThrow(new ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException());
        Long offerId = persistLifeOffer(2);
        String key = "course-unavailable-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertNothingPersisted(key);
    }

    @Test
    @DisplayName("Dado que Accounting no responde, cuando compra una vida, entonces 503 y no se crea orden")
    void accountingDown_shouldReturn503() {
        Long offerId = persistLifeOffer(1);
        String key = "6268-down-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.ACCOUNTING_TIMEOUT_STUDENT_ID,
                offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).contains("accounting-service-unavailable");
        assertNothingPersisted(key);
    }

    @Test
    @DisplayName("Dado un alumno en el tope y una oferta de vidas inactiva, cuando compra, entonces 409 de oferta (no 422)")
    void inactiveOfferAtCap_shouldReturn409() {
        Long offerId = persistLifeOffer(1, false);
        String key = "6268-inactive-" + UUID.randomUUID();

        ResponseEntity<String> response = postOrder(MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, offerId, key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("catalog-offer-inactive");
        assertNothingPersisted(key);
    }
}
