package ar.edu.utn.frc.tup.p4.challenges.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Persistence mapping and column serialization tests for explicit item effects
 * across ChallengeVersionEntity and normalized ChallengeSettings (G09-HU43).
 */
@DisplayName("G09-HU43: Version Settings Columns Item Effects Persistence")
class VersionSettingsColumnsItemEffectsTest {

    @Nested
    @DisplayName("1. Entity Column Reading into Settings")
    class ColumnReadingTests {

        /**
         * Verifies null or blank column values normalize to deny-by-default.
         *
         * @param columnValue raw database column string
         */
        @ParameterizedTest(name = "Reads blank column ''{0}'' as empty effects and items_allowed=false")
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "  ,  ", "\t", "\n"})
        void blankColumnNormalizesToDisallowedItems(String columnValue) {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            row.setAllowedItemEffects(columnValue);

            ChallengeSettings settings = VersionSettingsColumns.read(row);

            assertThat(settings.itemsAllowed()).isFalse();
            assertThat(settings.allowedItemEffects()).isEmpty();
        }

        /**
         * Verifies parsing of well-formed comma-separated effect column.
         */
        @Test
        @DisplayName("Parses comma-separated canonical effects from entity column")
        void parsesCommaSeparatedEffectsFromEntity() {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            row.setAllowedItemEffects("SHIELD,BOOST_XP");
            row.setItemsAllowed(true);
            row.setMaxItemsPerAttempt(2);

            ChallengeSettings settings = VersionSettingsColumns.read(row);

            assertThat(settings.itemsAllowed()).isTrue();
            assertThat(settings.allowedItemEffects()).containsExactly("BOOST_XP", "SHIELD");
            assertThat(settings.maxItemsPerAttempt()).isEqualTo(2);
        }

        /**
         * Verifies trimming and deduplication of whitespace and empty tokens.
         */
        @Test
        @DisplayName("Cleanses whitespace and empty segments from column string")
        void cleansesWhitespaceAndEmptyTokens() {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            row.setAllowedItemEffects("  SHIELD  , ,  BOOST_COINS , BOOST_XP  ");

            ChallengeSettings settings = VersionSettingsColumns.read(row);

            assertThat(settings.itemsAllowed()).isTrue();
            assertThat(settings.allowedItemEffects())
                    .containsExactly("BOOST_COINS", "BOOST_XP", "SHIELD");
        }

        /**
         * Verifies legacy Accounting codes in column are canonicalized to aliases.
         */
        @Test
        @DisplayName("Canonicalizes legacy Accounting codes stored in column to authoring aliases")
        void canonicalizesLegacyAccountingCodesToAuthoringAliases() {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            row.setAllowedItemEffects("ABSORB_FAILURE,XP_MULTIPLIER,COIN_MULTIPLIER");

            ChallengeSettings settings = VersionSettingsColumns.read(row);

            assertThat(settings.itemsAllowed()).isTrue();
            assertThat(settings.allowedItemEffects())
                    .containsExactly("BOOST_COINS", "BOOST_XP", "SHIELD");
        }
    }

    @Nested
    @DisplayName("2. Settings Writing to Entity Columns")
    class ColumnWritingTests {

        /**
         * Verifies writing settings with empty effects sets column to empty string.
         */
        @Test
        @DisplayName("Writes empty effects list as empty string and items_allowed=false")
        void writesEmptyEffectsListAsEmptyString() {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            ChallengeSettings settings = ChallengeSettings.defaults();

            VersionSettingsColumns.write(row, settings);

            assertThat(row.getAllowedItemEffects()).isEmpty();
            assertThat(row.getItemsAllowed()).isFalse();
            assertThat(row.getMaxItemsPerAttempt()).isNull();
        }

        /**
         * Verifies writing settings with configured effects sets joined column.
         */
        @Test
        @DisplayName("Writes configured effects list joined by comma and items_allowed=true")
        void writesConfiguredEffectsJoinedByComma() {
            ChallengeVersionEntity row = new ChallengeVersionEntity();
            ChallengeSettings settings = new ChallengeSettings(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    List.of("SHIELD", "BOOST_XP"), 1, null, null, null, null, null)
                    .normalized();

            VersionSettingsColumns.write(row, settings);

            assertThat(row.getAllowedItemEffects()).isEqualTo("BOOST_XP,SHIELD");
            assertThat(row.getItemsAllowed()).isTrue();
            assertThat(row.getMaxItemsPerAttempt()).isEqualTo(1);
        }

        /**
         * Verifies bidirectional round-trip between entity and settings is idempotent.
         */
        @Test
        @DisplayName("Bidirectional round-trip persistence maintains exact state")
        void bidirectionalRoundTripIsIdempotent() {
            ChallengeVersionEntity originalRow = new ChallengeVersionEntity();
            originalRow.setAllowedItemEffects("BOOST_XP,SHIELD");
            originalRow.setItemsAllowed(true);
            originalRow.setMaxItemsPerAttempt(2);

            ChallengeSettings readSettings = VersionSettingsColumns.read(originalRow);

            ChallengeVersionEntity targetRow = new ChallengeVersionEntity();
            VersionSettingsColumns.write(targetRow, readSettings);

            assertThat(targetRow.getAllowedItemEffects()).isEqualTo("BOOST_XP,SHIELD");
            assertThat(targetRow.getItemsAllowed()).isTrue();
            assertThat(targetRow.getMaxItemsPerAttempt()).isEqualTo(2);

            ChallengeSettings secondaryRead = VersionSettingsColumns.read(targetRow);
            assertThat(secondaryRead).isEqualTo(readSettings);
        }
    }
}
