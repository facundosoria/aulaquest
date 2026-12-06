package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeMerge;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestPrizeMerger: requested prizes keep the stored copy of their offer (US-12002 T05, DEC-032)")
class ChestPrizeMergerTest {

    private final ChestPrizeMerger merger = new ChestPrizeMerger();

    @Test
    void sameList_should_keepEveryStoredPrize() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity life = stored(12L, 8L, 1, ChestRarity.RARE);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, ChestRarity.COMMON), prize(8L, ChestRarity.RARE)),
                List.of(shield, life));

        assertThat(merge.kept()).containsExactly(shield, life);
        assertThat(merge.toResolve()).isEmpty();
        assertThat(merge.removed()).isEmpty();
        assertThat(shield.getDeleted()).isFalse();
    }

    @Test
    void reorder_should_keepCopiesAndSwapPositions() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity life = stored(12L, 8L, 1, ChestRarity.RARE);

        ChestPrizeMerge merge = merger.merge(List.of(prize(8L, null), prize(7L, null)), List.of(shield, life));

        assertThat(merge.kept()).containsExactly(life, shield);
        assertThat(life.getPosition()).isZero();
        assertThat(shield.getPosition()).isEqualTo(1);
        assertThat(merge.toResolve()).isEmpty();
    }

    @Test
    void requestedRarity_should_replaceTheStoredOne_andEmptyRarityClearsIt() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity life = stored(12L, 8L, 1, ChestRarity.RARE);

        merger.merge(List.of(prize(7L, ChestRarity.EPIC), prize(8L, null)), List.of(shield, life));

        assertThat(shield.getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(life.getRarity()).isNull();
    }

    @Test
    void removedAndAdded_should_markTheRemovedDeleted_andResolveOnlyTheNewIndex() {
        ChestRewardEntity shieldA = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity shieldB = stored(12L, 9L, 1, ChestRarity.RARE);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null), prize(8L, null)), List.of(shieldA, shieldB));

        assertThat(merge.kept()).containsExactly(shieldA, null);
        assertThat(merge.toResolve()).containsExactly(1);
        assertThat(merge.removed()).containsExactly(shieldB);
        assertThat(shieldB.getDeleted()).isTrue();
        assertThat(shieldA.getDeleted()).isFalse();
    }

    @Test
    void repeatedOffer_withMoreRequested_should_keepStoredAndResolveTheExtra() {
        ChestRewardEntity first = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity second = stored(12L, 7L, 1, ChestRarity.RARE);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null), prize(7L, null), prize(7L, null)),
                List.of(first, second));

        assertThat(merge.kept()).containsExactly(first, second, null);
        assertThat(merge.toResolve()).containsExactly(2);
        assertThat(merge.removed()).isEmpty();
    }

    @Test
    void repeatedOffer_withFewerRequested_should_removeTheLastStored() {
        ChestRewardEntity first = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity second = stored(12L, 7L, 1, ChestRarity.RARE);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null)), List.of(first, second));

        assertThat(merge.kept()).containsExactly(first);
        assertThat(merge.removed()).containsExactly(second);
    }

    @Test
    void nothingStored_should_resolveEverything() {
        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null), prize(8L, null)), List.of());

        assertThat(merge.kept()).containsExactly(null, null);
        assertThat(merge.toResolve()).containsExactly(0, 1);
        assertThat(merge.removed()).isEmpty();
    }

    @Test
    void coinsPrizes_should_alwaysBeRebuilt_evenWithTheSameAmount() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity coins = storedCoins(12L, 50, 1);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null), coins(50)), List.of(shield, coins));

        assertThat(merge.kept()).containsExactly(shield, null);
        assertThat(merge.toResolve()).containsExactly(1);
        assertThat(merge.removed()).containsExactly(coins);
        assertThat(coins.getDeleted()).isTrue();
        assertThat(shield.getDeleted()).isFalse();
    }

    @Test
    void xpPrizes_should_alwaysBeRebuilt_evenWithTheSameAmount() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);
        ChestRewardEntity xp = storedXp(12L, 50, 1);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null), xp(50)), List.of(shield, xp));

        assertThat(merge.kept()).containsExactly(shield, null);
        assertThat(merge.toResolve()).containsExactly(1);
        assertThat(merge.removed()).containsExactly(xp);
        assertThat(xp.getDeleted()).isTrue();
        assertThat(shield.getDeleted()).isFalse();
    }

    @Test
    void storedXpOnly_should_notBreakTheOfferGrouping() {
        ChestRewardEntity first = storedXp(11L, 50, 0);
        ChestRewardEntity coins = storedCoins(12L, 80, 1);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null)), List.of(first, coins));

        assertThat(merge.kept()).containsExactly((ChestRewardEntity) null);
        assertThat(merge.toResolve()).containsExactly(0);
        assertThat(merge.removed()).containsExactly(first, coins);
    }

    @Test
    void storedCoinsOnly_should_notBreakTheOfferGrouping() {
        ChestRewardEntity first = storedCoins(11L, 50, 0);
        ChestRewardEntity second = storedCoins(12L, 80, 1);

        ChestPrizeMerge merge = merger.merge(List.of(prize(7L, null)), List.of(first, second));

        assertThat(merge.kept()).containsExactly((ChestRewardEntity) null);
        assertThat(merge.toResolve()).containsExactly(0);
        assertThat(merge.removed()).containsExactly(first, second);
    }

    @Test
    void emptyRequest_should_removeEverything() {
        ChestRewardEntity shield = stored(11L, 7L, 0, ChestRarity.COMMON);

        ChestPrizeMerge merge = merger.merge(List.of(), List.of(shield));

        assertThat(merge.kept()).isEmpty();
        assertThat(merge.removed()).containsExactly(shield);
    }

    private static ChestPrizeRequestDto prize(Long offerId, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, rarity);
    }

    private static ChestPrizeRequestDto coins(int amount) {
        return new ChestPrizeRequestDto(ChestRewardKind.COINS, null, amount, null);
    }

    private static ChestPrizeRequestDto xp(int amount) {
        return new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, ChestRarity.RARE, amount);
    }

    private static ChestRewardEntity storedXp(Long id, int amount, int position) {
        return ChestRewardEntity.builder().id(id).chestId(5L).rewardKind(ChestRewardKind.XP).position(position)
                .rarity(ChestRarity.RARE).xpAmount(amount).build();
    }

    private static ChestRewardEntity storedCoins(Long id, int amount, int position) {
        return ChestRewardEntity.builder().id(id).chestId(5L).rewardKind(ChestRewardKind.COINS).position(position)
                .rarity(ChestRarity.COMMON).coinAmount(amount).itemValue(amount).build();
    }

    private static ChestRewardEntity stored(Long id, Long offerId, int position, ChestRarity rarity) {
        return ChestRewardEntity.builder().id(id).chestId(5L).sourceOfferId(offerId).position(position)
                .rarity(rarity).itemValue(50).build();
    }
}
