package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Coins prizes configured by the professor (DEC-031, DEC-035 H6) over real
 * HTTP and the database, with {@code market.chests.coin-prizes.enabled} on.
 * The flag-off answer lives in {@link ChestManageAcceptanceTest}.
 */
@TestPropertySource(properties = "market.chests.coin-prizes.enabled=true")
@DisplayName("DEC-035 H6: premios de monedas en los cofres")
class ChestCoinPrizeAcceptanceTest extends ChestAcceptanceSupport {

    private static final String STUDENT = "student-coins-viewer";

    @Test
    @DisplayName("un cofre con un ítem y monedas se guarda; las monedas valen su cantidad y avisan si superan el precio")
    void itemAndCoins_should_beSaved_withTheAmountAsValue() {
        String course = course("coins-create");
        Long shield = shield(course, 40);

        JsonNode chest = body(created(course, chestBody("Cofre", 100, prize(shield), coins(150))));

        JsonNode coins = chest.path("prizes").get(1);
        assertThat(coins.path("reward_kind").asText()).isEqualTo("COINS");
        assertThat(coins.path("coin_amount").asInt()).isEqualTo(150);
        assertThat(coins.path("item_value").asInt()).isEqualTo(150);
        assertThat(coins.path("name").asText()).isEqualTo("150 monedas");
        assertThat(coins.path("rarity").asText()).isEqualTo("EPIC");
        assertThat(coins.path("source_offer_id").isNull()).isTrue();
        assertThat(coins.path("item_type").isNull()).isTrue();
        assertThat(chest.path("prizes").get(0).path("coin_amount").isNull()).isTrue();
        List<String> warnings = new ArrayList<>();
        chest.path("warnings").forEach(warning -> warnings.add(warning.path("code").asText()
                + "@" + warning.path("prize_position").asText()));
        assertThat(warnings).contains("PRIZE_WORTH_MORE_THAN_CHEST@1");

        List<ChestRewardEntity> stored = prizesOf(id(chest));
        assertThat(stored).extracting(ChestRewardEntity::getRewardKind)
                .containsExactly(ChestRewardKind.ITEM, ChestRewardKind.COINS);
        assertThat(stored.get(1).getCoinAmount()).isEqualTo(150);
        assertThat(stored.get(1).getSourceOfferId()).isNull();
        assertThat(stored.get(1).getItemSnapshot()).isNull();
    }

    @Test
    @DisplayName("editar un borrador rehace sus premios de monedas y conserva la copia del ítem")
    void editingADraft_should_rebuildItsCoinsPrizes() {
        String course = course("coins-edit");
        Long shield = shield(course, 40);
        JsonNode created = body(created(course, chestBody("Cofre", 100, prize(shield), coins(50))));
        List<ChestRewardEntity> before = prizesOf(id(created));

        ResponseEntity<String> edited = send(HttpMethod.PUT, chest(course, id(created)),
                chestBody("Cofre", 100, created.path("version").asLong(), prize(shield), coins(80)),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertThat(edited.getStatusCode().value()).as("body %s", edited.getBody()).isEqualTo(200);
        List<ChestRewardEntity> after = prizesOf(id(created));
        assertThat(after).hasSize(2);
        assertThat(after.get(0).getId()).isEqualTo(before.get(0).getId());
        assertThat(after.get(1).getId()).isNotEqualTo(before.get(1).getId());
        assertThat(after.get(1).getCoinAmount()).isEqualTo(80);
        assertThat(rewardRepository.findById(before.get(1).getId()).orElseThrow().getDeleted()).isTrue();
    }

    @Test
    @DisplayName("un premio de monedas con oferta responde 400 en la oferta y no se guarda nada")
    void coinsWithAnOffer_should_beRejected() {
        String course = course("coins-offer");
        Long shield = shield(course, 40);

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course), chestBody("Cofre", 100,
                "{\"reward_kind\": \"COINS\", \"coin_amount\": 50, \"source_offer_id\": " + shield + "}"),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).containsExactly("prizes[0].source_offer_id");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("el alumno ve el premio de monedas con su cantidad y sin configuración de ítem")
    void student_should_seeTheCoinsPrize() {
        String course = course("coins-student");
        long chestId = id(body(created(course, chestBody("Cofre", 100, coins(30)))));
        assertThat(send(HttpMethod.POST, chest(course, chestId) + "/publish", null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(200);

        ResponseEntity<String> view = send(HttpMethod.GET,
                "/api/market/courses/" + course + "/catalog/chests/" + chestId, null, as("STUDENT", STUDENT));

        assertThat(view.getStatusCode().value()).as("body %s", view.getBody()).isEqualTo(200);
        JsonNode prize = body(view).path("prizes").get(0);
        assertThat(prize.path("reward_kind").asText()).isEqualTo("COINS");
        assertThat(prize.path("coin_amount").asInt()).isEqualTo(30);
        assertThat(prize.path("name").asText()).isEqualTo("30 monedas");
        assertThat(prize.path("configuration").isNull()).isTrue();
    }

    private static List<String> errorFields(ResponseEntity<String> response) {
        List<String> fields = new ArrayList<>();
        read(response).path("errors").forEach(error -> fields.add(error.path("field").asText()));
        return fields;
    }

    private static String coins(int amount) {
        return "{\"reward_kind\": \"COINS\", \"coin_amount\": " + amount + "}";
    }
}
