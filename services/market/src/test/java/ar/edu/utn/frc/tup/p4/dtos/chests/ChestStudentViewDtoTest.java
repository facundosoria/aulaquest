package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Student chest view DTOs: contract keys, hidden data, optional probability and quota (US-12003 T01)")
class ChestStudentViewDtoTest {

    private static final Set<String> HIDDEN_KEYS = Set.of("rarity_weights", "item_value", "source_offer_id",
            "suggested_rarity", "position", "status", "warnings", "version", "created_by", "created_at",
            "updated_at");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void serialize_should_useExactlyTheContractKeys() {
        JsonNode root = mapper.readTree(mapper.writeValueAsString(view(List.of(shieldPrize()), limit(1))));

        assertThat(fieldNames(root)).containsExactlyInAnyOrder("chest_id", "course_id", "name", "description",
                "coin_price", "show_probabilities", "purchase_limit", "icon_shape", "icon_variant", "prizes");
        assertThat(root.get("chest_id").asLong()).isEqualTo(5L);
        assertThat(root.get("course_id").asString()).isEqualTo("COURSE_PROG4_2026");
        assertThat(root.get("name").asString()).isEqualTo("Cofre de bronce");
        assertThat(root.get("description").asString()).isEqualTo("Premios para empezar");
        assertThat(root.get("coin_price").asInt()).isEqualTo(100);
        assertThat(root.get("show_probabilities").asBoolean()).isTrue();
        assertThat(root.get("prizes")).hasSize(1);
        assertThat(fieldNames(root.get("prizes").get(0))).containsExactlyInAnyOrder("prize_id", "reward_kind",
                "rarity", "probability", "coin_amount", "xp_amount", "item_type", "name", "description",
                "configuration", "icon_shape", "icon_variant");
        assertThat(root.get("prizes").get(0).get("coin_amount").isNull()).isTrue();
        assertThat(root.get("prizes").get(0).get("xp_amount").isNull()).isTrue();
    }

    @Test
    void serialize_should_turnMissingPrizesIntoEmptyArray() {
        JsonNode root = mapper.readTree(mapper.writeValueAsString(view(null, null)));

        assertThat(root.get("prizes").isArray()).isTrue();
        assertThat(root.get("prizes")).isEmpty();
    }

    @Test
    void constructor_should_copyThePrizeList() {
        List<ChestStudentPrizeDto> prizes = new ArrayList<>(List.of(shieldPrize()));
        ChestStudentViewDto dto = view(prizes, null);

        prizes.add(boostPrize());

        assertThat(dto.prizes()).containsExactly(shieldPrize());
    }

    @Test
    void serialize_should_neverExposeProfessorOnlyKeys() {
        JsonNode root = mapper.readTree(mapper.writeValueAsString(view(List.of(shieldPrize(), boostPrize()),
                limit(1))));

        assertThat(allFieldNames(root, new TreeSet<>())).doesNotContainAnyElementsOf(HIDDEN_KEYS);
    }

    @Test
    void serialize_should_sendProbabilityWithTwoDecimals() {
        String json = mapper.writeValueAsString(shieldPrize());
        JsonNode prize = mapper.readTree(json);

        assertThat(prize.get("rarity").asString()).isEqualTo("RARE");
        assertThat(prize.get("probability").isNumber()).isTrue();
        assertThat(json).contains("\"probability\":25.00");
    }

    @Test
    void serialize_should_omitProbabilityKey_when_null() {
        ChestStudentPrizeDto hidden = ChestStudentPrizeDto.builder().prizeId(12L)
                .rewardKind(ChestRewardKind.ITEM).rarity(ChestRarity.EPIC).itemType(ItemType.LIFE)
                .name("Vida extra").build();

        JsonNode prize = mapper.readTree(mapper.writeValueAsString(hidden));

        assertThat(prize.has("probability")).isFalse();
        assertThat(prize.get("rarity").asString()).isEqualTo("EPIC");
        assertThat(prize.has("description")).isTrue();
        assertThat(prize.get("description").isNull()).isTrue();
        assertThat(prize.has("configuration")).isTrue();
    }

    @Test
    void serialize_should_nestTheStoreConfiguration() {
        JsonNode prize = mapper.readTree(mapper.writeValueAsString(boostPrize()));

        assertThat(prize.get("item_type").asString()).isEqualTo("BOOST_XP");
        JsonNode configuration = prize.get("configuration");
        assertThat(configuration.get("multiplier").decimalValue()).isEqualByComparingTo("1.50");
        assertThat(configuration.get("boost_mode").asString()).isEqualTo("TTL");
        assertThat(configuration.get("duration_minutes").asInt()).isEqualTo(60);
        assertThat(configuration.get("effect_summary").asString()).isEqualTo("Multiplica XP x1.5 (Por 1 hora)");
    }

