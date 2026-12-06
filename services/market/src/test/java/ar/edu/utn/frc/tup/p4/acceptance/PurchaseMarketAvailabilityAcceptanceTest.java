package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.OrderLookups;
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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertCoursesUnavailable;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertMarketDisabled;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.msService;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.outboxEventsSince;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * US-7362 T06, purchase family: creating an order answers {@code 403 COURSE_MARKET_DISABLED} for a
 * {@code DRAFT}, {@code ARCHIVED} or deactivated (404) cohort without creating an order, reserving stock,
 * requesting a hold or writing an outbox event; answers {@code 503} when Cursos is down; and is still accepted
 * ({@code 202}) for an {@code ACTIVE} cohort. The market check runs before the enrollment and offer checks, and a
 * blank {@code X-User-Id} keeps its own error without asking Cursos.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-7362 T06: solo se compra con la cohorte ACTIVE")
class PurchaseMarketAvailabilityAcceptanceTest {

    private static final String ACTIVE_COURSE_ID = "COURSE_T06_PURCHASE";
    private static final String STUDENT_ID = TestUsers.id("usr-student-t06-purchase");
    private static final int INITIAL_STOCK = 5;
    private static final Duration SAGA_SETTLE_TIMEOUT = Duration.ofSeconds(5);
    private static final Set<OrderStatus> IN_FLIGHT_STATUSES = EnumSet.of(OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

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
        await().atMost(SAGA_SETTLE_TIMEOUT).untilAsserted(() -> assertThat(ordersFor(persistedOfferIds))
                .noneMatch(order -> IN_FLIGHT_STATUSES.contains(order.getStatus())));
        ordersFor(persistedOfferIds).forEach(order -> orderRepository.deleteById(order.getId()));
        offerRepository.deleteAllById(persistedOfferIds);
    }

    @ParameterizedTest(name = "cohorte {0}")
    @ValueSource(strings = {CourseCohortClientStub.DRAFT_COURSE_ID, CourseCohortClientStub.ARCHIVED_COURSE_ID,
        CourseCohortClientStub.DISABLED_COURSE_ID})
    @DisplayName("Crear una orden con el mercado deshabilitado: 403 COURSE_MARKET_DISABLED sin orden, stock, "
            + "hold ni outbox")
    void createOrder_marketDisabled_returns403WithoutSideEffects(String courseId) {
        Long offerId = persistOffer(courseId);
        String key = newKey();
        Instant start = Instant.now();

        assertMarketDisabled(postOrder(courseId, offerId, key, student()));

        assertNothingHappened(courseId, offerId, key, start);
    }

    @Test
    @DisplayName("Con Cursos caído crear una orden responde 503 y no crea nada")
    void createOrder_coursesUnavailable_returns503WithoutSideEffects() {
        String courseId = CourseCohortClientStub.TIMEOUT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        String key = newKey();
        Instant start = Instant.now();

        assertCoursesUnavailable(postOrder(courseId, offerId, key, student()));

        assertNothingHappened(courseId, offerId, key, start);
    }

    @Test
    @DisplayName("Con la cohorte ACTIVE la orden se sigue aceptando (202)")
    void createOrder_activeCohort_isAccepted() {
        Long offerId = persistOffer(ACTIVE_COURSE_ID);
        String key = newKey();

        ResponseEntity<String> response = postOrder(ACTIVE_COURSE_ID, offerId, key, student());

        assertThat(response.getStatusCode()).as("body %s", response.getBody()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isPresent();
    }

    @Test
    @DisplayName("Orden: un alumno no matriculado en un curso deshabilitado recibe COURSE_MARKET_DISABLED, "
            + "no student-not-enrolled")
    void unenrolledStudentOnDisabledMarket_getsMarketDisabled() {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        String key = newKey();
        Instant start = Instant.now();

        assertMarketDisabled(postOrder(courseId, offerId, key,
                user(CourseCohortClientStub.UNENROLLED_STUDENT_ID, "STUDENT")));

        assertNothingHappened(courseId, offerId, key, start);
    }

    @Test
    @DisplayName("Orden: una oferta inexistente en un curso deshabilitado da 403 COURSE_MARKET_DISABLED, no 404")
    void missingOfferOnDisabledMarket_getsMarketDisabled() {
        String key = newKey();

        assertMarketDisabled(postOrder(CourseCohortClientStub.ARCHIVED_COURSE_ID, Long.MAX_VALUE, key, student()));

        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isEmpty();
    }

    @Test
    @DisplayName("Un X-User-Id vacío conserva su error (student-not-enrolled) y no consulta a Cursos")
    void blankUserId_keepsItsErrorWithoutCallingCourses() {
        String courseId = CourseCohortClientStub.DRAFT_COURSE_ID;
        Long offerId = persistOffer(courseId);
        String key = newKey();

        assertProblem(postOrder(courseId, offerId, key, msService("  ")), HttpStatus.FORBIDDEN,
                "student-not-enrolled");

        verify(courseCohortClient, never()).findMembership(any(), any());
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).isEmpty();
    }

    private void assertNothingHappened(String courseId, Long offerId, String key, Instant start) {
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, key)).as("order with the key").isEmpty();
        assertThat(ordersFor(List.of(offerId))).as("orders for the offer").isEmpty();
        CourseCatalogOfferEntity reloaded = offerRepository.findById(offerId).orElseThrow();
        assertThat(reloaded.getAvailableStock()).as("available stock").isEqualTo(INITIAL_STOCK);
        assertThat(outboxEventsSince(outboxEventRepository, start, courseId)).as("outbox events").isZero();
    }

    private List<OrderEntity> ordersFor(List<Long> offerIds) {
        return orderRepository.findAll().stream()
                .filter(order -> offerIds.contains(order.getOfferId()))
                .toList();
    }

    private ResponseEntity<String> postOrder(String courseId, Long offerId, String key,
                                             Consumer<HttpHeaders> headers) {
        return MarketAvailabilityHttp.send(client, HttpMethod.POST, "/api/market/courses/" + courseId + "/orders",
                headers, Map.of("offer_id", offerId, "idempotency_key", key));
    }

    private static Consumer<HttpHeaders> student() {
        return user(STUDENT_ID, "STUDENT");
    }

    private static String newKey() {
        return "t06-" + UUID.randomUUID();
    }

    private Long persistOffer(String courseId) {
        LocalDateTime now = LocalDateTime.now();
        Long id = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo T06 compra")
                .coinPrice(200)
                .totalStock(INITIAL_STOCK)
                .availableStock(INITIAL_STOCK)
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
