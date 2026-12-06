package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.chests.ChestPrizeResolution;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChestPrizeResolver: copy of the course offer into each prize, read only (US-12002 T04)")
class ChestPrizeResolverTest {

    private static final String COURSE = "cohort-a";

    private static final UUID ORG = TestOrganizations.ORG_A;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    /** XP prizes flag of the resolvers built by the helpers; on unless a test turns it off. */
    private boolean xpPrizesEnabled = true;

    private ChestPrizeResolver resolver() {
        return resolver(true);
    }

    private ChestPrizeResolver resolver(boolean ttlBoostEnabled) {
        return resolver(ttlBoostEnabled, true);
    }

    private ChestPrizeResolver resolver(boolean ttlBoostEnabled, boolean coinPrizesEnabled) {
        return resolver(ttlBoostEnabled, coinPrizesEnabled, false);
    }

    private ChestPrizeResolver resolver(boolean ttlBoostEnabled, boolean coinPrizesEnabled, boolean aiCreditsEnabled) {
        return resolver(ttlBoostEnabled, coinPrizesEnabled, aiCreditsEnabled, aiCreditsEnabled);
    }

    private ChestPrizeResolver resolver(boolean ttlBoostEnabled, boolean coinPrizesEnabled, boolean aiCreditsEnabled,
                                        boolean aiCreditsChestsEnabled) {
        AiCreditsProperties props = new AiCreditsProperties();
        props.setEnabled(aiCreditsEnabled);
        props.getChests().setEnabled(aiCreditsChestsEnabled);
        return new ChestPrizeResolver(offerRepository, new TtlBoostPolicy(ttlBoostEnabled),
                new ChestCoinPrizePolicy(coinPrizesEnabled), new ChestXpPrizePolicy(xpPrizesEnabled),
                new AiCreditsPolicy(props));
    }

    @Test
    void xpPrize_should_beBuiltFromItsAmount_withTheProfessorsRarity_andNoValue() {
        List<ChestRewardEntity> prizes = resolvePrizes(List.of(xp(150, ChestRarity.EPIC)));

        assertThat(prizes).singleElement().satisfies(prize -> {
            assertThat(prize.getOrganizationId()).isEqualTo(ORG);
            assertThat(prize.getRewardKind()).isEqualTo(ChestRewardKind.XP);
            assertThat(prize.getPosition()).isZero();
            assertThat(prize.getRarity()).isEqualTo(ChestRarity.EPIC);
            assertThat(prize.getXpAmount()).isEqualTo(150);
            assertThat(prize.getItemValue()).isNull();
            assertThat(prize.getCoinAmount()).isNull();
            assertThat(prize.getSourceOfferId()).isNull();
            assertThat(prize.getItemSnapshot()).isNull();
        });
        verifyNoInteractions(offerRepository);
    }

    @Test
    void itemsCoinsAndXp_should_keepTheRequestOrder_andQueryOnlyTheItemOffers() {
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(shield(1L, 3)));

        List<ChestRewardEntity> prizes = resolvePrizes(List.of(xp(40, ChestRarity.RARE), prize(1L, null),
                coins(50, null)));

