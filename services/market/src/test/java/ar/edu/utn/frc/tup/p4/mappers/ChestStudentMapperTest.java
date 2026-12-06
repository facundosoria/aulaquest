package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentLimitDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentPrizeDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestStudentMapper: student view from the chest and its frozen prize copies (US-12003 T02)")
class ChestStudentMapperTest {

    private final OfferConfigurationMapper configurationMapper = new OfferConfigurationMapper();

    private final ChestStudentMapper mapper = new ChestStudentMapper(configurationMapper);

    @Test
    void chest_should_mapEveryField_withTheQuota() {
        ChestEntity chest = chest(true);
        chest.setMaxPerStudent(2);
        chest.setLimitPeriod(ChestLimitPeriod.WEEK);
        chest.setIconShape(5);
        chest.setIconVariant("crimson");

        ChestStudentViewDto view = mapper.toView(chest, List.of(), List.of(), 1);

        assertThat(view.iconShape()).isEqualTo(5);
        assertThat(view.iconVariant()).isEqualTo("crimson");
        assertThat(view.chestId()).isEqualTo(5L);
        assertThat(view.courseId()).isEqualTo("cohort-a");
        assertThat(view.name()).isEqualTo("Cofre de bronce");
        assertThat(view.description()).isEqualTo("Para el parcial");
        assertThat(view.coinPrice()).isEqualTo(100);
        assertThat(view.showProbabilities()).isTrue();
        assertThat(view.purchaseLimit()).isEqualTo(new ChestStudentLimitDto(2, ChestLimitPeriod.WEEK, 1));
        assertThat(view.prizes()).isEmpty();
    }

    @Test
    void chestWithoutLimit_should_haveNoPurchaseLimit() {
        assertThat(mapper.toView(chest(true), List.of(), List.of(), null).purchaseLimit()).isNull();
    }

