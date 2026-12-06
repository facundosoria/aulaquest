package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ChestResponseDto: contract names, warnings and list handling (US-12002 T02)")
class ChestResponseDtoTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void serialize_should_useContractNames_and_noCamelCase() {
        String json = mapper.writeValueAsString(response(List.of(shieldPrize()),
                List.of(new ChestWarningDto(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, "Vale más que el cofre", 0, null))));
        JsonNode root = mapper.readTree(json);

        assertThat(root.get("chest_id").asLong()).isEqualTo(5L);
        assertThat(root.get("course_id").asString()).isEqualTo("cohort-a");
        assertThat(root.get("coin_price").asInt()).isEqualTo(100);
        assertThat(root.get("status").asString()).isEqualTo("DRAFT");
        assertThat(root.get("show_probabilities").asBoolean()).isTrue();
        assertThat(root.get("rarity_weights").get("legendary").asInt()).isEqualTo(3);
        assertThat(root.get("purchase_limit").get("max_per_student").asInt()).isEqualTo(2);
        assertThat(root.get("purchase_limit").get("period").asString()).isEqualTo("WEEK");
        assertThat(root.get("version").asLong()).isEqualTo(4L);
        assertThat(root.has("created_at")).isTrue();
        assertThat(root.has("updated_at")).isTrue();
        JsonNode prize = root.get("prizes").get(0);
        assertThat(prize.get("prize_id").asLong()).isEqualTo(11L);
        assertThat(prize.get("reward_kind").asString()).isEqualTo("ITEM");
        assertThat(prize.get("position").asInt()).isZero();
        assertThat(prize.get("rarity").asString()).isEqualTo("RARE");
        assertThat(prize.get("suggested_rarity").asString()).isEqualTo("COMMON");
        assertThat(prize.get("probability").decimalValue()).isEqualByComparingTo("25.00");
        assertThat(prize.get("source_offer_id").asLong()).isEqualTo(7L);
        assertThat(prize.get("item_value").asInt()).isEqualTo(80);
        assertThat(prize.get("item_type").asString()).isEqualTo("SHIELD");
        assertThat(prize.get("name").asString()).isEqualTo("Escudo de bronce");
        assertThat(prize.get("charges").asInt()).isEqualTo(3);
        assertThat(prize.get("applicable_challenges").asString()).isEqualTo("ALL");
        assertThat(prize.has("lives_granted")).isTrue();
        assertThat(prize.has("duration_minutes")).isTrue();
        assertThat(prize.has("consumption_rule")).isTrue();
        assertThat(prize.has("boost_mode")).isTrue();
        JsonNode warning = root.get("warnings").get(0);
        assertThat(warning.get("code").asString()).isEqualTo("PRIZE_WORTH_MORE_THAN_CHEST");
        assertThat(warning.get("message").asString()).isEqualTo("Vale más que el cofre");
        assertThat(warning.get("prize_position").asInt()).isZero();
        assertThat(json).doesNotContain("chestId", "coinPrice", "rarityWeights", "purchaseLimit", "prizeId",
                "suggestedRarity", "itemValue", "itemType", "applicableChallenges", "livesGranted", "prizePosition");
    }

    @Test
    void chestLevelWarning_should_haveNullPosition() {
        JsonNode warning = mapper.readTree(mapper.writeValueAsString(
                new ChestWarningDto(ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE, "Devuelve más de lo que cobra", null, null)));

        assertThat(warning.has("prize_position")).isTrue();
        assertThat(warning.get("prize_position").isNull()).isTrue();
        assertThat(warning.has("rarity")).isTrue();
        assertThat(warning.get("rarity").isNull()).isTrue();
    }

    @Test
    void rarityWarning_should_serializeItsRarity() {
        JsonNode warning = mapper.readTree(mapper.writeValueAsString(new ChestWarningDto(
                ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT, "La rareza Épica tiene peso", null, ChestRarity.EPIC)));

        assertThat(warning.get("rarity").asString()).isEqualTo("EPIC");
    }

    @Test
    void nullLists_should_serializeAsEmpty() {
        JsonNode root = mapper.readTree(mapper.writeValueAsString(response(null, null)));

        assertThat(root.get("prizes").isArray()).isTrue();
        assertThat(root.get("prizes")).isEmpty();
        assertThat(root.get("warnings").isArray()).isTrue();
        assertThat(root.get("warnings")).isEmpty();
    }

    @Test
    void lists_should_beDefensivelyCopied() {
        List<ChestWarningDto> warnings = new ArrayList<>();
        ChestResponseDto dto = response(List.of(), warnings);

        warnings.add(new ChestWarningDto(ChestWarningCode.LIFE_PRIZE_AT_CAP, "Vida en el tope", 0, null));

        assertThat(dto.warnings()).isEmpty();
        assertThatThrownBy(() -> dto.prizes().add(shieldPrize())).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void warningCodes_should_beExactlySix() {
        assertThat(ChestWarningCode.values()).containsExactly(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST,
                ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE, ChestWarningCode.LIFE_PRIZE_AT_CAP,
                ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT, ChestWarningCode.PRIZE_CANNOT_BE_DRAWN,
                ChestWarningCode.OFFER_SOLD_OUT);
    }

    @Test
    void response_should_roundTrip() {
        ChestResponseDto original = response(List.of(shieldPrize()), List.of());

        ChestResponseDto read = mapper.readValue(mapper.writeValueAsString(original), ChestResponseDto.class);

        assertThat(read).isEqualTo(original);
    }

    private static ChestResponseDto response(List<ChestPrizeResponseDto> prizes, List<ChestWarningDto> warnings) {
        return ChestResponseDto.builder()
                .chestId(5L).courseId("cohort-a").name("Cofre de bronce").coinPrice(100)
                .status(ChestStatus.DRAFT).showProbabilities(true)
                .rarityWeights(ChestRarityWeightsDto.defaults())
                .purchaseLimit(new ChestPurchaseLimitDto(2, ChestLimitPeriod.WEEK))
                .prizes(prizes).warnings(warnings)
                .createdAt(LocalDateTime.of(2026, 10, 21, 10, 0)).updatedAt(LocalDateTime.of(2026, 10, 21, 11, 0))
                .version(4L)
                .build();
    }

    private static ChestPrizeResponseDto shieldPrize() {
        return ChestPrizeResponseDto.builder()
                .prizeId(11L).rewardKind(ChestRewardKind.ITEM).position(0)
                .rarity(ChestRarity.RARE).suggestedRarity(ChestRarity.COMMON).probability(new BigDecimal("25.00"))
                .sourceOfferId(7L).itemValue(80).itemType(ItemType.SHIELD).name("Escudo de bronce")
                .charges(3).applicableChallenges(ChallengeApplicability.ALL)
                .build();
    }
}