        assertThat(prizes).extracting(ChestRewardEntity::getRewardKind)
                .containsExactly(ChestRewardKind.XP, ChestRewardKind.ITEM, ChestRewardKind.COINS);
        assertThat(prizes).extracting(ChestRewardEntity::getPosition).containsExactly(0, 1, 2);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(offerRepository).findByOrganizationIdAndIdInAndCourseId(eq(ORG), ids.capture(), eq(COURSE));
        assertThat(ids.getValue()).containsExactly(1L);
    }

    @Test
    void xpPrize_should_beRejected_onItsKind_when_xpPrizesAreOff() {
        xpPrizesEnabled = false;

        assertThatThrownBy(() -> resolver().resolve(ORG, COURSE,
                List.of(coins(50, null), xp(80, ChestRarity.RARE))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors())
                        .singleElement().satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[1].reward_kind");
                            assertThat(error.getMessage()).isEqualTo(ChestPrizeResolver.MSG_XP_UNAVAILABLE);
                            assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                        }));
        verifyNoInteractions(offerRepository);
    }

    @Test
    void xpPrize_should_beRejected_byTheBackwardCompatibleConstructor() {
        ChestPrizeResolver withoutXp = new ChestPrizeResolver(offerRepository, new TtlBoostPolicy(true),
                new ChestCoinPrizePolicy(true));

        assertThatThrownBy(() -> withoutXp.resolve(ORG, COURSE, List.of(xp(80, ChestRarity.RARE))))
                .isInstanceOf(ChestInvalidParametersException.class);
    }

    @Test
    void xpPrizeWithoutRarity_should_failFast_asAnUnvalidatedRequest() {
        assertThatThrownBy(() -> resolver().resolve(ORG, COURSE, List.of(xp(80, null))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void coinsPrize_should_beBuiltFromItsAmount_withoutReadingOffers() {
        List<ChestRewardEntity> prizes = resolvePrizes(List.of(coins(150, ChestRarity.EPIC), coins(30, null)));

        assertThat(prizes).hasSize(2);
        ChestRewardEntity first = prizes.get(0);
        assertThat(first.getOrganizationId()).isEqualTo(ORG);
        assertThat(first.getRewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(first.getPosition()).isZero();
        assertThat(first.getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(first.getCoinAmount()).isEqualTo(150);
        assertThat(first.getItemValue()).isEqualTo(150);
        assertThat(first.getSourceOfferId()).isNull();
        assertThat(first.getItemSnapshot()).isNull();
        assertThat(prizes.get(1).getPosition()).isEqualTo(1);
        assertThat(prizes.get(1).getRarity()).isNull();
        verifyNoInteractions(offerRepository);
    }

    @Test
    void itemsAndCoins_should_keepTheRequestOrder_andQueryOnlyTheItemOffers() {
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(shield(1L, 3)));

        List<ChestRewardEntity> prizes = resolvePrizes(List.of(coins(50, null), prize(1L, null)));

        assertThat(prizes).extracting(ChestRewardEntity::getRewardKind)
                .containsExactly(ChestRewardKind.COINS, ChestRewardKind.ITEM);
        assertThat(prizes).extracting(ChestRewardEntity::getPosition).containsExactly(0, 1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(offerRepository).findByOrganizationIdAndIdInAndCourseId(eq(ORG), ids.capture(), eq(COURSE));
        assertThat(ids.getValue()).containsExactly(1L);
    }

    @Test
    void coinsPrize_should_beRejected_onItsKind_when_coinPrizesAreOff() {
        assertThatThrownBy(() -> resolver(true, false).resolve(ORG, COURSE,
                List.of(coins(50, null), coins(80, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> {
                    List<FieldErrorApi> errors = ((ChestInvalidParametersException) ex).getErrors();
                    assertThat(errors).extracting(FieldErrorApi::getField)
                            .containsExactly("prizes[0].reward_kind", "prizes[1].reward_kind");
                    assertThat(errors).extracting(FieldErrorApi::getMessage)
                            .containsOnly(ChestPrizeResolver.MSG_COINS_UNAVAILABLE);
                });
        verifyNoInteractions(offerRepository);
    }

    @Test
    void shieldAndLife_should_beCopied_inOrder() {
        CourseCatalogOfferEntity shield = shield(1L, 3);
        CourseCatalogOfferEntity life = life(2L);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(life, shield));

        List<ChestRewardEntity> prizes = resolvePrizes(List.of(prize(1L, ChestRarity.RARE), prize(2L, null)));

        assertThat(prizes).hasSize(2);
        ChestRewardEntity first = prizes.get(0);
        assertThat(first.getChestId()).isNull();
        assertThat(first.getOrganizationId()).isEqualTo(ORG);
        assertThat(first.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(first.getPosition()).isZero();
        assertThat(first.getRarity()).isEqualTo(ChestRarity.RARE);
        assertThat(first.getSourceOfferId()).isEqualTo(1L);
        assertThat(first.getItemValue()).isEqualTo(80);
        assertThat(first.getItemSnapshot().getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(first.getItemSnapshot().getItemName()).isEqualTo("Escudo de bronce");
        assertThat(first.getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(first.getItemSnapshot().getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(first.getItemSnapshot().getIconShape()).isEqualTo(2);
        assertThat(first.getItemSnapshot().getIconVariant()).isEqualTo("emerald");
        ChestRewardEntity second = prizes.get(1);
        assertThat(second.getPosition()).isEqualTo(1);
        assertThat(second.getRarity()).isNull();
        assertThat(second.getItemValue()).isEqualTo(150);
        assertThat(second.getItemSnapshot().getItemType()).isEqualTo(ItemType.LIFE);
        assertThat(second.getItemSnapshot().getLivesGranted()).isEqualTo(1);
    }

    @Test
    void boosts_should_keepTheirConfiguration() {
        CourseCatalogOfferEntity ttl = base(3L, ItemType.BOOST_XP, 120).multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL).durationMinutes(60).build();
        CourseCatalogOfferEntity perExam = base(4L, ItemType.BOOST_COINS, 90).multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM).attempts(2).consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY).build();
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(ttl, perExam));

        List<ChestRewardEntity> prizes = resolvePrizes(List.of(prize(3L, null), prize(4L, null)));

        assertThat(prizes.get(0).getItemSnapshot().getMultiplier()).isEqualByComparingTo("1.50");
        assertThat(prizes.get(0).getItemSnapshot().getBoostMode()).isEqualTo(BoostMode.TTL);
        assertThat(prizes.get(0).getItemSnapshot().getDurationMinutes()).isEqualTo(60);
        assertThat(prizes.get(1).getItemSnapshot().getBoostMode()).isEqualTo(BoostMode.PER_EXAM);
        assertThat(prizes.get(1).getItemSnapshot().getAttempts()).isEqualTo(2);
        assertThat(prizes.get(1).getItemSnapshot().getConsumptionRule()).isEqualTo(ConsumptionRule.CONSUME_ON_PASS_ONLY);
    }

    @Test
    void inactiveAndExpiredOffers_should_beCopied() {
        CourseCatalogOfferEntity inactive = shield(5L, 1);
        inactive.setActive(false);
        CourseCatalogOfferEntity expired = shield(6L, 1);
        expired.setPublicationExpiresAt(LocalDateTime.of(2020, 1, 1, 0, 0));
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(inactive, expired));

        assertThat(resolvePrizes(List.of(prize(5L, null), prize(6L, null))))
                .extracting(ChestRewardEntity::getSourceOfferId).containsExactly(5L, 6L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void repeatedOffer_should_beQueriedOnce() {
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(shield(1L, 3)));

        List<ChestRewardEntity> prizes = resolvePrizes(List.of(prize(1L, null), prize(1L, ChestRarity.EPIC)));

        assertThat(prizes).extracting(ChestRewardEntity::getPosition).containsExactly(0, 1);
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(offerRepository).findByOrganizationIdAndIdInAndCourseId(eq(ORG), ids.capture(), eq(COURSE));
        assertThat(ids.getValue()).containsExactly(1L);
    }

    @Test
    void missingForeignAndDeletedOffers_should_comeTogether() {
        CourseCatalogOfferEntity deleted = shield(9L, 1);
        deleted.setDeleted(true);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(deleted, shield(10L, 1)));

        assertThatThrownBy(() -> resolvePrizes(List.of(prize(7L, null), prize(8L, null), prize(9L, null), prize(10L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> {
                    List<FieldErrorApi> errors = ((ChestInvalidParametersException) ex).getErrors();
                    assertThat(errors).extracting(FieldErrorApi::getField).containsExactly(
                            "prizes[0].source_offer_id", "prizes[1].source_offer_id", "prizes[2].source_offer_id");
                    assertThat(errors).extracting(FieldErrorApi::getMessage)
                            .containsOnly(ChestPrizeResolver.MSG_OFFER_NOT_FOUND);
                });
    }

    @Test
    void incompleteOffer_should_beRejected_withAChestMessage() {
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(shield(11L, null)));

        assertThatThrownBy(() -> resolvePrizes(List.of(prize(11L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors()).singleElement()
                        .satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[0].source_offer_id");
                            assertThat(error.getMessage()).isEqualTo(ChestPrizeResolver.MSG_OFFER_INCOMPLETE)
                                    .doesNotContainIgnoringCase("auction");
                        }));
    }

    @Test
    void resolve_should_onlyRead_theOffers() {
        CourseCatalogOfferEntity offer = shield(12L, 2);
        offer.setTotalStock(10);
        offer.setAvailableStock(4);
        offer.setUnitsSold(6);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(offer));

        resolvePrizes(List.of(prize(12L, null)));

        verify(offerRepository).findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE));
        verifyNoMoreInteractions(offerRepository);
        assertThat(offer.getTotalStock()).isEqualTo(10);
        assertThat(offer.getAvailableStock()).isEqualTo(4);
        assertThat(offer.getUnitsSold()).isEqualTo(6);
    }

    @Test
    void prizeWithoutOffer_should_failFast() {
        assertThatThrownBy(() -> resolvePrizes(List.of(prize(null, null))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resolvePrizes(List.of(new ChestPrizeRequestDto(ChestRewardKind.COINS, null, null, null))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resolvePrizes(List.of(new ChestPrizeRequestDto(ChestRewardKind.COINS, 1L, 50, null))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resolvePrizes(List.of(new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, null))))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(offerRepository);
    }

    @Test
    void emptyPrizes_should_notQuery() {
        assertThat(resolvePrizes(List.of())).isEmpty();
        verifyNoInteractions(offerRepository);
    }

    private List<ChestRewardEntity> resolvePrizes(List<ChestPrizeRequestDto> prizes) {
        return resolver().resolve(ORG, COURSE, prizes).prizes();
    }

    @Test
    void soldOutOffer_should_stillBeAPrize_withAWarning() {
        CourseCatalogOfferEntity soldOut = shield(13L, 2);
        soldOut.setTotalStock(5);
        soldOut.setAvailableStock(0);
        CourseCatalogOfferEntity unlimited = life(14L);
        CourseCatalogOfferEntity inStock = shield(15L, 1);
        inStock.setTotalStock(5);
        inStock.setAvailableStock(1);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(soldOut, unlimited, inStock));

        ChestPrizeResolution result = resolver().resolve(ORG, COURSE,
                List.of(prize(13L, null), prize(14L, null), prize(15L, null), prize(13L, null)));

        assertThat(result.prizes()).hasSize(4);
        assertThat(result.warnings()).extracting(ChestWarningDto::code).containsOnly(ChestWarningCode.OFFER_SOLD_OUT);
        assertThat(result.warnings()).extracting(ChestWarningDto::prizePosition).containsExactly(0, 3);
        assertThat(result.warnings()).extracting(ChestWarningDto::rarity).containsOnlyNulls();
        assertThat(result.warnings()).extracting(ChestWarningDto::message)
                .containsOnly(ChestPrizeResolver.MSG_OFFER_SOLD_OUT);
    }

    @Test
    void resolution_should_beImmutable() {
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(shield(1L, 1)));

        ChestPrizeResolution result = resolver().resolve(ORG, COURSE, List.of(prize(1L, null)));

        assertThatThrownBy(() -> result.prizes().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.warnings().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    private static ChestPrizeRequestDto prize(Long offerId, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, rarity);
    }

    private static ChestPrizeRequestDto coins(int amount, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.COINS, null, amount, rarity);
    }

    private static ChestPrizeRequestDto xp(int amount, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.XP, null, null, rarity, amount);
    }

    private static CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder base(Long id, ItemType type, int price) {
        return CourseCatalogOfferEntity.builder().id(id).courseId(COURSE).templateId("tpl-" + id).itemType(type)
                .customName("Oferta " + id).coinPrice(price).active(true).deleted(false);
    }

    private static CourseCatalogOfferEntity shield(Long id, Integer charges) {
        return base(id, ItemType.SHIELD, 80).customName("Escudo de bronce").charges(charges).iconShape(2)
                .iconVariant("emerald")
                .applicableChallenges(ChallengeApplicability.ALL).build();
    }

    private static CourseCatalogOfferEntity life(Long id) {
        return base(id, ItemType.LIFE, 150).customName("Vida extra").livesGranted(1).build();
    }

    private static CourseCatalogOfferEntity aiCredits(Long id, Integer credits, UUID poolId) {
        return base(id, ItemType.AI_CREDITS, 200).customName("Pack " + credits + " Créditos IA")
                .creditsQuantity(credits).capacityPoolId(poolId).build();
    }

    @Test
    @DisplayName("TTL flag off: a TTL boost prize is rejected with the others, and a PER_EXAM boost is copied (US-12004 T04)")
    void ttlBoost_withTheFlagOff_should_beRejected() {
        CourseCatalogOfferEntity ttl = base(3L, ItemType.BOOST_XP, 120).multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL).durationMinutes(60).build();
        CourseCatalogOfferEntity perExam = base(4L, ItemType.BOOST_COINS, 90).multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM).attempts(2).consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY).build();
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE))).thenReturn(List.of(ttl, perExam));

        assertThatThrownBy(() -> resolver(false).resolve(ORG, COURSE, List.of(prize(4L, null), prize(3L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors()).singleElement()
                        .satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[1].source_offer_id");
                            assertThat(error.getMessage()).isEqualTo(ChestPrizeResolver.MSG_TTL_BOOST_UNAVAILABLE);
                        }));
    }

    @Test
    @DisplayName("TTL flag off: shields, lives and PER_EXAM boosts are copied as before")
    void flagOff_should_copyEveryOtherPrize() {
        CourseCatalogOfferEntity perExam = base(4L, ItemType.BOOST_COINS, 90).multiplier(new BigDecimal("2.00"))
                .boostMode(BoostMode.PER_EXAM).attempts(2).consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY).build();
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(shield(1L, 3), life(2L), perExam));

        assertThat(resolver(false).resolve(ORG, COURSE, List.of(prize(1L, null), prize(2L, null), prize(4L, null))).prizes())
                .hasSize(3);
    }

    @Test
    @DisplayName("AI credits flag off: an AI credits offer prize is rejected (400) with MSG_AI_CREDITS_UNAVAILABLE")
    void aiCredits_withFlagOff_should_beRejected() {
        CourseCatalogOfferEntity creditsOffer = aiCredits(50L, 100, UUID.randomUUID());
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(creditsOffer));

        assertThatThrownBy(() -> resolver(true, true, false).resolve(ORG, COURSE, List.of(prize(50L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors()).singleElement()
                        .satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[0].source_offer_id");
                            assertThat(error.getMessage()).isEqualTo(ChestPrizeResolver.MSG_AI_CREDITS_UNAVAILABLE);
                        }));
    }

    @Test
    @DisplayName("AI credits chests flag off: an AI credits offer prize is rejected (400) even with the master flag on")
    void aiCredits_withChestsFlagOff_should_beRejected() {
        CourseCatalogOfferEntity creditsOffer = aiCredits(53L, 100, UUID.randomUUID());
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(creditsOffer));

        assertThatThrownBy(() -> resolver(true, true, true, false).resolve(ORG, COURSE, List.of(prize(53L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors()).singleElement()
                        .satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[0].source_offer_id");
                            assertThat(error.getMessage())
                                    .isEqualTo(AiCreditsPolicy.MSG_AI_CREDITS_CHEST_UNAVAILABLE);
                        }));
    }

    @Test
    @DisplayName("AI credits offer without capacity pool: rejected (400) with MSG_OFFER_INCOMPLETE even when flag is on")
    void aiCredits_withoutCapacityPool_should_beRejected() {
        CourseCatalogOfferEntity creditsOffer = aiCredits(51L, 100, null);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(creditsOffer));

        assertThatThrownBy(() -> resolver(true, true, true).resolve(ORG, COURSE, List.of(prize(51L, null))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors()).singleElement()
                        .satisfies(error -> {
                            assertThat(error.getField()).isEqualTo("prizes[0].source_offer_id");
                            assertThat(error.getMessage()).isEqualTo(ChestPrizeResolver.MSG_OFFER_INCOMPLETE);
                        }));
    }

    @Test
    @DisplayName("AI credits flag on and offer has capacity pool: prize is copied with credits_quantity")
    void aiCredits_withFlagOnAndCapacityPool_should_beCopied() {
        UUID poolId = UUID.randomUUID();
        CourseCatalogOfferEntity creditsOffer = aiCredits(52L, 50, poolId);
        when(offerRepository.findByOrganizationIdAndIdInAndCourseId(eq(ORG), anyCollection(), eq(COURSE)))
                .thenReturn(List.of(creditsOffer));

        List<ChestRewardEntity> prizes = resolver(true, true, true).resolve(ORG, COURSE, List.of(prize(52L, ChestRarity.LEGENDARY))).prizes();

        assertThat(prizes).singleElement().satisfies(prize -> {
            assertThat(prize.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
            assertThat(prize.getSourceOfferId()).isEqualTo(52L);
            assertThat(prize.getRarity()).isEqualTo(ChestRarity.LEGENDARY);
            assertThat(prize.getItemSnapshot()).isNotNull();
            assertThat(prize.getItemSnapshot().getItemType()).isEqualTo(ItemType.AI_CREDITS);
            assertThat(prize.getItemSnapshot().getCreditsQuantity()).isEqualTo(50);
            assertThat(prize.getCreditsQuantity()).isEqualTo(50);
        });
    }
}