    @Test
    void prizes_should_comeFromTheCopy_withTheStoreConfiguration_and_theirProbability() {
        ChestRewardEntity shield = shield(0, ChestRarity.RARE);
        ChestRewardEntity life = life(1);

        ChestStudentViewDto view = mapper.toView(chest(true), List.of(shield, life),
                List.of(new BigDecimal("70.00"), new BigDecimal("30.00")), null);

        assertThat(view.prizes()).hasSize(2);
        ChestStudentPrizeDto first = view.prizes().get(0);
        assertThat(first.prizeId()).isEqualTo(10L);
        assertThat(first.rewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(first.rarity()).isEqualTo(ChestRarity.RARE);
        assertThat(first.probability()).isEqualTo(new BigDecimal("70.00"));
        assertThat(first.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(first.name()).isEqualTo("Escudo de bronce");
        assertThat(first.description()).isEqualTo("Absorbe fallos");
        assertThat(first.iconShape()).isEqualTo(3);
        assertThat(first.iconVariant()).isEqualTo("amethyst");
        assertThat(first.configuration()).isEqualTo(configurationMapper.toDto(shield.getItemSnapshot()));
        assertThat(first.configuration().getEffectSummary()).isEqualTo("Absorbe hasta 3 fallos (Todos los desafíos)");
        assertThat(view.prizes().get(1).configuration().getLivesGranted()).isEqualTo(2);
        assertThat(view.prizes().get(1).probability()).isEqualTo(new BigDecimal("30.00"));
    }

    @Test
    void xpPrize_should_carryItsAmount_andNoConfiguration() {
        ChestRewardEntity xp = ChestRewardEntity.builder().id(16L).chestId(5L).position(0)
                .rewardKind(ChestRewardKind.XP).rarity(ChestRarity.RARE).xpAmount(150).build();

        ChestStudentViewDto view = mapper.toView(chest(true), List.of(xp), List.of(new BigDecimal("100.00")), null);

        ChestStudentPrizeDto prize = view.prizes().get(0);
        assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.XP);
        assertThat(prize.xpAmount()).isEqualTo(150);
        assertThat(prize.coinAmount()).isNull();
        assertThat(prize.name()).isEqualTo("150 XP");
        assertThat(prize.itemType()).isNull();
        assertThat(prize.configuration()).isNull();
    }

    @Test
    void coinsPrize_should_carryItsAmount_andNoConfiguration() {
        ChestRewardEntity coins = ChestRewardEntity.builder().id(14L).chestId(5L).position(0)
                .rewardKind(ChestRewardKind.COINS).rarity(ChestRarity.COMMON).coinAmount(1).itemValue(1).build();

        ChestStudentViewDto view = mapper.toView(chest(true), List.of(coins), List.of(new BigDecimal("100.00")), null);

        ChestStudentPrizeDto prize = view.prizes().get(0);
        assertThat(prize.rewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(prize.coinAmount()).isEqualTo(1);
        assertThat(prize.name()).isEqualTo("1 moneda");
        assertThat(prize.probability()).isEqualTo(new BigDecimal("100.00"));
        assertThat(prize.itemType()).isNull();
        assertThat(prize.configuration()).isNull();
    }

    @Test
    void aiCreditsPrize_should_exposeCreditsQuantityInConfiguration() {
        ChestRewardEntity credits = ChestRewardEntity.builder().id(15L).chestId(5L).position(0)
                .rarity(ChestRarity.EPIC).sourceOfferId(9L).itemValue(200)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Créditos IA").itemType(ItemType.AI_CREDITS)
                        .creditsQuantity(50).build()).build();

        ChestStudentViewDto view = mapper.toView(chest(true), List.of(credits), List.of(new BigDecimal("100.00")), null);

        ChestStudentPrizeDto prize = view.prizes().get(0);
        assertThat(prize.itemType()).isEqualTo(ItemType.AI_CREDITS);
        assertThat(prize.configuration()).isNotNull();
        assertThat(prize.configuration().getCreditsQuantity()).isEqualTo(50);
        assertThat(prize.configuration().getEffectSummary()).isEqualTo("50 créditos de IA");
    }

    @Test
    void switchOff_should_dropEveryProbability_andKeepTheRarity() {
        ChestStudentViewDto view = mapper.toView(chest(false), List.of(shield(0, ChestRarity.EPIC)),
                List.of(new BigDecimal("100.00")), null);

        assertThat(view.showProbabilities()).isFalse();
        assertThat(view.prizes()).singleElement().satisfies(prize -> {
            assertThat(prize.probability()).isNull();
            assertThat(prize.rarity()).isEqualTo(ChestRarity.EPIC);
        });
    }

    @Test
    void prizeThatCannotBeDrawn_should_beLeftOut_withTheSwitchOnOrOff() {
        List<ChestRewardEntity> prizes = List.of(shield(0, ChestRarity.COMMON), shield(1, ChestRarity.LEGENDARY),
                shield(2, ChestRarity.RARE));
        List<BigDecimal> probabilities = List.of(new BigDecimal("70.00"), new BigDecimal("0.00"),
                new BigDecimal("30.00"));

        ChestStudentViewDto shown = mapper.toView(chest(true), prizes, probabilities, null);
        ChestStudentViewDto hidden = mapper.toView(chest(false), prizes, probabilities, null);

        assertThat(shown.prizes()).extracting(ChestStudentPrizeDto::prizeId).containsExactly(10L, 12L);
        assertThat(shown.prizes()).extracting(ChestStudentPrizeDto::probability)
                .containsExactly(new BigDecimal("70.00"), new BigDecimal("30.00"));
        assertThat(hidden.prizes()).extracting(ChestStudentPrizeDto::prizeId).containsExactly(10L, 12L);
    }

    private static ChestEntity chest(boolean showProbabilities) {
        return ChestEntity.builder().id(5L).courseId("cohort-a").createdBy("professor-a").name("Cofre de bronce")
                .description("Para el parcial").coinPrice(100).status(ChestStatus.PUBLISHED)
                .showProbabilities(showProbabilities).build();
    }

    private static ChestRewardEntity shield(int position, ChestRarity rarity) {
        return ChestRewardEntity.builder().id(10L + position).chestId(5L).position(position).rarity(rarity)
                .rewardKind(ChestRewardKind.ITEM).sourceOfferId(100L).itemValue(80)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD).itemName("Escudo de bronce")
                        .itemDescription("Absorbe fallos").charges(3).applicableChallenges(ChallengeApplicability.ALL)
                        .iconShape(3).iconVariant("amethyst")
                        .build())
                .build();
    }

    private static ChestRewardEntity life(int position) {
        return ChestRewardEntity.builder().id(10L + position).chestId(5L).position(position)
                .rarity(ChestRarity.COMMON).rewardKind(ChestRewardKind.ITEM).sourceOfferId(101L).itemValue(50)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.LIFE).itemName("Vida")
                        .livesGranted(2).build())
                .build();
    }
}
