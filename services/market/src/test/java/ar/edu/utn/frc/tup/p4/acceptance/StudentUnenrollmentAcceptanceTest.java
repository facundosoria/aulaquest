package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.OrderLookups;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.assertProblem;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.parse;
import static ar.edu.utn.frc.tup.p4.acceptance.MarketAvailabilityHttp.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/**
 * Pruebas de aceptación de baja del alumno (US-1038 T02/T03, Task-1048 / Task-1049).
 *
 * <p>Verifica que un alumno cuya membresía ha sido revocada no puede realizar compras
 * en el mercado del curso (recibe 403 {@code student-not-enrolled}), sin generar órdenes ni
 * alterar el stock de la oferta, y que su historial previo de compras permanece intacto.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("US-1038 T03: Pruebas de aceptación de baja del alumno")
class StudentUnenrollmentAcceptanceTest {

    private static final String NOT_ENROLLED_SLUG = "student-not-enrolled";
    private static final int INITIAL_STOCK = 10;
    private static final int ORDER_PRICE = 100;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OrderRepository orderRepository;

    private RestClient client;

    private final List<Long> persistedOfferIds = new ArrayList<>();
    private final List<Long> persistedOrderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @AfterEach
    void cleanUp() {
        persistedOrderIds.forEach(id -> {
            if (orderRepository.existsById(id)) {
                orderRepository.deleteById(id);
            }
        });
        persistedOfferIds.forEach(id -> {
            if (offerRepository.existsById(id)) {
                offerRepository.deleteById(id);
            }
        });
    }

    @Test
    @DisplayName("Escenario 1.1: Membresía revocada en Cursos -> POST /orders 403 student-not-enrolled "
            + "sin orden ni cambio de stock")
    void escenario11_revokedMembership_returns403WithoutSideEffects() {
        String courseId = UUID.randomUUID().toString();
        String studentId = UUID.randomUUID().toString();
        Long offerId = persistOffer(courseId, INITIAL_STOCK);
        persistConfirmedOrder(courseId, studentId, offerId, BigDecimal.valueOf(ORDER_PRICE));

        givenRevokedMembership(courseId, studentId);

        long orderCountBefore = orderRepository.count();
        String newKey = UUID.randomUUID().toString();

        ResponseEntity<String> response = postOrder(courseId, offerId, newKey, studentId);

        assertProblem(response, HttpStatus.FORBIDDEN, NOT_ENROLLED_SLUG);
        assertThat(orderRepository.count()).as("la cantidad de órdenes no debe cambiar").isEqualTo(orderCountBefore);
        assertThat(OrderLookups.byIdempotencyKey(orderRepository, newKey)).as("no debe haberse creado la orden").isEmpty();

        CourseCatalogOfferEntity offerAfter = offerRepository.findById(offerId).orElseThrow();
        assertThat(offerAfter.getAvailableStock()).as("el stock disponible no debe cambiar").isEqualTo(INITIAL_STOCK);
    }

    @Test
    @DisplayName("Requisito 2 (CA2, revisado): tras la revocación de membresía, GET /orders y GET /orders/{id} "
            + "responden 403 student-not-enrolled; las órdenes siguen guardadas")
    void requisito2_purchaseHistoryIsDeniedAfterRevocation() {
        String courseId = UUID.randomUUID().toString();
        String studentId = UUID.randomUUID().toString();
        Long offerId = persistOffer(courseId, INITIAL_STOCK);
        Long orderId = persistConfirmedOrder(courseId, studentId, offerId, BigDecimal.valueOf(ORDER_PRICE));

        givenEnrolledMembership(courseId, studentId);

        ResponseEntity<String> ordersBefore = getMyOrders(courseId, studentId);
        ResponseEntity<String> orderDetailBefore = getMyOrderDetail(orderId, studentId);

        assertThat(ordersBefore.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(orderDetailBefore.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(parse(orderDetailBefore).path("course_id").asText()).isEqualTo(courseId);

        givenRevokedMembership(courseId, studentId);

        assertProblem(getMyOrders(courseId, studentId), HttpStatus.FORBIDDEN, NOT_ENROLLED_SLUG);
        assertProblem(getMyOrderDetail(orderId, studentId), HttpStatus.FORBIDDEN, NOT_ENROLLED_SLUG);

        assertThat(orderRepository.findById(orderId))
                .as("la orden no se borra ni cambia al negar la lectura")
                .get()
                .extracting(OrderEntity::getStatus)
                .isEqualTo(OrderStatus.CONFIRMED);
    }

    private void givenEnrolledMembership(String courseId, String studentId) {
        doReturn(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, true))
                .when(courseCohortClient).findMembership(courseId, studentId);
    }

    private void givenRevokedMembership(String courseId, String studentId) {
        doReturn(new CohortMembership(CohortStatus.ACTIVE, null, false, false))
                .when(courseCohortClient).findMembership(courseId, studentId);
    }

    private ResponseEntity<String> postOrder(String courseId, Long offerId, String idempotencyKey, String studentId) {
        return MarketAvailabilityHttp.send(client, HttpMethod.POST,
                "/api/market/courses/" + courseId + "/orders",
                user(studentId, "STUDENT"),
                Map.of("offer_id", offerId, "idempotency_key", idempotencyKey));
    }

    private ResponseEntity<String> getMyOrders(String courseId, String studentId) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET,
                "/api/market/orders?courseId=" + courseId,
                user(studentId, "STUDENT"),
                null);
    }

    private ResponseEntity<String> getMyOrderDetail(Long orderId, String studentId) {
        return MarketAvailabilityHttp.send(client, HttpMethod.GET,
                "/api/market/orders/" + orderId,
                user(studentId, "STUDENT"),
                null);
    }

    private Long persistOffer(String courseId, int stock) {
        LocalDateTime now = LocalDateTime.now();
        CourseCatalogOfferEntity offer = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .templateId("tpl-unenrollment-test")
                .itemType(ItemType.SHIELD)
                .customName("Escudo US-1038")
                .coinPrice(ORDER_PRICE)
                .totalStock(stock)
                .availableStock(stock)
                .active(true)
                .deleted(false)
                .charges(1)
                .applicableChallenges(ChallengeApplicability.ALL)
                .createdAt(now)
                .updatedAt(now)
                .build());
        persistedOfferIds.add(offer.getId());
        return offer.getId();
    }

    private Long persistConfirmedOrder(String courseId, String studentId, Long offerId, BigDecimal price) {
        LocalDateTime now = LocalDateTime.now();
        OrderEntity order = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID())
                .courseId(courseId)
                .studentId(studentId)
                .offerId(offerId)
                .itemType(ItemType.SHIELD)
                .offerName("Escudo US-1038")
                .quantity(1)
                .appliedPrice(price)
                .status(OrderStatus.CONFIRMED)
                .idempotencyKey("idem-" + UUID.randomUUID())
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build());
        persistedOrderIds.add(order.getId());
        return order.getId();
    }
}
