package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.configs.StrictJsonModule;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ChestRequestDto: defaults, nested wire names and structural validation (US-12002 T02)")
class ChestRequestDtoTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    /** Same Jackson 3 mapper family the HTTP converter uses, with the strict JSON module. */
    private final JsonMapper mapper = JsonMapper.builder().addModule(new StrictJsonModule()).build();

    @BeforeAll
    static void setUpValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void minimalJson_should_applyDefaults() {
        ChestRequestDto dto = mapper.readValue("""
                {"name": "Cofre de bronce", "coin_price": 100, "prizes": [{"source_offer_id": 7}]}
                """, ChestRequestDto.class);

        assertThat(dto.showProbabilities()).isTrue();
        assertThat(dto.rarityWeights()).isEqualTo(new ChestRarityWeightsDto(60, 25, 12, 3));
        assertThat(dto.purchaseLimit()).isNull();
        assertThat(dto.iconShape()).isNull();
        assertThat(dto.iconVariant()).isNull();
        assertThat(dto.version()).isNull();
        assertThat(dto.prizes()).singleElement().satisfies(prize -> {
            assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.ITEM);
            assertThat(prize.sourceOfferId()).isEqualTo(7L);
            assertThat(prize.rarity()).isNull();
        });
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Test
    void fullJson_should_keepValues_with_nestedNames() {
        ChestRequestDto dto = mapper.readValue("""
                {"name": "Cofre de plata", "description": "Premios del parcial", "coin_price": 250,
                 "show_probabilities": false,
                 "rarity_weights": {"common": 50, "rare": 30, "epic": 15, "legendary": 5},
                 "purchase_limit": {"max_per_student": 2, "period": "WEEK"},
                 "icon_shape": 4, "icon_variant": "emerald",
                 "prizes": [{"reward_kind": "ITEM", "source_offer_id": 9, "rarity": "EPIC"}],
                 "version": 3}
                """, ChestRequestDto.class);

        assertThat(dto.iconShape()).isEqualTo(4);
        assertThat(dto.iconVariant()).isEqualTo("emerald");
        assertThat(dto.name()).isEqualTo("Cofre de plata");
        assertThat(dto.description()).isEqualTo("Premios del parcial");
        assertThat(dto.coinPrice()).isEqualTo(250);
        assertThat(dto.showProbabilities()).isFalse();
        assertThat(dto.rarityWeights()).isEqualTo(new ChestRarityWeightsDto(50, 30, 15, 5));
        assertThat(dto.purchaseLimit()).isEqualTo(new ChestPurchaseLimitDto(2, ChestLimitPeriod.WEEK));
        assertThat(dto.prizes()).containsExactly(new ChestPrizeRequestDto(ChestRewardKind.ITEM, 9L, null, ChestRarity.EPIC));
        assertThat(dto.version()).isEqualTo(3L);
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Test
    void serialize_should_useNestedSnakeCaseNames() {
        String json = mapper.writeValueAsString(valid()
                .purchaseLimit(new ChestPurchaseLimitDto(1, ChestLimitPeriod.DAY)).version(0L).build());

        assertThat(json).contains("\"coin_price\"", "\"show_probabilities\"", "\"rarity_weights\"",
                "\"purchase_limit\"", "\"max_per_student\"", "\"source_offer_id\"", "\"reward_kind\"",
                "\"version\"");
        assertThat(json).doesNotContain("coinPrice", "rarityWeights", "purchaseLimit", "sourceOfferId");
    }

    @Test
    void blankNameAndZeroPrice_should_reportBothFields() {
        assertThat(paths(valid().name(" ").coinPrice(0).build())).containsExactlyInAnyOrder("name", "coinPrice");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("structuralViolations")
    void structuralViolation_should_reportField(String field, ChestRequestDto dto) {
        assertThat(paths(dto)).containsExactly(field);
    }

    static Stream<Arguments> structuralViolations() {
        return Stream.of(
                Arguments.of("name", valid().name(null).build()),
                Arguments.of("name", valid().name("x".repeat(51)).build()),
                Arguments.of("description", valid().description("x".repeat(501)).build()),
                Arguments.of("coinPrice", valid().coinPrice(null).build()),
                Arguments.of("coinPrice", valid().coinPrice(-5).build()),
                Arguments.of("coinPrice", valid().coinPrice(1_000_000).build()),
                Arguments.of("prizes", valid().prizes(null).build()),
                Arguments.of("rarityWeights.epic", valid().rarityWeights(new ChestRarityWeightsDto(60, 25, -1, 3)).build()),
                Arguments.of("rarityWeights.legendary",
                        valid().rarityWeights(new ChestRarityWeightsDto(60, 25, 12, null)).build()),
                Arguments.of("purchaseLimit.period", valid().purchaseLimit(new ChestPurchaseLimitDto(2, null)).build()),
                Arguments.of("purchaseLimit.maxPerStudent",
                        valid().purchaseLimit(new ChestPurchaseLimitDto(null, ChestLimitPeriod.DAY)).build()),
                Arguments.of("purchaseLimit.maxPerStudent",
                        valid().purchaseLimit(new ChestPurchaseLimitDto(0, ChestLimitPeriod.DAY)).build()),
                Arguments.of("prizes[0].sourceOfferId",
                        valid().prizes(List.of(new ChestPrizeRequestDto(null, 0L, null, null))).build()),
                Arguments.of("prizes[0].coinAmount", valid().prizes(List.of(
                        new ChestPrizeRequestDto(ChestRewardKind.COINS, null, 0, null))).build()),
                Arguments.of("prizes[0].coinAmount", valid().prizes(List.of(
                        new ChestPrizeRequestDto(ChestRewardKind.COINS, null, 1_000_000, null))).build()),
                Arguments.of("prizes[0].xpAmount", valid().prizes(List.of(
                        new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, ChestRarity.RARE, 0))).build()),
                Arguments.of("prizes[0].xpAmount", valid().prizes(List.of(
                        new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, ChestRarity.RARE, 1_000_000)))
                        .build()),
                Arguments.of("version", valid().version(-1L).build()));
    }

    @Test
    void nameOfFiftyCharacters_should_beValid() {
        assertThat(validator.validate(valid().name("x".repeat(50)).coinPrice(999_999).build())).isEmpty();
    }

    @Test
    void nullPrizeElement_should_beReported_notThrown() {
        List<ChestPrizeRequestDto> prizes = new ArrayList<>(Arrays.asList(prize(1L), null));

        ChestRequestDto dto = valid().prizes(prizes).build();

        assertThat(paths(dto)).singleElement().asString().startsWith("prizes[1]");
    }

    @Test
    void prizesList_should_beDefensivelyCopied() {
        List<ChestPrizeRequestDto> prizes = new ArrayList<>(List.of(prize(1L)));
        ChestRequestDto dto = valid().prizes(prizes).build();

        prizes.add(prize(2L));

        assertThat(dto.prizes()).hasSize(1);
        assertThatThrownBy(() -> dto.prizes().add(prize(3L))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void emptyPrizes_and_createWithoutVersion_should_beStructurallyValid() {
        assertThat(validator.validate(valid().prizes(List.of()).version(null).build())).isEmpty();
    }

    @Test
    void coinsPrizeJson_should_keepItsAmount_andBeValidUpToTheMaximum() {
        ChestRequestDto dto = mapper.readValue("""
                {"name": "Cofre", "coin_price": 100,
                 "prizes": [{"reward_kind": "COINS", "coin_amount": 999999, "rarity": "LEGENDARY"}]}
                """, ChestRequestDto.class);

        assertThat(dto.prizes()).containsExactly(
                new ChestPrizeRequestDto(ChestRewardKind.COINS, null, 999_999, ChestRarity.LEGENDARY));
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Test
    void xpPrizeJson_should_keepItsAmount_andBeValidUpToTheMaximum() {
        ChestRequestDto dto = mapper.readValue("""
                {"name": "Cofre", "coin_price": 100,
                 "prizes": [{"reward_kind": "XP", "xp_amount": 999999, "rarity": "LEGENDARY"}]}
                """, ChestRequestDto.class);

        assertThat(dto.prizes()).containsExactly(
                new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, ChestRarity.LEGENDARY, 999_999));
        assertThat(validator.validate(dto)).isEmpty();
    }

    @Test
    void itemPrize_should_carryNoXpAmount_byDefault() {
        assertThat(new ChestPrizeRequestDto(ChestRewardKind.ITEM, 9L, null, ChestRarity.EPIC).xpAmount()).isNull();
    }

    @Test
    void decimalPrice_should_failDeserialization() {
        assertThatThrownBy(() -> mapper.readValue("""
                {"name": "Cofre", "coin_price": 10.5, "prizes": []}
                """, ChestRequestDto.class))
                .hasMessageContaining("El precio debe ser un número entero");
    }

    @Test
    void businessRules_should_notBeCheckedHere() {
        ChestRequestDto dto = valid()
                .rarityWeights(new ChestRarityWeightsDto(0, 0, 0, 0))
                .prizes(List.of(new ChestPrizeRequestDto(ChestRewardKind.COINS, null, null, null)))
                .build();

        assertThat(validator.validate(dto)).isEmpty();
    }

    /**
     * OpenAPI documents either the kit variants or a free {@code #rrggbb} tint,
     * mirroring {@code CatalogOfferPublishDto}.
     */
    @Test
    void openApi_should_documentTheAcceptedVariants() throws NoSuchFieldException {
        Schema schema = ChestRequestDto.class.getDeclaredField("iconVariant").getAnnotation(Schema.class);

        assertThat(schema.pattern()).isEqualTo("^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$");
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("nonIntegerNumbers")
    void nonIntegerNumber_should_failOnItsField_notBeTruncated(String json, String field) {
        assertThatThrownBy(() -> mapper.readValue(json, ChestRequestDto.class))
                .isInstanceOf(MismatchedInputException.class)
                .satisfies(ex -> assertThat(((MismatchedInputException) ex).getPath())
                        .extracting(ref -> ref.getPropertyName()).contains(field));
    }

    static Stream<Arguments> nonIntegerNumbers() {
        String head = "{\"name\": \"C\", \"coin_price\": 1, ";
        return Stream.of(
                Arguments.of(head + "\"prizes\": [{\"source_offer_id\": 7.9}]}", "source_offer_id"),
                Arguments.of(head + "\"prizes\": [{\"source_offer_id\": \"7\"}]}", "source_offer_id"),
                Arguments.of(head + "\"prizes\": [{\"reward_kind\": \"COINS\", \"coin_amount\": 2.5}]}",
                        "coin_amount"),
                Arguments.of(head + "\"prizes\": [{\"reward_kind\": \"COINS\", \"coin_amount\": \"50\"}]}",
                        "coin_amount"),
                Arguments.of(head + "\"prizes\": [{\"reward_kind\": \"XP\", \"xp_amount\": 2.5}]}",
                        "xp_amount"),
                Arguments.of(head + "\"prizes\": [{\"reward_kind\": \"XP\", \"xp_amount\": \"50\"}]}",
                        "xp_amount"),
                Arguments.of(head + "\"prizes\": [], \"version\": 2.5}", "version"),
                Arguments.of(head + "\"prizes\": [], \"icon_shape\": 2.5}", "icon_shape"),
                Arguments.of(head + "\"prizes\": [], \"icon_shape\": \"2\"}", "icon_shape"),
                Arguments.of(head + "\"prizes\": [], \"rarity_weights\": "
                        + "{\"common\": 60.9, \"rare\": 25, \"epic\": 12, \"legendary\": 3}}", "common"),
                Arguments.of(head + "\"prizes\": [], \"rarity_weights\": "
                        + "{\"common\": \"60\", \"rare\": 25, \"epic\": 12, \"legendary\": 3}}", "common"),
                Arguments.of(head + "\"prizes\": [], \"purchase_limit\": "
                        + "{\"max_per_student\": 1.7, \"period\": \"DAY\"}}", "max_per_student"),
                Arguments.of(head + "\"prizes\": [], \"rarity_weights\": "
                        + "{\"common\": 3000000000, \"rare\": 25, \"epic\": 12, \"legendary\": 3}}", "common"),
                Arguments.of(head + "\"prizes\": [], \"version\": 99999999999999999999}", "version"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("unknownProperties")
    void unknownProperty_should_beRejectedAtEveryLevel(String json, String property) {
        assertThatThrownBy(() -> mapper.readValue(json, ChestRequestDto.class))
                .isInstanceOf(UnrecognizedPropertyException.class)
                .satisfies(ex -> assertThat(((UnrecognizedPropertyException) ex).getPropertyName()).isEqualTo(property));
    }

    static Stream<Arguments> unknownProperties() {
        String head = "{\"name\": \"C\", \"coin_price\": 1, ";
        return Stream.of(
                Arguments.of(head + "\"prizes\": [], \"rarity_weight\": {}}", "rarity_weight"),
                Arguments.of(head + "\"prizes\": [], \"rarity_weights\": "
                        + "{\"common\": 1, \"rare\": 1, \"epic\": 1, \"legendary\": 1, \"mythic\": 1}}", "mythic"),
                Arguments.of(head + "\"prizes\": [], \"purchase_limit\": "
                        + "{\"max_per_student\": 1, \"period\": \"DAY\", \"per\": 1}}", "per"),
                Arguments.of(head + "\"prizes\": [{\"offer_id\": 7, \"kind\": \"COINS\"}]}", "offer_id"));
    }

    @Test
    void weightAboveCap_should_beReported() {
        int over = ChestLimits.MAX_RARITY_WEIGHT + 1;
        int cap = ChestLimits.MAX_RARITY_WEIGHT;

        assertThat(paths(valid().rarityWeights(new ChestRarityWeightsDto(over, 0, 0, 0)).build()))
                .containsExactly("rarityWeights.common");
        assertThat(validator.validate(valid().rarityWeights(new ChestRarityWeightsDto(cap, cap, cap, cap)).build()))
                .isEmpty();
    }

    @Test
    void prizesAboveCap_should_beReported() {
        List<ChestPrizeRequestDto> atCap = IntStream.rangeClosed(1, ChestLimits.MAX_PRIZES)
                .mapToObj(i -> prize((long) i)).toList();
        List<ChestPrizeRequestDto> overCap = new ArrayList<>(atCap);
        overCap.add(prize(1_000L));

        assertThat(validator.validate(valid().prizes(atCap).build())).isEmpty();
        assertThat(paths(valid().prizes(overCap).build())).containsExactly("prizes");
    }

    private Set<String> paths(ChestRequestDto dto) {
        return validator.validate(dto).stream()
                .map(ConstraintViolation::getPropertyPath).map(Object::toString)
                .collect(Collectors.toSet());
    }

    private static ChestPrizeRequestDto prize(Long offerId) {
        return new ChestPrizeRequestDto(null, offerId, null, null);
    }

    private static ChestRequestDto.ChestRequestDtoBuilder valid() {
        return ChestRequestDto.builder().name("Cofre de bronce").coinPrice(100).prizes(List.of(prize(1L)));
    }
}
