package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Write-time validation of the item settings of a challenge (G09-HU43). */
class ItemSettingsValidationTest {

    private static ChallengeSettings settings(boolean itemsAllowed, List<String> effects, Integer maxItems) {
        ChallengeSettings base = ChallengeSettings.defaults();
        return new ChallengeSettings(base.latePolicy(), base.latePenaltyPercent(), base.timeLimitMinutes(),
                base.onTimeLimit(), base.cooldownMinutes(), base.gradingMode(), base.maxScore(),
                base.thresholdInclusive(), base.scoreRounding(), base.countedAttempt(), base.coins(), base.xp(),
                base.qualityVariationEnabled(), base.aiAdjustmentEnabled(), itemsAllowed, effects, maxItems,
                base.llmAllowed(), base.llmComplexity(), base.tutorMode(), base.resultsVisibility(),
                base.correctionRelease());
    }

    @Test
    void anExplicitlyDisabledItemsFlagRejectsAnyAllowedEffect() {
        ChallengeSettings withEffects = settings(false, List.of("SHIELD"), null);

        assertThatThrownBy(() -> ItemSettingsValidation.checkItems(withEffects, false))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.allowedItemEffects requires settings.items_allowed");
    }

    @Test
    void disabledItemsRejectAnItemCapPerAttempt() {
        ChallengeSettings withCap = settings(false, List.of(), 2);

        assertThatThrownBy(() -> ItemSettingsValidation.checkItems(withCap, null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.maxItemsPerAttempt requires settings.items_allowed");
    }

    @Test
    void theEffectsCheckOnlyAppliesWhenTheFlagWasExplicitlyFalseInTheRequest() {
        // A null request flag means "not sent": the normalized settings decide, and effects imply items_allowed.
        ChallengeSettings withEffects = settings(true, List.of("SHIELD"), null);

        assertThatCode(() -> ItemSettingsValidation.checkItems(withEffects, null)).doesNotThrowAnyException();
        assertThatCode(() -> ItemSettingsValidation.checkItems(withEffects, true)).doesNotThrowAnyException();
    }

    @Test
    void enabledItemsAcceptACapAndNoEffects() {
        assertThatCode(() -> ItemSettingsValidation.checkItems(settings(true, List.of(), 3), true))
                .doesNotThrowAnyException();
    }

    @Test
    void disabledItemsWithNothingConfiguredAreConsistent() {
        assertThatCode(() -> ItemSettingsValidation.checkItems(settings(false, List.of(), null), false))
                .doesNotThrowAnyException();
    }

    @Test
    void anAbsentEffectListIsAnEmptyList() {
        assertThat(ItemSettingsValidation.effects(null)).isEmpty();
    }

    @Test
    void validEffectsAreReturnedUntouchedIncludingAliasesAndWireCodes() {
        List<String> effects = List.of("SHIELD", "BOOST_XP", "COIN_MULTIPLIER");

        assertThat(ItemSettingsValidation.effects(effects)).isSameAs(effects);
    }

    @Test
    void aNullEffectNameIsRejected() {
        List<String> withNull = new java.util.ArrayList<>();
        withNull.add("SHIELD");
        withNull.add(null);

        assertThatThrownBy(() -> ItemSettingsValidation.effects(withNull))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.allowedItemEffects must not be null");
    }

    @Test
    void anUnknownEffectNameIsRejectedWithTheAllowedValues() {
        assertThatThrownBy(() -> ItemSettingsValidation.effects(List.of("TELEPORT")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("settings.allowedItemEffects must be one of");
    }

    @Test
    void anAliasAndItsWireCodeCountAsTheSameEffect() {
        // SHIELD is the authoring alias of ABSORB_FAILURE, so listing both is a duplicate.
        assertThatThrownBy(() -> ItemSettingsValidation.effects(List.of("SHIELD", "ABSORB_FAILURE")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("contains duplicate effect ABSORB_FAILURE");
        assertThatThrownBy(() -> ItemSettingsValidation.effects(List.of("XP_MULTIPLIER", "BOOST_XP")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("contains duplicate effect BOOST_XP");
    }

    @Test
    void theSameEffectTwiceIsADuplicate() {
        assertThatThrownBy(() -> ItemSettingsValidation.effects(List.of("BOOST_COINS", "BOOST_COINS")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("contains duplicate effect BOOST_COINS");
    }

    @Test
    void moreEffectsThanTheCatalogHoldsIsRejectedBeforeLookingAtEachOne() {
        List<String> tooMany = List.of("SHIELD", "BOOST_XP", "BOOST_COINS", "ABSORB_FAILURE", "XP_MULTIPLIER",
                "COIN_MULTIPLIER", "SHIELD");

        assertThatThrownBy(() -> ItemSettingsValidation.effects(tooMany))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("must list at most 6 effects");
    }
}
