package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.model.DefinitionValidation;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * End-to-end integration and behavioral contract test suite for explicit
 * item selection and deny-by-default rules per challenge (G09-HU43).
 */
@DisplayName("G09-HU43: Challenge Settings Allowed Item Effects Integration")
class ChallengeSettingsAllowedEffectsIntegrationTest {

    private CourseParametersProvider parameters;
    private DefinitionValidation validation;

    @BeforeEach
    void setUp() {
        parameters = mock(CourseParametersProvider.class);
        when(parameters.current()).thenReturn(new CourseParameters(
                Map.of("easy", 100, "medium", 200, "hard", 300),
                Map.of("low", 100, "medium", 200, "high", 300),
                15, 20, 3,
                Map.of("mandatory", 5, "optional", 2),
                Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1,
                        "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
                null, null, null));
        validation = new DefinitionValidation(parameters);
    }

    @Nested
    @DisplayName("1. Authoring and Default Settings Scenarios")
    class AuthoringDefaultsTests {

        /**
         * Verifies that when settings body is absent, defaults disallow items.
         */
        @Test
        @DisplayName("Absent settings body normalizes to deny-by-default item policy")
        void absentSettingsBodyNormalizesToDisallowedItems() {
            ChallengeSettings settings = validation.settings(null, ChallengeType.THEORETICAL);

            assertThat(settings.itemsAllowed()).isFalse();
            assertThat(settings.allowedItemEffects()).isEmpty();
            assertThat(settings.maxItemsPerAttempt()).isNull();
        }

        /**
         * Verifies that empty settings body normalizes to deny-by-default.
         */
        @Test
        @DisplayName("Empty settings body yields items_allowed=false")
        void emptySettingsBodyNormalizesToDisallowedItems() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, List.of(),
                    null, null, null, null, null, null, null, null);

            ChallengeSettings settings = validation.settings(body, ChallengeType.PRACTICAL);

