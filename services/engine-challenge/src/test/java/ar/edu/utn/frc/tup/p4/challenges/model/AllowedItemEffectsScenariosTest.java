package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Exhaustive behavioral and edge-case test suite for explicit allowed item effects
 * and the deny-by-default paradigm introduced by Catedra correction (G09-HU43).
 */
@DisplayName("G09-HU43: Explicit Allowed Item Effects & Deny-by-Default Scenarios")
class AllowedItemEffectsScenariosTest {

    @Nested
    @DisplayName("1. Deny-by-Default Derivation & Canonical Defaults")
    class DenyByDefaultDerivationTests {

        @Test
        @DisplayName("Default settings have items_allowed=false and empty allowed_item_effects")
        void defaultSettingsDisallowItemsWhenNoEffectsAreConfigured() {
            ChallengeSettings defaults = ChallengeSettings.defaults();

            assertThat(defaults.itemsAllowed()).isFalse();
            assertThat(defaults.allowedItemEffects()).isEmpty();
            assertThat(defaults.maxItemsPerAttempt()).isNull();
        }

        @Test
        @DisplayName("Explicit items_allowed=true with empty effects permits every effect")
        void emptyEffectsListKeepsExplicitItemsAllowed() {
            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, true, List.of(),
                    null, null, null, null, null, null);

            ChallengeSettings normalized = settings.normalized();

            assertThat(normalized.itemsAllowed()).isTrue();
            assertThat(normalized.allowedItemEffects()).isEmpty();
        }

        @Test
        @DisplayName("Null effects list normalizes safely to every effect when items are enabled")
        void nullEffectsListNormalizesToEmptyListAndKeepsItemsAllowed() {
            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, true, null, null, null, null, null, null,
                    null);

            ChallengeSettings normalized = settings.normalized();

