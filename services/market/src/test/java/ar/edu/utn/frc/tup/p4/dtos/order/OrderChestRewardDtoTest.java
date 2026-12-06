package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Serialization and contract tests for {@link OrderChestRewardDto} and order read models.
 */
@DisplayName("OrderChestRewardDto wire contract and order DTO integration")
class OrderChestRewardDtoTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void serialize_should_useSnakeCase_and_roundTripAllFields() {
        OrderChestRewardDto dto = OrderChestRewardDto.builder()
                .rewardId(10L)
                .chestId(5L)
                .chestName("Cofre Mágico")
                .rewardName("Poción de XP")
                .rarity(ChestRarity.EPIC)
                .itemType(ItemType.BOOST_XP)
                .itemValue(120)
                .charges(5)
                .applicableChallenges(ChallengeApplicability.ALL)
                .multiplier(new BigDecimal("2.50"))
                .boostMode(BoostMode.PER_EXAM)
                .durationMinutes(60)
                .attempts(3)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .livesGranted(2)
                .creditsQuantity(50)
                .iconShape(4)
                .iconVariant("azure")
                .build();

        String json = mapper.writeValueAsString(dto);
        JsonNode root = mapper.readTree(json);

        assertThat(root.get("reward_id").asLong()).isEqualTo(10L);
        assertThat(root.get("chest_id").asLong()).isEqualTo(5L);
        assertThat(root.get("chest_name").asString()).isEqualTo("Cofre Mágico");
        assertThat(root.get("reward_name").asString()).isEqualTo("Poción de XP");
        assertThat(root.get("rarity").asString()).isEqualTo("EPIC");
        assertThat(root.get("item_type").asString()).isEqualTo("BOOST_XP");
        assertThat(root.get("item_value").asInt()).isEqualTo(120);
        assertThat(root.get("charges").asInt()).isEqualTo(5);
        assertThat(root.get("applicable_challenges").asString()).isEqualTo("ALL");
        assertThat(root.get("multiplier").decimalValue()).isEqualByComparingTo("2.50");
        assertThat(root.get("boost_mode").asString()).isEqualTo("PER_EXAM");
        assertThat(root.get("duration_minutes").asInt()).isEqualTo(60);
        assertThat(root.get("attempts").asInt()).isEqualTo(3);
        assertThat(root.get("consumption_rule").asString()).isEqualTo("ALWAYS_CONSUME");
        assertThat(root.get("lives_granted").asInt()).isEqualTo(2);
        assertThat(root.get("credits_quantity").asInt()).isEqualTo(50);
        assertThat(root.get("icon_shape").asInt()).isEqualTo(4);
        assertThat(root.get("icon_variant").asString()).isEqualTo("azure");
    }

    @Test
    void fromEntity_should_mapFieldsCorrectly() {
        AuctionItemSnapshot snapshot = AuctionItemSnapshot.builder()
                .itemName("Escudo legendario")
                .itemType(ItemType.SHIELD)
                .charges(10)
                .creditsQuantity(50)
                .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY)
                .iconShape(4)
                .iconVariant("azure")
                .build();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.builder()
                .rewardId(99L)
                .chestId(42L)
                .chestName("Cofre de Oro")
                .rewardName("Escudo legendario")
                .rarity(ChestRarity.LEGENDARY)
                .itemValue(500)
                .itemSnapshot(snapshot)
                .build();

        OrderChestRewardDto dto = OrderChestRewardDto.fromEntity(draw);

        assertThat(dto.getRewardId()).isEqualTo(99L);
        assertThat(dto.getChestId()).isEqualTo(42L);
        assertThat(dto.getChestName()).isEqualTo("Cofre de Oro");
        assertThat(dto.getRewardName()).isEqualTo("Escudo legendario");
        assertThat(dto.getRarity()).isEqualTo(ChestRarity.LEGENDARY);
        assertThat(dto.getItemValue()).isEqualTo(500);
        assertThat(dto.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(dto.getCreditsQuantity()).isEqualTo(50);
        assertThat(dto.getCharges()).isEqualTo(10);
        assertThat(dto.getApplicableChallenges()).isEqualTo(ChallengeApplicability.THEORETICAL_ONLY);
        assertThat(dto.getIconShape()).isEqualTo(4);
        assertThat(dto.getIconVariant()).isEqualTo("azure");
    }

    @Test
    void orderDetailDto_should_exposeChestFields_inSnakeCase() {
        OrderChestRewardDto prize = OrderChestRewardDto.builder()
                .rewardId(1L)
                .chestId(10L)
                .rewardName("Premio")
                .rarity(ChestRarity.COMMON)
                .build();

        OrderDetailDto detail = OrderDetailDto.builder()
                .orderId(123L)
                .orderKind(OrderKind.CHEST)
                .chestId(10L)
                .drawnPrize(prize)
                .build();

        String json = mapper.writeValueAsString(detail);
        JsonNode root = mapper.readTree(json);

        assertThat(root.get("order_kind").asString()).isEqualTo("CHEST");
        assertThat(root.get("chest_id").asLong()).isEqualTo(10L);
        assertThat(root.has("drawn_prize")).isTrue();
        assertThat(root.get("drawn_prize").get("reward_id").asLong()).isEqualTo(1L);
    }

    @Test
    void orderStatusEventDto_should_exposeChestFields_inSnakeCase() {
        OrderChestRewardDto prize = OrderChestRewardDto.builder()
                .rewardId(2L)
                .chestId(20L)
                .rewardName("Premio Evento")
                .rarity(ChestRarity.RARE)
                .build();

        OrderStatusEventDto event = OrderStatusEventDto.builder()
                .orderId("456")
                .orderKind(OrderKind.CHEST)
                .chestId(20L)
                .drawnPrize(prize)
                .build();

        String json = mapper.writeValueAsString(event);
        JsonNode root = mapper.readTree(json);

        assertThat(root.get("order_kind").asString()).isEqualTo("CHEST");
        assertThat(root.get("chest_id").asLong()).isEqualTo(20L);
        assertThat(root.has("drawn_prize")).isTrue();
        assertThat(root.get("drawn_prize").get("reward_id").asLong()).isEqualTo(2L);
    }
}
