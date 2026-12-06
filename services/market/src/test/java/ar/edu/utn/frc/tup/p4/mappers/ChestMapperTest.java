package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPurchaseLimitDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ChestRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestMapper: management response with suggested rarity, probabilities and warnings (US-12002 T05)")
class ChestMapperTest {

    private final ChestMapper mapper = new ChestMapper(new ChestRules());

    @Test
    void chest_should_mapEveryField() {
        ChestEntity chest = chest(100);
        chest.setMaxPerStudent(2);
        chest.setLimitPeriod(ChestLimitPeriod.WEEK);
        chest.setIconShape(3);
        chest.setIconVariant("azure");

        ChestResponseDto dto = mapper.toDto(chest, List.of(), new ChestEvaluation(List.of(), List.of()), List.of());

        assertThat(dto.iconShape()).isEqualTo(3);
        assertThat(dto.iconVariant()).isEqualTo("azure");
        assertThat(dto.chestId()).isEqualTo(5L);
        assertThat(dto.courseId()).isEqualTo("cohort-a");
        assertThat(dto.name()).isEqualTo("Cofre de bronce");
        assertThat(dto.description()).isEqualTo("Para el parcial");
        assertThat(dto.coinPrice()).isEqualTo(100);
        assertThat(dto.status()).isEqualTo(ChestStatus.PUBLISHED);
        assertThat(dto.showProbabilities()).isFalse();
        assertThat(dto.rarityWeights()).isEqualTo(new ChestRarityWeightsDto(50, 30, 15, 5));
        assertThat(dto.purchaseLimit()).isEqualTo(new ChestPurchaseLimitDto(2, ChestLimitPeriod.WEEK));
        assertThat(dto.version()).isEqualTo(4L);
    }

    @Test
    void chestWithoutLimit_should_haveNoPurchaseLimit() {
        ChestResponseDto dto = mapper.toDto(chest(100), List.of(), new ChestEvaluation(List.of(), List.of()),
                List.of());

        assertThat(dto.purchaseLimit()).isNull();
    }

    @Test
    void prizes_should_carryCopy_storedRarity_suggestedRarityWithCurrentPrice_andProbability() {
        ChestRewardEntity shield = shield(0, ChestRarity.LEGENDARY, 120);

        ChestResponseDto dto = mapper.toDto(chest(200), List.of(shield),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of()), List.of());

