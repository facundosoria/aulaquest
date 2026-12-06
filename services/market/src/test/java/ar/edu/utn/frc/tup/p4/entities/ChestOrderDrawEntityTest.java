package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Building the stored draw of a chest order (US-12004 T04 / Task #12019).
 */
class ChestOrderDrawEntityTest {

    private static ChestRewardEntity prize() {
        return ChestRewardEntity.builder().id(31L).chestId(7L).rarity(ChestRarity.EPIC).position(2).itemValue(40)
                .itemSnapshot(AuctionItemSnapshot.builder().templateId("TPL-SHIELD").itemName("Escudo épico")
                        .itemType(ItemType.SHIELD).charges(3).iconShape(4).iconVariant("amber").build())
                .build();
    }

    @Test
    @DisplayName("Copies the chest, the prize, the rarity and the configuration with its icon")
    void of_should_copyWhatTheOrderStores() {
        ChestEntity chest = ChestEntity.builder().id(7L).name("Cofre de la semana").build();
        ChestRewardEntity prize = prize();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(55L, chest, new ChestDrawResult(prize, ChestRarity.EPIC));

        assertThat(draw.getId()).isNull();
        assertThat(draw.getOrderId()).isEqualTo(55L);
        assertThat(draw.getChestId()).isEqualTo(7L);
        assertThat(draw.getChestName()).isEqualTo("Cofre de la semana");
        assertThat(draw.getRewardId()).isEqualTo(31L);
        assertThat(draw.getRewardName()).isEqualTo("Escudo épico");
        assertThat(draw.getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(draw.getItemValue()).isEqualTo(40);
        assertThat(draw.getItemSnapshot()).usingRecursiveComparison().isEqualTo(prize.getItemSnapshot());
    }

    @Test
    @DisplayName("DEC-034: a coins prize stores its kind, amount and a name built from the amount, with no copy")
    void of_should_storeTheAmount_ofACoinsPrize() {
        ChestRewardEntity coins = ChestRewardEntity.builder().id(32L).chestId(7L).rewardKind(ChestRewardKind.COINS)
                .rarity(ChestRarity.RARE).position(0).coinAmount(1500).itemValue(1500).build();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(56L, ChestEntity.builder().id(7L).name("Cofre").build(),
                new ChestDrawResult(coins, ChestRarity.RARE));

        assertThat(draw.getRewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(draw.isCoins()).isTrue();
        assertThat(draw.getCoinAmount()).isEqualTo(1500);
        assertThat(draw.getItemValue()).isEqualTo(1500);
        assertThat(draw.getRewardName()).isEqualTo("1.500 monedas");
        assertThat(draw.getRewardId()).isEqualTo(32L);
        assertThat(draw.getItemSnapshot()).isNull();
    }

    @Test
    @DisplayName("DEC-033: an XP prize stores its kind, amount and a name built from the amount, with no copy nor value")
    void of_should_storeTheAmount_ofAnXpPrize() {
        ChestRewardEntity xp = ChestRewardEntity.builder().id(33L).chestId(7L).rewardKind(ChestRewardKind.XP)
                .rarity(ChestRarity.EPIC).position(0).xpAmount(1500).build();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(57L, ChestEntity.builder().id(7L).name("Cofre").build(),
                new ChestDrawResult(xp, ChestRarity.EPIC));

        assertThat(draw.getRewardKind()).isEqualTo(ChestRewardKind.XP);
        assertThat(draw.isXp()).isTrue();
        assertThat(draw.isCoins()).isFalse();
        assertThat(draw.getXpAmount()).isEqualTo(1500);
        assertThat(draw.getCoinAmount()).isNull();
        assertThat(draw.getItemValue()).isNull();
        assertThat(draw.getRewardName()).isEqualTo("1.500 XP");
        assertThat(draw.getRewardId()).isEqualTo(33L);
        assertThat(draw.getItemSnapshot()).isNull();
    }

    @Test
    @DisplayName("An item prize is stored as ITEM, with no amount")
    void of_should_storeAnItem_withoutAmount() {
        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(55L, ChestEntity.builder().id(7L).name("Cofre").build(),
                new ChestDrawResult(prize(), ChestRarity.EPIC));

        assertThat(draw.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(draw.isCoins()).isFalse();
        assertThat(draw.isXp()).isFalse();
        assertThat(draw.getCoinAmount()).isNull();
        assertThat(draw.getXpAmount()).isNull();
    }

    @Test
    @DisplayName("The copy does not share the prize's embedded instance")
    void of_should_notShareTheEmbeddedCopy() {
        ChestRewardEntity prize = prize();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(55L, ChestEntity.builder().id(7L).name("Cofre").build(),
                new ChestDrawResult(prize, ChestRarity.EPIC));

        assertThat(draw.getItemSnapshot()).isNotSameAs(prize.getItemSnapshot());
        assertThat(draw.getItemSnapshot().getCharges()).isEqualTo(3);
    }

    @Test
    @DisplayName("An AI credits prize copies credits_quantity and reports it via getCreditsQuantity")
    void of_should_copyCreditsQuantity_forAiCreditsPrize() {
        ChestRewardEntity creditsPrize = ChestRewardEntity.builder().id(35L).chestId(7L).rarity(ChestRarity.LEGENDARY)
                .position(3).itemValue(200)
                .itemSnapshot(AuctionItemSnapshot.builder().templateId("TPL-AI").itemName("50 Créditos IA")
                        .itemType(ItemType.AI_CREDITS).creditsQuantity(50).iconShape(8).iconVariant("azure").build())
                .build();

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.of(57L, ChestEntity.builder().id(7L).name("Cofre").build(),
                new ChestDrawResult(creditsPrize, ChestRarity.LEGENDARY));

        assertThat(draw.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(draw.getCreditsQuantity()).isEqualTo(50);
        assertThat(draw.getItemSnapshot().getItemType()).isEqualTo(ItemType.AI_CREDITS);
        assertThat(draw.getItemSnapshot().getCreditsQuantity()).isEqualTo(50);
    }
}