    @Test
    void serialize_should_exposeLimitWithRemainingQuota() {
        JsonNode limit = mapper.readTree(mapper.writeValueAsString(view(List.of(), limit(1)))).get("purchase_limit");

        assertThat(fieldNames(limit)).containsExactlyInAnyOrder("max_per_student", "period", "remaining_in_period");
        assertThat(limit.get("max_per_student").asInt()).isEqualTo(2);
        assertThat(limit.get("period").asString()).isEqualTo("WEEK");
        assertThat(limit.get("remaining_in_period").asInt()).isEqualTo(1);
    }

    @Test
    void constructor_should_clampNegativeRemainingToZero() {
        assertThat(limit(-1).remainingInPeriod()).isZero();
        assertThat(limit(0).remainingInPeriod()).isZero();
        assertThat(limit(null).remainingInPeriod()).isNull();
    }

    @Test
    void constructor_should_capRemainingAtTheMaximum() {
        assertThat(limit(5).remainingInPeriod()).isEqualTo(2);
        assertThat(limit(Integer.MAX_VALUE).remainingInPeriod()).isEqualTo(2);
        assertThat(limit(2).remainingInPeriod()).isEqualTo(2);
        assertThat(new ChestStudentLimitDto(null, ChestLimitPeriod.DAY, 5).remainingInPeriod()).isEqualTo(5);
    }

    @Test
    void serialize_should_padProbabilityToTwoDecimals() {
        assertThat(mapper.writeValueAsString(prizeWithProbability("25"))).contains("\"probability\":25.00");
        assertThat(mapper.writeValueAsString(prizeWithProbability("1E+1"))).contains("\"probability\":10.00");
        assertThat(mapper.writeValueAsString(prizeWithProbability("0.5"))).contains("\"probability\":0.50");
    }

    @Test
    void constructor_should_rejectProbabilityWithMoreThanTwoDecimals() {
        assertThatThrownBy(() -> prizeWithProbability("33.333")).isInstanceOf(ArithmeticException.class);
        assertThat(prizeWithProbability("12.500").probability()).isEqualTo(new BigDecimal("12.50"));
    }

    @Test
    void serialize_should_sendNullLimit_when_noLimit() {
        JsonNode root = mapper.readTree(mapper.writeValueAsString(view(List.of(), null)));

        assertThat(root.has("purchase_limit")).isTrue();
        assertThat(root.get("purchase_limit").isNull()).isTrue();
    }

    private static ChestStudentViewDto view(List<ChestStudentPrizeDto> prizes, ChestStudentLimitDto limit) {
        return ChestStudentViewDto.builder()
                .chestId(5L).courseId("COURSE_PROG4_2026").name("Cofre de bronce")
                .description("Premios para empezar").coinPrice(100).showProbabilities(true)
                .purchaseLimit(limit).prizes(prizes)
                .build();
    }

    private static ChestStudentLimitDto limit(Integer remaining) {
        return new ChestStudentLimitDto(2, ChestLimitPeriod.WEEK, remaining);
    }

    private static ChestStudentPrizeDto shieldPrize() {
        return ChestStudentPrizeDto.builder()
                .prizeId(11L).rewardKind(ChestRewardKind.ITEM).rarity(ChestRarity.RARE)
                .probability(new BigDecimal("25.00")).itemType(ItemType.SHIELD).name("Escudo de bronce")
                .description("Absorbe fallos")
                .configuration(OfferConfigurationDto.builder().charges(3)
                        .applicableChallenges(ChallengeApplicability.ALL).effectSummary("Absorbe 3 fallos").build())
                .build();
    }

    private static ChestStudentPrizeDto prizeWithProbability(String probability) {
        return ChestStudentPrizeDto.builder().prizeId(14L).rewardKind(ChestRewardKind.ITEM)
                .rarity(ChestRarity.COMMON).probability(new BigDecimal(probability)).itemType(ItemType.SHIELD)
                .name("Escudo").build();
    }

    private static ChestStudentPrizeDto boostPrize() {
        return ChestStudentPrizeDto.builder()
                .prizeId(13L).rewardKind(ChestRewardKind.ITEM).rarity(ChestRarity.LEGENDARY)
                .probability(new BigDecimal("3.00")).itemType(ItemType.BOOST_XP).name("Impulso de XP")
                .configuration(OfferConfigurationDto.builder().multiplier(new BigDecimal("1.50"))
                        .boostMode(BoostMode.TTL).durationMinutes(60)
                        .effectSummary("Multiplica XP x1.5 (Por 1 hora)").build())
                .build();
    }

    private static Set<String> fieldNames(JsonNode node) {
        return new TreeSet<>(node.propertyNames());
    }

    private static Set<String> allFieldNames(JsonNode node, Set<String> names) {
        if (node.isObject()) {
            for (String name : node.propertyNames()) {
                names.add(name);
                allFieldNames(node.get(name), names);
            }
        } else if (node.isArray()) {
            node.forEach(child -> allFieldNames(child, names));
        }
        return names;
    }
}
