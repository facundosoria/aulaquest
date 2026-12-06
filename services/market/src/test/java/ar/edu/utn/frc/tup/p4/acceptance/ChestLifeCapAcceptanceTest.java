package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * A chest whose prize is a life never checks the life cap with Accounting (US-12004 T04 / Task
 * #12019, DEC-034): the student bought a chest and Accounting trims the lives. Its own class because
 * the Accounting client is replaced by a mock that records any call.
 */
@DisplayName("US-12004 T04: la vida de un cofre no consulta el tope")
class ChestLifeCapAcceptanceTest extends ChestAcceptanceSupport {

    private static final String STUDENT = "student-chest-life-cap";

    @MockitoBean
    private AccountingEquipSummaryClient equipSummaryClient;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Test
    @DisplayName("Una vida de cofre llega a CONFIRMED sin consultar a Accounting")
    void lifePrize_should_neverAskAccountingForTheCap() {
        String course = course("life-cap");
        Long lifeOffer = saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.LIFE).customName("Vida")
                .coinPrice(30).livesGranted(1).active(true).deleted(false).build());
        long chestId = id(body(created(course, "{\"name\": \"Cofre de vidas\", \"coin_price\": 100, \"prizes\": "
                + "[{\"reward_kind\": \"ITEM\", \"source_offer_id\": " + lifeOffer + ", \"rarity\": \"COMMON\"}]}")));
        assertThat(send(HttpMethod.POST, chest(course, chestId) + "/publish", null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(200);

        ResponseEntity<String> response = send(HttpMethod.POST,
                "/api/market/courses/" + course + "/catalog/chests/" + chestId + "/orders",
                "{\"idempotency_key\": \"k-life-cap\"}", as("STUDENT", STUDENT));
        assertThat(response.getStatusCode().value()).as("body %s", response.getBody()).isEqualTo(202);
        long orderId = read(response).path("order_id").asLong();
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED));

        verifyNoInteractions(equipSummaryClient);
        assertThat(outboxRepository.findByAggregateIdAndEventType(orderId, "LIFE_PURCHASE_CONFIRMED")).hasSize(1);
    }
}
