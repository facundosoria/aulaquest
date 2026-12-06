package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRarityWeightsDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.OptimisticLockingFailureException;

import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ChestEditGuard: version and what each chest status lets the professor edit (US-12002 T05)")
class ChestEditGuardTest {

    private static final ChestRarityWeightsDto DEFAULT_WEIGHTS = ChestRarityWeightsDto.defaults();

    @Test
    void missingVersion_should_reportTheVersionField() {
        assertThatThrownBy(() -> ChestEditGuard.requireVersion(request(DEFAULT_WEIGHTS, List.of(), null)))
                .isInstanceOfSatisfying(ChestInvalidParametersException.class, ex -> {
                    assertThat(ex.getErrors()).extracting(FieldErrorApi::getField).containsExactly("version");
                    assertThat(ex.getErrors()).extracting(FieldErrorApi::getCode)
                            .containsExactly(MarketErrorCode.VALIDATION_REQUIRED);
                });
    }

    @Test
    void presentVersion_should_beReturned() {
        assertThat(ChestEditGuard.requireVersion(request(DEFAULT_WEIGHTS, List.of(), 4L))).isEqualTo(4L);
    }

    @Test
    void staleVersion_should_conflictWithTheCurrentOne() {
        ChestEntity chest = chest(ChestStatus.DRAFT, 3L);

        assertThatThrownBy(() -> ChestEditGuard.requireMatch(chest, 2L))
                .isInstanceOfSatisfying(ChestVersionConflictException.class,
                        ex -> assertThat(ex.getParams()).containsEntry("currentVersion", 3L));
    }

    @Test
    void sameVersion_should_pass() {
        assertThatCode(() -> ChestEditGuard.requireMatch(chest(ChestStatus.DRAFT, 3L), 3L)).doesNotThrowAnyException();
    }

    @Test
    void lostUpdate_should_keepTheCause() {
        OptimisticLockingFailureException cause = new OptimisticLockingFailureException("race");

        ChestVersionConflictException ex = ChestEditGuard.lostUpdate(cause);

        assertThat(ex.getCause()).isSameAs(cause);
        assertThat(ex.getParams()).doesNotContainKey("currentVersion");
    }

