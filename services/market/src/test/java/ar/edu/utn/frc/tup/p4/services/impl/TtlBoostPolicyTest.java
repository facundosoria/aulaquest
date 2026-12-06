package ar.edu.utn.frc.tup.p4.services.impl;

import java.util.List;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TtlBoostPolicyTest {

    private static final TtlBoostPolicy DISABLED = new TtlBoostPolicy(false);

    private static final TtlBoostPolicy ENABLED = new TtlBoostPolicy(true);

    private static CourseCatalogOfferEntity offer(ItemType itemType, BoostMode boostMode) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).itemType(itemType).boostMode(boostMode).build();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("flag off: publishing a TTL boost is a 400 on configuration.boost_mode")
    void requirePublishable_shouldReject_whenTtlBoostAndFlagOff(ItemType itemType) {
        assertThatThrownBy(() -> DISABLED.requirePublishable(itemType, BoostMode.TTL))
                .isInstanceOf(CatalogValidationException.class)
                .extracting("field")
                .isEqualTo("configuration.boost_mode");
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("flag off: a PER_EXAM boost is still publishable")
    void requirePublishable_shouldAccept_whenPerExamBoostAndFlagOff(ItemType itemType) {
        assertThatCode(() -> DISABLED.requirePublishable(itemType, BoostMode.PER_EXAM)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"SHIELD", "LIFE"})
    @DisplayName("flag off: a non-boost item is never checked, whatever its boost mode")
    void requirePublishable_shouldAccept_whenNotABoost(ItemType itemType) {
        assertThatCode(() -> DISABLED.requirePublishable(itemType, BoostMode.TTL)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("isEnabled exposes the flag for database filters (tpi-market#353)")
    void isEnabled_shouldExposeTheFlag() {
        assertThat(ENABLED.isEnabled()).isTrue();
        assertThat(DISABLED.isEnabled()).isFalse();
    }

    @Test
    @DisplayName("flag on: a TTL boost is publishable")
    void requirePublishable_shouldAccept_whenTtlBoostAndFlagOn() {
        assertThatCode(() -> ENABLED.requirePublishable(ItemType.BOOST_XP, BoostMode.TTL)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("flag off: purchasing a TTL boost is a 409 ttl-boost-unavailable")
    void requirePurchasable_shouldReject_whenTtlBoostAndFlagOff(ItemType itemType) {
        assertThatThrownBy(() -> DISABLED.requirePurchasable(offer(itemType, BoostMode.TTL)))
                .isInstanceOf(TtlBoostUnavailableException.class)
                .hasMessage("La oferta con id '7' es un boost por tiempo, que todavía no está disponible.");
    }

    @Test
    @DisplayName("flag off: purchasing a PER_EXAM boost or a shield passes")
    void requirePurchasable_shouldAccept_whenNotATtlBoostAndFlagOff() {
        assertThatCode(() -> DISABLED.requirePurchasable(offer(ItemType.BOOST_COINS, BoostMode.PER_EXAM)))
                .doesNotThrowAnyException();
        assertThatCode(() -> DISABLED.requirePurchasable(offer(ItemType.SHIELD, null)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("flag off: buying a chest whose prizes are coins and a shield passes; coins have no copy")
    void requireChestPurchasable_shouldSkipCoinsPrizes_whenFlagOff() {
        ChestRewardEntity coins = ChestRewardEntity.builder().rewardKind(ChestRewardKind.COINS).coinAmount(50)
                .itemValue(50).build();
        ChestRewardEntity shield = ChestRewardEntity.builder().itemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.SHIELD).build()).build();

        assertThatCode(() -> DISABLED.requireChestPurchasable(7L, List.of(coins, shield)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("flag off: buying a chest whose prizes are XP and a shield passes; XP has no copy")
    void requireChestPurchasable_shouldSkipXpPrizes_whenFlagOff() {
        ChestRewardEntity xp = ChestRewardEntity.builder().rewardKind(ChestRewardKind.XP).xpAmount(50).build();
        ChestRewardEntity shield = ChestRewardEntity.builder().itemSnapshot(AuctionItemSnapshot.builder()
                .itemType(ItemType.SHIELD).build()).build();

        assertThatCode(() -> DISABLED.requireChestPurchasable(7L, List.of(xp, shield)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("flag on: purchasing a TTL boost passes")
    void requirePurchasable_shouldAccept_whenTtlBoostAndFlagOn() {
        assertThatCode(() -> ENABLED.requirePurchasable(offer(ItemType.BOOST_COINS, BoostMode.TTL)))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("flag off: auctioning a TTL boost is a 400 on lot.configuration.boost_mode (tpi-market#254)")
    void requireAuctionable_shouldReject_whenTtlBoostAndFlagOff(ItemType itemType) {
        assertThatThrownBy(() -> DISABLED.requireAuctionable(itemType, BoostMode.TTL))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field")
                .isEqualTo("lot.configuration.boost_mode");
    }

    @Test
    @DisplayName("flag off: auctioning a PER_EXAM boost or a shield passes")
    void requireAuctionable_shouldAccept_whenNotATtlBoostAndFlagOff() {
        assertThatCode(() -> DISABLED.requireAuctionable(ItemType.BOOST_XP, BoostMode.PER_EXAM))
                .doesNotThrowAnyException();
        assertThatCode(() -> DISABLED.requireAuctionable(ItemType.SHIELD, null)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("flag on: auctioning a TTL boost passes")
    void requireAuctionable_shouldAccept_whenTtlBoostAndFlagOn() {
        assertThatCode(() -> ENABLED.requireAuctionable(ItemType.BOOST_COINS, BoostMode.TTL))
                .doesNotThrowAnyException();
    }

    @org.junit.jupiter.api.Nested
    @DisplayName("chest purchase (US-12004 T04)")
    class ChestPurchase {

        private ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity prize(ItemType itemType, BoostMode boostMode) {
            return ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity.builder().id(1L).chestId(7L)
                    .itemSnapshot(ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.builder()
                            .itemType(itemType).boostMode(boostMode).build())
                    .build();
        }

        @Test
        @DisplayName("flag off: a chest with one TTL boost among its prizes is a 409 with the chest id")
        void requireChestPurchasable_shouldReject_whenAnyPrizeIsATtlBoostAndFlagOff() {
            var prizes = java.util.List.of(prize(ItemType.SHIELD, null), prize(ItemType.BOOST_COINS, BoostMode.TTL));

            assertThatThrownBy(() -> DISABLED.requireChestPurchasable(7L, prizes))
                    .isInstanceOf(TtlBoostUnavailableException.class)
                    .hasMessageContaining("cofre")
                    .extracting("params")
                    .isEqualTo(java.util.Map.of("chestId", 7L));
        }

        @Test
        @DisplayName("flag off: PER_EXAM boosts, shields and lives are purchasable")
        void requireChestPurchasable_shouldAccept_whenNoTtlBoost() {
            var prizes = java.util.List.of(prize(ItemType.SHIELD, null), prize(ItemType.BOOST_XP, BoostMode.PER_EXAM),
                    prize(ItemType.LIFE, null));

            assertThatCode(() -> DISABLED.requireChestPurchasable(7L, prizes)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("flag on: a TTL boost prize is purchasable")
        void requireChestPurchasable_shouldAccept_whenFlagOn() {
            var prizes = java.util.List.of(prize(ItemType.BOOST_XP, BoostMode.TTL));

            assertThatCode(() -> ENABLED.requireChestPurchasable(7L, prizes)).doesNotThrowAnyException();
        }
    }
}