            assertThat(settings.itemsAllowed()).isFalse();
            assertThat(settings.allowedItemEffects()).isEmpty();
            assertThat(settings.maxItemsPerAttempt()).isNull();
        }

        /**
         * Verifies explicit item effects activate items_allowed=true.
         */
        @Test
        @DisplayName("Explicit item effects configure items_allowed=true with allowlist")
        void explicitEffectsEnableItemsAllowed() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), 1, null, null, null, null, null, null, null);

            ChallengeSettings settings = validation.settings(body, ChallengeType.THEORETICAL);

            assertThat(settings.itemsAllowed()).isTrue();
            assertThat(settings.allowedItemEffects()).containsExactly("SHIELD");
            assertThat(settings.maxItemsPerAttempt()).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("2. Alias Canonicalization and Deduplication")
    class AliasCanonicalizationTests {

        /**
         * Verifies that mixed aliases are canonicalized and deduplicated.
         */
        @Test
        @DisplayName("Normalizes legacy and modern aliases to sorted canonical vocabulary")
        void normalizesLegacyAndModernAliasesToCanonicalTerms() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("ABSORB_FAILURE", "XP_MULTIPLIER", "COIN_MULTIPLIER"),
                    3, null, null, null, null, null, null, null);

            ChallengeSettings settings = validation.settings(body, ChallengeType.THEORETICAL);

            assertThat(settings.itemsAllowed()).isTrue();
            assertThat(settings.allowedItemEffects())
                    .containsExactly("BOOST_COINS", "BOOST_XP", "SHIELD");
            assertThat(settings.maxItemsPerAttempt()).isEqualTo(3);
        }

        /**
         * Verifies editing with equivalent alias does not cause spurious change.
         */
        @Test
        @DisplayName("Transition between equivalent aliases triggers zero change fields")
        void transitionBetweenEquivalentAliasesYieldsNoChangedFields() {
            ChallengeSettings before = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("ABSORB_FAILURE"), null, null, null, null, null, null)
                    .normalized();

            ChallengeSettings after = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), null, null, null, null, null, null)
                    .normalized();

            Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
            after.collectChanges(before, changed);

            assertThat(changed).isEmpty();
        }

        /**
         * Verifies enabling effects registers both fields in change audit.
         */
        @Test
        @DisplayName("Transition from empty to enabled registers effects and items_allowed")
        void transitionFromEmptyToEnabledRegistersBothFields() {
            ChallengeSettings before = ChallengeSettings.defaults();
            ChallengeSettings after = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("BOOST_XP"), 2, null, null, null, null, null)
                    .normalized();

            Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
            after.collectChanges(before, changed);

            assertThat(changed).contains(
                    VersionedField.ALLOWED_ITEM_EFFECTS,
                    VersionedField.ITEMS_ALLOWED,
                    VersionedField.MAX_ITEMS_PER_ATTEMPT);
        }
    }

    @Nested
    @DisplayName("3. Rejection and Precondition Validation (HTTP 400)")
    class RejectionScenariosTests {

        /**
         * Verifies rejection of unknown item effect name.
         */
        @Test
        @DisplayName("Rejects unrecognized item effect identifier")
        void rejectsUnrecognizedItemEffect() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("INVISIBILITY_CLOAK"), null, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> validation.settings(body, ChallengeType.THEORETICAL))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("allowedItemEffects");
        }

        /**
         * Verifies rejection of max_items when items are disabled.
         */
        @Test
        @DisplayName("Rejects max_items_per_attempt when items are disabled")
        void rejectsMaxItemsWithoutConfiguredEffects() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, List.of(),
                    2, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> validation.settings(body, ChallengeType.THEORETICAL))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("maxItemsPerAttempt")
                    .hasMessageContaining("requires settings.items_allowed");
        }

        /**
         * Verifies rejection of explicit items_allowed=false with effects.
         */
        @Test
        @DisplayName("Rejects contradictory items_allowed=false when effects are passed")
        void rejectsContradictoryItemsAllowedFalseWithEffects() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, false,
                    List.of("SHIELD"), null, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> validation.settings(body, ChallengeType.THEORETICAL))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("allowedItemEffects")
                    .hasMessageContaining("requires settings.items_allowed");
        }

        /**
         * Verifies rejection of negative max_items_per_attempt.
         */
        @Test
        @DisplayName("Rejects negative max_items_per_attempt")
        void rejectsNegativeMaxItemsPerAttempt() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), -1, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> validation.settings(body, ChallengeType.THEORETICAL))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("maxItemsPerAttempt");
        }

        /**
         * Verifies rejection when max_items_per_attempt exceeds maximum of 3.
         *
         * @param invalidCount item count exceeding maximum
         */
        @ParameterizedTest(name = "Rejects max_items_per_attempt {0} exceeding ceiling")
        @ValueSource(ints = {4, 5, 10, 100})
        void rejectsExceedingMaxItemsCeiling(int invalidCount) {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), invalidCount, null, null, null, null, null, null, null);

            assertThatThrownBy(() -> validation.settings(body, ChallengeType.THEORETICAL))
                    .isInstanceOf(ValidationException.class)
                    .hasMessageContaining("maxItemsPerAttempt");
        }
    }

    @Nested
    @DisplayName("4. Policy Derivation and Item Reservation Alignment")
    class PolicyDerivationAlignmentTests {

        /**
         * Verifies policy created from settings with items allows configured effects.
         */
        @Test
        @DisplayName("ItemReservationPolicy matches validated challenge settings")
        void policyDerivedFromSettingsEnforcesExplicitEffects() {
            ChallengeSettingsBody body = new ChallengeSettingsBody(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD"), 1, null, null, null, null, null, null, null);

            ChallengeSettings settings = validation.settings(body, ChallengeType.THEORETICAL);
            ItemReservationPolicy policy = new ItemReservationPolicy(
                    settings.itemsAllowed(), settings.allowedItemEffects(), settings.maxItemsPerAttempt());

            assertThat(policy.itemsAllowed()).isTrue();
            assertThat(policy.permitsEffect("SHIELD")).isTrue();
            assertThat(policy.permitsEffect("shield")).isTrue();
            assertThat(policy.permitsEffect("BOOST_XP")).isFalse();
            assertThat(policy.permitsEffect("BOOST_COINS")).isFalse();
            assertThat(policy.permitsCount(0)).isTrue();
            assertThat(policy.permitsCount(1)).isTrue();
            assertThat(policy.permitsCount(2)).isFalse();
        }

        /**
         * Verifies policy created from default settings disallows all items.
         */
        @Test
        @DisplayName("ItemReservationPolicy from default settings disallows all effects")
        void policyDerivedFromDefaultsDisallowsAllItems() {
            ChallengeSettings defaults = ChallengeSettings.defaults();
            ItemReservationPolicy policy = new ItemReservationPolicy(
                    defaults.itemsAllowed(), defaults.allowedItemEffects(), defaults.maxItemsPerAttempt());

            assertThat(policy.itemsAllowed()).isFalse();
            assertThat(policy.allowedEffects()).isEmpty();
            assertThat(policy.permitsEffect("SHIELD")).isFalse();
            assertThat(policy.permitsEffect("BOOST_XP")).isFalse();
            assertThat(policy.permitsCount(0)).isTrue();
            assertThat(policy.permitsCount(1)).isFalse();
        }
    }
}
