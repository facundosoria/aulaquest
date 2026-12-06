package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RobotSkins: skin <-> template mapping and the single source of the default prices")
class RobotSkinsTest {

    private static final Path SEED = Path.of("src/main/resources/seed/base-templates.json");
    private static final Path MIGRATION = Path.of("src/main/resources/db/migration/V60__robot_skin_item_type.sql");

    @Test
    @DisplayName("The three paid skins map to their template and back")
    void mapsSkinsAndTemplates() {
        assertThat(RobotSkins.templateIdOfSkin("ROBOT_SKIN_RED")).contains("tpl-skin-robot-red");
        assertThat(RobotSkins.templateIdOfSkin("ROBOT_SKIN_SILVER")).contains("tpl-skin-robot-silver");
        assertThat(RobotSkins.templateIdOfSkin("ROBOT_SKIN_GOLD")).contains("tpl-skin-robot-gold");
        assertThat(RobotSkins.skinIdOfTemplate("tpl-skin-robot-red")).contains("ROBOT_SKIN_RED");
        assertThat(RobotSkins.skinIdOfTemplate("tpl-skin-robot-silver")).contains("ROBOT_SKIN_SILVER");
        assertThat(RobotSkins.skinIdOfTemplate("tpl-skin-robot-gold")).contains("ROBOT_SKIN_GOLD");
    }

    @Test
    @DisplayName("The free blue skin and any other template are not items")
    void unknownValuesAreEmpty() {
        assertThat(RobotSkins.templateIdOfSkin("ROBOT_SKIN_BLUE")).isEmpty();
        assertThat(RobotSkins.templateIdOfSkin(null)).isEmpty();
        assertThat(RobotSkins.skinIdOfTemplate("tpl-shield-base")).isEmpty();
        assertThat(RobotSkins.skinIdOfTemplate(null)).isEmpty();
    }

    @Test
    @DisplayName("Only a ROBOT_SKIN offer carries a skin id in the DTOs")
    void skinIdOfOfferOnlyForSkinOffers() {
        assertThat(RobotSkins.skinIdOfOffer(ItemType.ROBOT_SKIN, "tpl-skin-robot-gold")).isEqualTo("ROBOT_SKIN_GOLD");
        assertThat(RobotSkins.skinIdOfOffer(ItemType.SHIELD, "tpl-skin-robot-gold")).isNull();
        assertThat(RobotSkins.skinIdOfOffer(ItemType.ROBOT_SKIN, "tpl-unknown")).isNull();
    }

    @Test
    @DisplayName("Default prices go from the cheapest to the most expensive: red < silver < gold")
    void pricesAreOrdered() {
        List<Integer> prices = RobotSkins.ALL.stream().map(RobotSkins.Skin::defaultPrice).toList();
        assertThat(prices).containsExactly(150, 400, 900).isSorted();
    }

    @Test
    @DisplayName("seed/base-templates.json carries the same templates, icons and prices as RobotSkins")
    void seedMatchesConstants() throws IOException {
        JsonNode seed = new ObjectMapper().readTree(Files.readString(SEED, StandardCharsets.UTF_8));
        for (RobotSkins.Skin skin : RobotSkins.ALL) {
            JsonNode template = find(seed, skin.templateId());
            assertThat(template).as(skin.templateId()).isNotNull();
            assertThat(template.get("itemType").asString()).isEqualTo("ROBOT_SKIN");
            assertThat(template.get("icon").asString()).isEqualTo(skin.icon());
            assertThat(template.get("defaultCoinPrice").asInt()).isEqualTo(skin.defaultPrice());
            assertThat(template.get("defaultUsableInExams").asBoolean()).isFalse();
        }
    }

    @Test
    @DisplayName("V60 inserts the same templates, icons and prices as RobotSkins")
    void migrationMatchesConstants() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        List<String> missing = new ArrayList<>();
        for (RobotSkins.Skin skin : RobotSkins.ALL) {
            String row = "'" + skin.templateId() + "', 'ROBOT_SKIN'";
            String tail = "'" + skin.icon() + "', " + skin.defaultPrice() + ", false, true, false";
            if (!sql.contains(row) || !sql.contains(tail)) {
                missing.add(skin.templateId());
            }
        }
        assertThat(missing).as("templates whose V60 row diverges from RobotSkins").isEmpty();
    }

    private static JsonNode find(JsonNode seed, String templateId) {
        for (JsonNode node : seed) {
            if (templateId.equals(node.get("templateId").asString())) {
                return node;
            }
        }
        return null;
    }
}
