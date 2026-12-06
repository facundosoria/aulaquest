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
 * XP prizes configured by the professor (DEC-031, DEC-033, DEC-035 H6) over
 * real HTTP and the database, with {@code market.chests.xp-prizes.enabled}
 * on. The flag-off answer lives in {@link ChestManageAcceptanceTest}.
 */
@TestPropertySource(properties = "market.chests.xp-prizes.enabled=true")
@DisplayName("DEC-035 H6: premios de XP en los cofres")
class ChestXpPrizeAcceptanceTest extends ChestAcceptanceSupport {

    private static final String STUDENT = "student-xp-viewer";

    @Test
    @DisplayName("un cofre con un ítem y XP se guarda; el XP no tiene valor en monedas, ni rareza sugerida ni avisos")
    void itemAndXp_should_beSaved_withoutValueInCoins() {
        String course = course("xp-create");
        Long shield = shield(course, 40);

        JsonNode chest = body(created(course, chestBody("Cofre", 10, prize(shield), xp(5000, "LEGENDARY"))));

        JsonNode xp = chest.path("prizes").get(1);
        assertThat(xp.path("reward_kind").asText()).isEqualTo("XP");
        assertThat(xp.path("xp_amount").asInt()).isEqualTo(5000);
        assertThat(xp.path("name").asText()).isEqualTo("5.000 XP");
        assertThat(xp.path("rarity").asText()).isEqualTo("LEGENDARY");
        assertThat(xp.path("suggested_rarity").isNull()).isTrue();
        assertThat(xp.path("item_value").isNull()).isTrue();
        assertThat(xp.path("coin_amount").isNull()).isTrue();
        assertThat(xp.path("source_offer_id").isNull()).isTrue();
        assertThat(xp.path("item_type").isNull()).isTrue();
        assertThat(chest.path("prizes").get(0).path("xp_amount").isNull()).isTrue();
        List<String> warnings = new ArrayList<>();
        chest.path("warnings").forEach(warning -> warnings.add(warning.path("code").asText()
                + "@" + warning.path("prize_position").asText()));
        assertThat(warnings).doesNotContain("PRIZE_WORTH_MORE_THAN_CHEST@1");

        List<ChestRewardEntity> stored = prizesOf(id(chest));
        assertThat(stored).extracting(ChestRewardEntity::getRewardKind)
                .containsExactly(ChestRewardKind.ITEM, ChestRewardKind.XP);
        assertThat(stored.get(1).getXpAmount()).isEqualTo(5000);
        assertThat(stored.get(1).getItemValue()).isNull();
        assertThat(stored.get(1).getSourceOfferId()).isNull();
        assertThat(stored.get(1).getItemSnapshot()).isNull();
    }

    @Test
    @DisplayName("editar un borrador rehace sus premios de XP y conserva la copia del ítem")
    void editingADraft_should_rebuildItsXpPrizes() {
        String course = course("xp-edit");
        Long shield = shield(course, 40);
        JsonNode created = body(created(course, chestBody("Cofre", 100, prize(shield), xp(50, "RARE"))));
        List<ChestRewardEntity> before = prizesOf(id(created));

        ResponseEntity<String> edited = send(HttpMethod.PUT, chest(course, id(created)),
                chestBody("Cofre", 100, created.path("version").asLong(), prize(shield), xp(80, "RARE")),
                as(PROFESSOR_ROLE, PROFESSOR));

        assertThat(edited.getStatusCode().value()).as("body %s", edited.getBody()).isEqualTo(200);
        List<ChestRewardEntity> after = prizesOf(id(created));
        assertThat(after).hasSize(2);
        assertThat(after.get(0).getId()).isEqualTo(before.get(0).getId());
        assertThat(after.get(1).getId()).isNotEqualTo(before.get(1).getId());
        assertThat(after.get(1).getXpAmount()).isEqualTo(80);
        assertThat(rewardRepository.findById(before.get(1).getId()).orElseThrow().getDeleted()).isTrue();
    }

    @Test
    @DisplayName("un premio de XP sin rareza responde 400 en la rareza y no se guarda nada")
    void xpWithoutRarity_should_beRejected() {
        String course = course("xp-rarity");

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course), chestBody("Cofre", 100,
                "{\"reward_kind\": \"XP\", \"xp_amount\": 50}"), as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).containsExactly("prizes[0].rarity");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("un premio de XP con oferta responde 400 en la oferta y no se guarda nada")
    void xpWithAnOffer_should_beRejected() {
        String course = course("xp-offer");
        Long shield = shield(course, 40);

        ResponseEntity<String> response = send(HttpMethod.POST, chests(course), chestBody("Cofre", 100,
                "{\"reward_kind\": \"XP\", \"xp_amount\": 50, \"rarity\": \"RARE\", \"source_offer_id\": "
                        + shield + "}"), as(PROFESSOR_ROLE, PROFESSOR));

        assertProblem(response, 400, "chest-invalid-parameters");
        assertThat(errorFields(response)).containsExactly("prizes[0].source_offer_id");
        assertThat(chestsOf(course)).isEmpty();
    }

    @Test
    @DisplayName("el alumno ve el premio de XP con su cantidad y sin configuración de ítem")
    void student_should_seeTheXpPrize() {
        String course = course("xp-student");
        long chestId = id(body(created(course, chestBody("Cofre", 100, xp(30, "COMMON")))));
        assertThat(send(HttpMethod.POST, chest(course, chestId) + "/publish", null, as(PROFESSOR_ROLE, PROFESSOR))
                .getStatusCode().value()).isEqualTo(200);

        ResponseEntity<String> view = send(HttpMethod.GET,
                "/api/market/courses/" + course + "/catalog/chests/" + chestId, null, as("STUDENT", STUDENT));

        assertThat(view.getStatusCode().value()).as("body %s", view.getBody()).isEqualTo(200);
        JsonNode prize = body(view).path("prizes").get(0);
        assertThat(prize.path("reward_kind").asText()).isEqualTo("XP");
        assertThat(prize.path("xp_amount").asInt()).isEqualTo(30);
        assertThat(prize.path("name").asText()).isEqualTo("30 XP");
        assertThat(prize.path("configuration").isNull()).isTrue();
    }

    private static List<String> errorFields(ResponseEntity<String> response) {
        List<String> fields = new ArrayList<>();
        read(response).path("errors").forEach(error -> fields.add(error.path("field").asText()));
        return fields;
    }

    private static String xp(int amount, String rarity) {
        return "{\"reward_kind\": \"XP\", \"xp_amount\": " + amount + ", \"rarity\": \"" + rarity + "\"}";
    }
}