            assertThat(normalized.itemsAllowed()).isTrue();
            assertThat(normalized.allowedItemEffects()).isEmpty();
        }

        @Test
        @DisplayName("Non-empty effects list derives items_allowed=true deterministically")
        void singleEffectDerivesItemsAllowedTrue() {
            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), null, null, null, null, null, null);

            ChallengeSettings normalized = settings.normalized();

            assertThat(normalized.itemsAllowed()).isTrue();
            assertThat(normalized.allowedItemEffects()).containsExactly("SHIELD");
        }
    }

    @Nested
    @DisplayName("2. Alias Canonicalization & Cross-System Vocabulary")
    class AliasCanonicalizationTests {

        @ParameterizedTest(name = "Wire code or alias ''{0}'' canonicalizes to standard alias ''{1}''")
        @CsvSource({
            "ABSORB_FAILURE, SHIELD",
            "SHIELD, SHIELD",
            "shield, SHIELD",
            "absorb_failure, SHIELD",
            "XP_MULTIPLIER, BOOST_XP",
            "BOOST_XP, BOOST_XP",
            "boost_xp, BOOST_XP",
            "xp_multiplier, BOOST_XP",
            "COIN_MULTIPLIER, BOOST_COINS",
            "BOOST_COINS, BOOST_COINS",
            "boost_coins, BOOST_COINS",
            "coin_multiplier, BOOST_COINS"
        })
        void verifiesCanonicalAliasMappingAcrossAllSupportedVocabularies(String input, String expectedCanonical) {
            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of(input), null, null, null, null, null, null);

            ChallengeSettings normalized = settings.normalized();

            assertThat(normalized.allowedItemEffects()).containsExactly(expectedCanonical);
            assertThat(normalized.itemsAllowed()).isTrue();
        }

        @Test
        @DisplayName("Deduplicates mixed redundant alias and wire names to single canonical term")
        void deduplicatesAndSortsCrossAliasesAlphabetically() {
            List<String> mixed = List.of(
                    "ABSORB_FAILURE", "SHIELD", "shield",
                    "COIN_MULTIPLIER", "BOOST_COINS",
                    "XP_MULTIPLIER", "BOOST_XP");

            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, mixed, null, null, null, null, null,
                    null);

            ChallengeSettings normalized = settings.normalized();

            assertThat(normalized.allowedItemEffects()).containsExactly(
                    "BOOST_COINS", "BOOST_XP", "SHIELD");
            assertThat(normalized.itemsAllowed()).isTrue();
        }

        @Test
        @DisplayName("Enum AllowedItemEffect maps canonical authoring aliases to exact Accounting wire codes")
        void enumMapsToAuthoringAndAccountingCodesAccurately() {
            assertThat(AllowedItemEffect.SHIELD.canonicalAlias()).isEqualTo("SHIELD");
            assertThat(AllowedItemEffect.SHIELD.accountingCode()).isEqualTo("ABSORB_FAILURE");

            assertThat(AllowedItemEffect.ABSORB_FAILURE.canonicalAlias()).isEqualTo("SHIELD");
            assertThat(AllowedItemEffect.ABSORB_FAILURE.accountingCode()).isEqualTo("ABSORB_FAILURE");

            assertThat(AllowedItemEffect.BOOST_XP.canonicalAlias()).isEqualTo("BOOST_XP");
            assertThat(AllowedItemEffect.BOOST_XP.accountingCode()).isEqualTo("BOOST_XP");

            assertThat(AllowedItemEffect.XP_MULTIPLIER.canonicalAlias()).isEqualTo("BOOST_XP");
            assertThat(AllowedItemEffect.XP_MULTIPLIER.accountingCode()).isEqualTo("XP_MULTIPLIER");

            assertThat(AllowedItemEffect.BOOST_COINS.canonicalAlias()).isEqualTo("BOOST_COINS");
            assertThat(AllowedItemEffect.BOOST_COINS.accountingCode()).isEqualTo("BOOST_COINS");

            assertThat(AllowedItemEffect.COIN_MULTIPLIER.canonicalAlias()).isEqualTo("BOOST_COINS");
            assertThat(AllowedItemEffect.COIN_MULTIPLIER.accountingCode()).isEqualTo("COIN_MULTIPLIER");
        }
    }

    @Nested
    @DisplayName("3. Validation Preconditions & Contradiction Rejection (HTTP 400)")
    class ValidationPreconditionsTests {

        @Test
        @DisplayName("Rejects max_items_per_attempt when allowed_item_effects is empty")
        void rejectsItemLimitWhenNoEffectsAreConfigured() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, List.of(),
                    2, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> SettingsValidation.validate(body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("requires settings.items_allowed");
        }

        @Test
        @DisplayName("Rejects explicit items_allowed=false when allowed_item_effects is non-empty")
        void rejectsExplicitItemsAllowedFalseWhenEffectsAreProvided() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, false,
                    List.of("SHIELD"), null, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> SettingsValidation.validate(body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("requires settings.items_allowed");
        }

        @Test
        @DisplayName("Accepts explicit items_allowed=true when allowed_item_effects is empty")
        void acceptsExplicitItemsAllowedTrueWhenEffectsAreEmpty() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, true, List.of(),
                    null, null, null, null, null, null, null, null);

            ChallengeSettings normalized = SettingsValidation.validate(
                    body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null);

            assertThat(normalized.itemsAllowed()).isTrue();
            assertThat(normalized.allowedItemEffects()).isEmpty();
        }

        @Test
        @DisplayName("Accepts null allowed_item_effects when items are enabled")
        void acceptsNullAllowedItemEffectsWhenItemsAreEnabled() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, true, null,
                    null, null, null, null, null, null, null, null);

            ChallengeSettings normalized = SettingsValidation.validate(
                    body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null);

            assertThat(normalized.itemsAllowed()).isTrue();
            assertThat(normalized.allowedItemEffects()).isEmpty();
        }

        @Test
        @DisplayName("Rejects duplicate item effects in authoring body")
        void rejectsDuplicateAllowedItemEffects() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD", "SHIELD"), null, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> SettingsValidation.validate(body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("contains duplicate effect");
        }

        @Test
        @DisplayName("Rejects duplicate item effects with matching canonical aliases")
        void rejectsDuplicateItemEffectsWithMatchingCanonicalAliases() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD", "ABSORB_FAILURE"), null, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> SettingsValidation.validate(body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("contains duplicate effect");
        }

        @ParameterizedTest(name = "Accepts max_items_per_attempt in valid boundary {0}")
        @ValueSource(ints = {0, 1, 2, 3})
        void acceptsValidMaxItemsPerAttemptWithinBoundary(int maxItems) {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), maxItems, null, null, null, null, null, null, null);

            ChallengeSettings validated = SettingsValidation.validate(
                    body, Set.of(), TimeLimitAction.MARK_LATE, "ON_CORRECTION", null);

            assertThat(validated.maxItemsPerAttempt()).isEqualTo(maxItems);
            assertThat(validated.itemsAllowed()).isTrue();
            assertThat(validated.allowedItemEffects()).containsExactly("SHIELD");
        }
    }

    @Nested
    @DisplayName("4. Change Detection & Version Increment Audit")
    class VersioningAuditTests {

        @Test
        @DisplayName("Altering allowed effects from empty to non-empty registers both effects and items_allowed changes")
        void enablingEffectsRegistersExpectedVersionedFields() {
            ChallengeSettings before = ChallengeSettings.defaults().normalized();
            ChallengeSettings after = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), null, null, null, null, null, null).normalized();

            Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
            after.collectChanges(before, changed);

            assertThat(changed).containsExactlyInAnyOrder(
                    VersionedField.ALLOWED_ITEM_EFFECTS, VersionedField.ITEMS_ALLOWED);
        }

        @Test
        @DisplayName("Saving identical canonical aliases does not produce false version increment")
        void equivalentCrossAliasesProduceNoVersionChanges() {
            // Version 1 had wire codes 'ABSORB_FAILURE'
            ChallengeSettings version1 = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("ABSORB_FAILURE"), null, null, null, null, null, null).normalized();

            // Version 2 saves authoring alias 'SHIELD'
            ChallengeSettings version2 = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), null, null, null, null, null, null).normalized();

            Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
            version2.collectChanges(version1, changed);

            // Because both normalize to ["SHIELD"], no changes are detected
            assertThat(changed).isEmpty();
        }
    }
}