        ChestPrizeResponseDto prize = dto.prizes().get(0);
        assertThat(prize.prizeId()).isEqualTo(11L);
        assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(prize.position()).isZero();
        assertThat(prize.rarity()).isEqualTo(ChestRarity.LEGENDARY);
        assertThat(prize.suggestedRarity()).isEqualTo(ChestRarity.COMMON);
        assertThat(prize.probability()).isEqualByComparingTo("100.00");
        assertThat(prize.sourceOfferId()).isEqualTo(7L);
        assertThat(prize.itemValue()).isEqualTo(120);
        assertThat(prize.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(prize.name()).isEqualTo("Escudo");
        assertThat(prize.description()).isEqualTo("Protege");
        assertThat(prize.charges()).isEqualTo(3);
        assertThat(prize.applicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(prize.iconShape()).isEqualTo(3);
        assertThat(prize.iconVariant()).isEqualTo("amethyst");
    }

    @Test
    void xpPrize_should_carryItsAmount_aName_andNoValueNorSuggestedRarity() {
        ChestRewardEntity xp = ChestRewardEntity.builder().id(15L).chestId(5L).position(0)
                .rewardKind(ChestRewardKind.XP).rarity(ChestRarity.LEGENDARY).xpAmount(1500).build();

        ChestResponseDto dto = mapper.toDto(chest(1000), List.of(xp),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of()), List.of());

        var prize = dto.prizes().get(0);
        assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.XP);
        assertThat(prize.xpAmount()).isEqualTo(1500);
        assertThat(prize.name()).isEqualTo("1.500 XP");
        assertThat(prize.rarity()).isEqualTo(ChestRarity.LEGENDARY);
        assertThat(prize.suggestedRarity()).isNull();
        assertThat(prize.itemValue()).isNull();
        assertThat(prize.coinAmount()).isNull();
        assertThat(prize.probability()).isEqualTo(new BigDecimal("100.00"));
        assertThat(prize.sourceOfferId()).isNull();
        assertThat(prize.itemType()).isNull();
        assertThat(prize.iconShape()).isNull();
    }

    @Test
    void coinsPrize_should_carryItsAmount_aName_andNoItemFields() {
        ChestRewardEntity coins = ChestRewardEntity.builder().id(13L).chestId(5L).position(0)
                .rewardKind(ChestRewardKind.COINS).rarity(ChestRarity.EPIC).coinAmount(1500).itemValue(1500).build();

        ChestResponseDto dto = mapper.toDto(chest(1000), List.of(coins),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of()), List.of());

        var prize = dto.prizes().get(0);
        assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(prize.coinAmount()).isEqualTo(1500);
        assertThat(prize.itemValue()).isEqualTo(1500);
        assertThat(prize.name()).isEqualTo("1.500 monedas");
        assertThat(prize.suggestedRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(prize.probability()).isEqualTo(new BigDecimal("100.00"));
        assertThat(prize.sourceOfferId()).isNull();
        assertThat(prize.itemType()).isNull();
        assertThat(prize.iconShape()).isNull();
    }

    @Test
    void life_should_carryLivesGranted() {
        ChestRewardEntity life = ChestRewardEntity.builder().id(12L).chestId(5L).position(0)
                .rarity(ChestRarity.RARE).sourceOfferId(8L).itemValue(100)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Vida").itemType(ItemType.LIFE).livesGranted(1)
                        .build()).build();

        ChestResponseDto dto = mapper.toDto(chest(100), List.of(life),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of()), List.of());

        assertThat(dto.prizes().get(0).livesGranted()).isEqualTo(1);
        assertThat(dto.prizes().get(0).suggestedRarity()).isEqualTo(ChestRarity.RARE);
    }

    @Test
    void aiCredits_should_carryCreditsQuantity() {
        ChestRewardEntity credits = ChestRewardEntity.builder().id(14L).chestId(5L).position(0)
                .rarity(ChestRarity.EPIC).sourceOfferId(9L).itemValue(200)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Créditos IA").itemType(ItemType.AI_CREDITS)
                        .creditsQuantity(50).build()).build();

        ChestResponseDto dto = mapper.toDto(chest(200), List.of(credits),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of()), List.of());

        assertThat(dto.prizes().get(0).creditsQuantity()).isEqualTo(50);
        assertThat(dto.prizes().get(0).itemType()).isEqualTo(ItemType.AI_CREDITS);
    }

    @Test
    void warnings_should_listResolutionWarningsFirst() {
        ChestWarningDto soldOut = new ChestWarningDto(ChestWarningCode.OFFER_SOLD_OUT, "agotada", 0, null);
        ChestWarningDto worthMore = new ChestWarningDto(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, "vale más", 0,
                null);

        ChestResponseDto dto = mapper.toDto(chest(100), List.of(shield(0, ChestRarity.RARE, 150)),
                new ChestEvaluation(List.of(new BigDecimal("100.00")), List.of(worthMore)), List.of(soldOut));

        assertThat(dto.warnings()).containsExactly(soldOut, worthMore);
    }

    private static ChestEntity chest(int price) {
        return ChestEntity.builder().id(5L).courseId("cohort-a").createdBy("prof-1").name("Cofre de bronce")
                .description("Para el parcial").coinPrice(price).status(ChestStatus.PUBLISHED).weightCommon(50)
                .weightRare(30).weightEpic(15).weightLegendary(5).showProbabilities(Boolean.FALSE).version(4L)
                .build();
    }

    private static ChestRewardEntity shield(int position, ChestRarity rarity, int value) {
        return ChestRewardEntity.builder().id(11L).chestId(5L).position(position).rarity(rarity).sourceOfferId(7L)
                .itemValue(value).itemSnapshot(AuctionItemSnapshot.builder().itemName("Escudo")
                        .itemDescription("Protege").itemType(ItemType.SHIELD).charges(3)
                        .applicableChallenges(ChallengeApplicability.ALL).iconShape(3).iconVariant("amethyst")
                        .build()).build();
    }
}