    @Test
    void draft_should_acceptNewWeightsAndPrizes() {
        ChestEntity chest = chest(ChestStatus.DRAFT, 0L);
        ChestRequestDto request = request(new ChestRarityWeightsDto(1, 1, 1, 1),
                List.of(prize(9L, ChestRarity.LEGENDARY)), 0L);

        assertThatCode(() -> ChestEditGuard.requireEditable(chest, request, List.of(stored(7L, ChestRarity.COMMON))))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = ChestStatus.class, names = {"PUBLISHED", "DEACTIVATED"})
    void frozenChest_should_acceptSameWeightsAndPrizes_withEmptyOrEqualRarity(ChestStatus status) {
        ChestEntity chest = chest(status, 1L);
        ChestRequestDto request = request(DEFAULT_WEIGHTS,
                List.of(prize(7L, null), prize(8L, ChestRarity.RARE)), 1L);

        assertThatCode(() -> ChestEditGuard.requireEditable(chest, request,
                List.of(stored(7L, ChestRarity.COMMON), stored(8L, ChestRarity.RARE)))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @EnumSource(value = ChestStatus.class, names = {"PUBLISHED", "DEACTIVATED"})
    void frozenChest_should_rejectOtherWeights(ChestStatus status) {
        ChestRequestDto request = request(new ChestRarityWeightsDto(50, 30, 15, 5), List.of(prize(7L, null)), 1L);

        assertThatThrownBy(() -> ChestEditGuard.requireEditable(chest(status, 1L), request,
                List.of(stored(7L, ChestRarity.COMMON))))
                .isInstanceOfSatisfying(ChestStateConflictException.class, ex -> {
                    assertThat(ex.getField()).isEqualTo("rarity_weights");
                    assertThat(ex.getParams()).containsEntry("status", status.name());
                });
    }

    @Test
    void frozenChest_should_rejectAnotherPrizeCount() {
        assertPrizesRejected(List.of(prize(7L, null), prize(7L, null)), List.of(stored(7L, ChestRarity.COMMON)));
    }

    @Test
    void frozenChest_should_rejectAnotherOffer() {
        assertPrizesRejected(List.of(prize(9L, null)), List.of(stored(7L, ChestRarity.COMMON)));
    }

    @Test
    void frozenChest_should_rejectReorderedPrizes() {
        assertPrizesRejected(List.of(prize(8L, null), prize(7L, null)),
                List.of(stored(7L, ChestRarity.COMMON), stored(8L, ChestRarity.RARE)));
    }

    @Test
    void frozenChest_should_acceptTheSameCoinsPrize() {
        ChestRequestDto request = request(DEFAULT_WEIGHTS, List.of(coins(50), prize(7L, null)), 1L);

        assertThatCode(() -> ChestEditGuard.requireEditable(chest(ChestStatus.PUBLISHED, 1L), request,
                List.of(storedCoins(50), stored(7L, ChestRarity.COMMON)))).doesNotThrowAnyException();
    }

    @Test
    void frozenChest_should_rejectAnotherCoinAmount() {
        assertPrizesRejected(List.of(coins(80)), List.of(storedCoins(50)));
    }

    @Test
    void frozenChest_should_rejectCoinsInsteadOfAnItem() {
        assertPrizesRejected(List.of(coins(50)), List.of(stored(null, ChestRarity.COMMON)));
    }

    @Test
    void frozenChest_should_acceptTheSameXpPrize() {
        ChestRequestDto request = request(DEFAULT_WEIGHTS, List.of(xp(50), prize(7L, null)), 1L);

        assertThatCode(() -> ChestEditGuard.requireEditable(chest(ChestStatus.PUBLISHED, 1L), request,
                List.of(storedXp(50), stored(7L, ChestRarity.COMMON)))).doesNotThrowAnyException();
    }

    @Test
    void frozenChest_should_rejectAnotherXpAmount() {
        assertPrizesRejected(List.of(xp(80)), List.of(storedXp(50)));
    }

    @Test
    void frozenChest_should_rejectXpInsteadOfCoinsOfTheSameAmount() {
        assertPrizesRejected(List.of(xp(50)), List.of(storedCoins(50)));
    }

    @Test
    void frozenChest_should_rejectAnotherRarity() {
        assertPrizesRejected(List.of(prize(7L, ChestRarity.EPIC)), List.of(stored(7L, ChestRarity.COMMON)));
    }

    @Test
    void requireStatus_should_passAllowedStatuses() {
        assertThatCode(() -> ChestEditGuard.requireStatus(chest(ChestStatus.DEACTIVATED, 0L),
                EnumSet.of(ChestStatus.DRAFT, ChestStatus.DEACTIVATED), "msg")).doesNotThrowAnyException();
    }

    @Test
    void requireStatus_should_rejectOthersWithoutField() {
        assertThatThrownBy(() -> ChestEditGuard.requireStatus(chest(ChestStatus.PUBLISHED, 0L),
                EnumSet.of(ChestStatus.DRAFT), "Solo se puede descartar un borrador."))
                .isInstanceOfSatisfying(ChestStateConflictException.class, ex -> {
                    assertThat(ex.getField()).isNull();
                    assertThat(ex.getMessage()).isEqualTo("Solo se puede descartar un borrador.");
                    assertThat(ex.getParams()).containsEntry("status", "PUBLISHED");
                });
    }

    private static void assertPrizesRejected(List<ChestPrizeRequestDto> requested, List<ChestRewardEntity> stored) {
        ChestRequestDto request = request(DEFAULT_WEIGHTS, requested, 1L);

        assertThatThrownBy(() -> ChestEditGuard.requireEditable(chest(ChestStatus.PUBLISHED, 1L), request, stored))
                .isInstanceOfSatisfying(ChestStateConflictException.class,
                        ex -> assertThat(ex.getField()).isEqualTo("prizes"));
    }

    private static ChestEntity chest(ChestStatus status, Long version) {
        return ChestEntity.builder().id(5L).courseId("cohort-a").createdBy("prof-1").name("Cofre").coinPrice(100)
                .status(status).version(version).build();
    }

    private static ChestRequestDto request(ChestRarityWeightsDto weights, List<ChestPrizeRequestDto> prizes,
                                           Long version) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).rarityWeights(weights).prizes(prizes)
                .version(version).build();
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

    private static ChestRewardEntity storedXp(int amount) {
        return ChestRewardEntity.builder().chestId(5L).rewardKind(ChestRewardKind.XP).xpAmount(amount)
                .rarity(ChestRarity.RARE).build();
    }

    private static ChestRewardEntity storedCoins(int amount) {
        return ChestRewardEntity.builder().chestId(5L).rewardKind(ChestRewardKind.COINS).coinAmount(amount)
                .itemValue(amount).rarity(ChestRarity.COMMON).build();
    }

    private static ChestRewardEntity stored(Long offerId, ChestRarity rarity) {
        return ChestRewardEntity.builder().chestId(5L).sourceOfferId(offerId).rarity(rarity).itemValue(50).build();
    }
}
