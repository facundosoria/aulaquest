package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ChestRules: business validation and suggested rarity (US-12002 T03)")
class ChestRulesTest {

    private final ChestRules rules = new ChestRules();

    @Nested
    @DisplayName("validate")
    class Validate {

        @Test
        void validRequest_should_pass() {
            assertThatCode(() -> rules.validate(request(List.of(item(1L, ChestRarity.COMMON), item(2L, null)))))
                    .doesNotThrowAnyException();
        }

        @Test
        void severalViolations_should_comeTogether_inRequestOrder() {
            ChestRequestDto dto = request(List.of(
                    new ChestPrizeRequestDto(ChestRewardKind.COINS, null, null, null),
                    item(null, ChestRarity.COMMON),
                    new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, null),
                    item(4L, null)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly("prizes[0].coin_amount",
                    "prizes[1].source_offer_id", "prizes[2].rarity", "prizes[2].xp_amount");
            assertThat(errors(dto)).extracting(FieldErrorApi::getCode).containsExactly(
                    MarketErrorCode.VALIDATION_REQUIRED, MarketErrorCode.VALIDATION_REQUIRED,
                    MarketErrorCode.VALIDATION_REQUIRED, MarketErrorCode.VALIDATION_REQUIRED);
        }

        @Test
        void coinsPrizeWithItsAmount_should_pass_nextToItems() {
            assertThatCode(() -> rules.validate(request(List.of(coins(150, ChestRarity.EPIC), item(1L, null)))))
                    .doesNotThrowAnyException();
        }

        @Test
        void coinsPrize_should_carryAnAmount_andNoOffer() {
            ChestRequestDto dto = request(List.of(
                    new ChestPrizeRequestDto(ChestRewardKind.COINS, 7L, null, null),
                    new ChestPrizeRequestDto(ChestRewardKind.COINS, 7L, 50, null)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly(
                    "prizes[0].source_offer_id", "prizes[0].coin_amount", "prizes[1].source_offer_id");
            assertThat(errors(dto)).extracting(FieldErrorApi::getMessage).containsExactly(
                    ChestRules.MSG_COINS_WITH_OFFER, ChestRules.MSG_COIN_AMOUNT_REQUIRED, ChestRules.MSG_COINS_WITH_OFFER);
            assertThat(errors(dto)).extracting(FieldErrorApi::getCode).containsExactly(
                    MarketErrorCode.VALIDATION_INVALID_VALUE, MarketErrorCode.VALIDATION_REQUIRED,
                    MarketErrorCode.VALIDATION_INVALID_VALUE);
        }

        @Test
        void itemPrizeWithAnAmount_should_beRejected_onTheAmount() {
            ChestRequestDto dto = request(List.of(new ChestPrizeRequestDto(ChestRewardKind.ITEM, 1L, 50, null)));

            assertThat(errors(dto)).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo("prizes[0].coin_amount");
                assertThat(error.getMessage()).isEqualTo(ChestRules.MSG_ITEM_WITH_COINS);
                assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
            });
        }

        @Test
        void coinsInARarityWithoutWeight_should_countForTheWeightCheck() {
            ChestRequestDto dto = request(new ChestRarityWeightsDto(10, 0, 0, 0),
                    List.of(coins(50, ChestRarity.LEGENDARY)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly("rarity_weights");
        }

        @Test
        void emptyPrizes_should_beRejected() {
            assertThat(errors(request(List.of()))).extracting(FieldErrorApi::getField).containsExactly("prizes");
            assertThat(errors(request(List.of()))).extracting(FieldErrorApi::getCode)
                    .containsExactly(MarketErrorCode.VALIDATION_REQUIRED);
        }

        @Test
        void xpPrizeWithItsAmountAndRarity_should_pass_nextToItemsAndCoins() {
            assertThatCode(() -> rules.validate(request(List.of(xp(150, ChestRarity.EPIC), coins(50, null),
                    item(1L, null))))).doesNotThrowAnyException();
        }

        @Test
        void xpPrize_should_carryAnAmountAndARarity_andNoOfferNorCoins() {
            ChestRequestDto dto = request(List.of(
                    new ChestPrizeRequestDto(ChestRewardKind.XP, 7L, 50, null, null)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly(
                    "prizes[0].source_offer_id", "prizes[0].coin_amount", "prizes[0].rarity", "prizes[0].xp_amount");
            assertThat(errors(dto)).extracting(FieldErrorApi::getMessage).containsExactly(
                    ChestRules.MSG_XP_WITH_OFFER, ChestRules.MSG_XP_WITH_COINS, ChestRules.MSG_XP_RARITY_REQUIRED,
                    ChestRules.MSG_XP_AMOUNT_REQUIRED);
            assertThat(errors(dto)).extracting(FieldErrorApi::getCode).containsExactly(
                    MarketErrorCode.VALIDATION_INVALID_VALUE, MarketErrorCode.VALIDATION_INVALID_VALUE,
                    MarketErrorCode.VALIDATION_REQUIRED, MarketErrorCode.VALIDATION_REQUIRED);
        }

        @Test
        void xpPrizeWithoutRarity_should_beRejected_onTheRarity() {
            assertThat(errors(request(List.of(xp(150, null))))).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo("prizes[0].rarity");
                assertThat(error.getMessage()).isEqualTo(ChestRules.MSG_XP_RARITY_REQUIRED);
                assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_REQUIRED);
            });
        }

        @Test
        void itemOrCoinsPrizeWithAnXpAmount_should_beRejected_onTheXpAmount() {
            ChestRequestDto dto = request(List.of(
                    new ChestPrizeRequestDto(ChestRewardKind.ITEM, 1L, null, null, 40),
                    new ChestPrizeRequestDto(ChestRewardKind.COINS, null, 50, null, 40)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField)
                    .containsExactly("prizes[0].xp_amount", "prizes[1].xp_amount");
            assertThat(errors(dto)).extracting(FieldErrorApi::getMessage)
                    .containsOnly(ChestRules.MSG_XP_ON_OTHER_KIND);
            assertThat(errors(dto)).extracting(FieldErrorApi::getCode)
                    .containsOnly(MarketErrorCode.VALIDATION_INVALID_VALUE);
        }

        @Test
        void xpInARarityWithoutWeight_should_countForTheWeightCheck() {
            ChestRequestDto dto = request(new ChestRarityWeightsDto(10, 0, 0, 0),
                    List.of(xp(50, ChestRarity.LEGENDARY)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly("rarity_weights");
        }

        @Test
        void weightOnlyOnRaritiesWithoutChosenPrizes_should_beRejected() {
            ChestRequestDto dto = request(new ChestRarityWeightsDto(0, 0, 0, 10),
                    List.of(item(1L, ChestRarity.COMMON), item(2L, ChestRarity.COMMON)));

            assertThat(errors(dto)).extracting(FieldErrorApi::getField).containsExactly("rarity_weights");
        }

        @Test
        void prizeWithoutRarity_should_deferTheWeightCheck() {
            ChestRequestDto dto = request(new ChestRarityWeightsDto(0, 0, 0, 10),
                    List.of(item(1L, ChestRarity.COMMON), item(2L, null)));

            assertThatCode(() -> rules.validate(dto)).doesNotThrowAnyException();
        }

        @Test
        void chosenRaritiesWithWeight_should_pass_and_withoutWeight_should_fail() {
            List<ChestPrizeRequestDto> upperRarities = List.of(item(1L, ChestRarity.RARE),
                    item(2L, ChestRarity.EPIC), item(3L, ChestRarity.LEGENDARY));

            assertThatCode(() -> rules.validate(request(new ChestRarityWeightsDto(0, 0, 0, 1), upperRarities)))
                    .doesNotThrowAnyException();
            assertThat(errors(request(new ChestRarityWeightsDto(100, 0, 0, 0), upperRarities)))
                    .extracting(FieldErrorApi::getField).containsExactly("rarity_weights");
        }

        @Test
        void exception_should_tolerateAMissingList() {
            assertThat(new ChestInvalidParametersException(null).getErrors()).isEmpty();
        }

        @Test
        void exception_should_carryTheDefaultMessage() {
            assertThatThrownBy(() -> rules.validate(request(List.of())))
                    .isInstanceOf(ChestInvalidParametersException.class)
                    .hasMessage(ChestInvalidParametersException.DEFAULT_MESSAGE);
        }

        @ParameterizedTest(name = "shape {0}, variant {1}")
        @CsvSource({"1, default", "6, crimson", "3, azure", "2, amethyst", "4, amber", "5, emerald"})
        void iconInRange_should_pass(int shape, String variant) {
            assertThatCode(() -> rules.validate(icon(shape, variant))).doesNotThrowAnyException();
        }

        @Test
        void absentIcon_should_pass() {
            assertThatCode(() -> rules.validate(icon(null, null))).doesNotThrowAnyException();
        }

        @ParameterizedTest(name = "shape {0}")
        @CsvSource({"0", "7", "-1"})
        void shapeOutOfRange_should_beRejected(int shape) {
            List<FieldErrorApi> errors = errors(icon(shape, null));

            assertThat(errors).extracting(FieldErrorApi::getField).containsExactly(ItemIconRules.FIELD_SHAPE);
            assertThat(errors.get(0).getParams()).containsEntry("max", ItemIcon.CHEST_MAX_SHAPE);
        }

        @Test
        void unknownVariant_should_beRejected() {
            List<FieldErrorApi> errors = errors(icon(null, "gold"));

            assertThat(errors).extracting(FieldErrorApi::getField).containsExactly(ItemIconRules.FIELD_VARIANT);
        }

        @Test
        void freeTint_should_pass() {
            assertThatCode(() -> rules.validate(icon(1, "#a1b2c3"))).doesNotThrowAnyException();
        }

        @ParameterizedTest(name = "tint {0}")
        @CsvSource({"#A1B2C3", "#abc", "a1b2c3"})
        void malformedTint_should_beRejected(String variant) {
            List<FieldErrorApi> errors = errors(icon(null, variant));

            assertThat(errors).extracting(FieldErrorApi::getField).containsExactly(ItemIconRules.FIELD_VARIANT);
        }

        private ChestRequestDto icon(Integer shape, String variant) {
            return ChestRequestDto.builder().name("Cofre").coinPrice(100).iconShape(shape).iconVariant(variant)
                    .prizes(List.of(item(1L, ChestRarity.COMMON))).build();
        }

        private List<FieldErrorApi> errors(ChestRequestDto dto) {
            try {
                rules.validate(dto);
            } catch (ChestInvalidParametersException ex) {
                return ex.getErrors();
            }
            throw new AssertionError("Expected ChestInvalidParametersException");
        }
    }

    @Nested
    @DisplayName("suggestRarity")
    class SuggestRarity {

        @ParameterizedTest(name = "value {0} / price {1} -> {2}")
        @CsvSource({
                "0, 100, COMMON", "99, 100, COMMON", "100, 100, RARE", "149, 100, RARE", "150, 100, EPIC",
                "249, 100, EPIC", "250, 100, LEGENDARY", "999999, 100, LEGENDARY",
                "2, 3, COMMON", "3, 3, RARE", "4, 3, RARE", "5, 3, EPIC", "7, 3, EPIC", "8, 3, LEGENDARY",
                "999999, 999999, RARE", "1, 999999, COMMON"})
        void ratio_should_mapToRarity(int value, int price, ChestRarity expected) {
            assertThat(rules.suggestRarity(value, price)).isEqualTo(expected);
        }

        @Test
        void nonPositivePrice_should_beRejected() {
            assertThatThrownBy(() -> rules.suggestRarity(10, 0)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static ChestPrizeRequestDto item(Long offerId, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, rarity);
    }

    private static ChestPrizeRequestDto coins(int amount, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.COINS, null, amount, rarity);
    }

    private static ChestPrizeRequestDto xp(int amount, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, rarity, amount);
    }

    private static ChestRequestDto request(List<ChestPrizeRequestDto> prizes) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).prizes(prizes).build();
    }

    private static ChestRequestDto request(ChestRarityWeightsDto weights, List<ChestPrizeRequestDto> prizes) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).rarityWeights(weights).prizes(prizes).build();
    }
}
