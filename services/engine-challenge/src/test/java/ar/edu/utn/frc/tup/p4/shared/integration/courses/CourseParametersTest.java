package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseParameterResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Validates the Courses parameter snapshot parser without transport. */
class CourseParametersTest {

    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Map<String, Integer> VALID_XP = Map.of("easy", 100, "medium", 250, "hard", 500);
    private static final Map<String, Integer> VALID_COMPLEXITY = Map.of("low", 10, "medium", 20, "high", 30);
    private static final Map<String, Integer> VALID_COINS = Map.of("mandatory", 100, "optional", 50);
    private static final Map<String, Integer> VALID_VERSIONS = Map.of(
            CourseParameters.PAR_01, 1, CourseParameters.PAR_02, 1, CourseParameters.PAR_03, 1,
            CourseParameters.PAR_04, 1, CourseParameters.PAR_05, 1, CourseParameters.PAR_13, 1);

    @Test
    void globalCatalogParsesEveryConsumedValueAndVersion() {
        CourseParameters parameters = CourseParameters.fromGlobal(globalCatalog());

        assertThat(parameters.xpByDifficulty())
                .containsExactlyInAnyOrderEntriesOf(Map.of("easy", 100, "medium", 250, "hard", 500));
        assertThat(parameters.personalizedXpByComplexity())
                .containsExactlyInAnyOrderEntriesOf(Map.of("low", 10, "medium", 20, "high", 30));
        assertThat(parameters.coinsByRequirement())
                .containsExactlyInAnyOrderEntriesOf(Map.of("mandatory", 100, "optional", 50));
        assertThat(parameters.qualityVariationPercent()).isEqualTo(15);
        assertThat(parameters.aiBonusPenaltyPercent()).isEqualTo(20);
        assertThat(parameters.maxRetries()).isEqualTo(3);
        assertThat(parameters.versions()).hasSize(6).containsEntry(CourseParameters.PAR_03, 1);
        assertThat(parameters.configurationRevision()).isNull();
    }

    @Test
    void globalCatalogPreservesCustomPar01DifficultyKeys() {
        Map<String, Object> withCustom = Map.of(
                "easy", 100, "medium", 250, "hard", 500, "expert", 800, "introductory", 50);
        CourseParameters parameters = CourseParameters.fromGlobal(globalWith(CourseParameters.PAR_01, withCustom));

        assertThat(parameters.xpByDifficulty())
                .containsEntry("expert", 800)
                .containsEntry("introductory", 50)
                .containsEntry("easy", 100);
    }

    @Test
    void globalCatalogRequiresEveryConsumedKey() {
        List<CourseParameterResponse> incomplete = globalCatalog().stream()
                .filter(response -> !CourseParameters.PAR_03.equals(response.key()))
                .toList();

        assertInvalidGlobal(incomplete);
    }

    @Test
    void globalCatalogRejectsDuplicateConsumedKeys() {
        List<CourseParameterResponse> duplicated = new ArrayList<>(globalCatalog());
        duplicated.add(new CourseParameterResponse(
                CourseParameters.PAR_01, Map.of("easy", 100, "medium", 250, "hard", 500), 2));

        assertInvalidGlobal(duplicated);
    }

    @Test
    void globalCatalogIgnoresParametersTheEngineDoesNotConsume() {
        List<CourseParameterResponse> withUnknown = new ArrayList<>(globalCatalog());
        withUnknown.add(new CourseParameterResponse("PAR-20", 48, 1));

        assertThat(CourseParameters.fromGlobal(withUnknown).versions())
                .doesNotContainKey("PAR-20");
    }

    @Test
    void par03RequiresBothRequirementKeys() {
        assertInvalidGlobal(globalWith(CourseParameters.PAR_03, Map.of("mandatory", 100)));
    }

    @Test
    void par03RejectsNegativeAndFractionalAmounts() {
        assertInvalidGlobal(globalWith(
                CourseParameters.PAR_03, Map.of("mandatory", 100, "optional", -1)));
        assertInvalidGlobal(globalWith(
                CourseParameters.PAR_03, Map.of("mandatory", 1.5, "optional", 50)));
    }

    @Test
    void percentagesAndRetriesKeepTheirExistingBounds() {
        assertInvalidGlobal(globalWith(CourseParameters.PAR_04, 101));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_05, -1));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_13, 0));
    }

    @Test
    void globalCatalogRejectsMissingValuesAndNonPositiveVersions() {
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01, null));
        assertInvalidGlobal(globalWithVersion(CourseParameters.PAR_01, 0));
    }

    @Test
    void effectiveCatalogAcceptsRevisionZeroAndMapsGlobalVersions() {
        CourseParameters parameters = CourseParameters.fromConfiguration(configuration(COHORT_ID, 0L), COHORT_ID);

        assertThat(parameters.configurationRevision()).isZero();
        assertThat(parameters.maxRetries()).isEqualTo(3);
        assertThat(parameters.coinsByRequirement()).containsEntry("mandatory", 100);
        assertThat(parameters.versions()).containsEntry(CourseParameters.PAR_01, 1);
    }

    @Test
    void effectiveCatalogRejectsWrongCohortAndInvalidRevisions() {
        assertInvalidConfiguration(configuration(UUID.randomUUID(), 2L));
        assertInvalidConfiguration(configuration(COHORT_ID, null));
        assertInvalidConfiguration(configuration(COHORT_ID, -1L));
        assertInvalidConfiguration(null);
    }

    @Test
    void effectiveCatalogRequiresAllConsumedValuesAndVersions() {
        Map<String, CourseConfigurationResponse.ParameterValue> values =
                new LinkedHashMap<>(configuration(COHORT_ID, 2L).parameters());
        values.remove(CourseParameters.PAR_03);
        assertInvalidConfiguration(new CourseConfigurationResponse(COHORT_ID, 2L, values));
        values.put(CourseParameters.PAR_03, new CourseConfigurationResponse.ParameterValue(null, 1));
        assertInvalidConfiguration(new CourseConfigurationResponse(COHORT_ID, 2L, values));
        values.put(CourseParameters.PAR_03, new CourseConfigurationResponse.ParameterValue(
                Map.of("mandatory", 100, "optional", 50), null));
        assertInvalidConfiguration(new CourseConfigurationResponse(COHORT_ID, 2L, values));
        assertInvalidConfiguration(new CourseConfigurationResponse(COHORT_ID, 2L, null));
    }

    @Test
    void mapsCannotBeChangedThroughTheSnapshot() {
        CourseParameters parameters = CourseParameters.fromGlobal(globalCatalog());

        assertThatThrownBy(() -> parameters.xpByDifficulty().put("easy", 999))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> parameters.coinsByRequirement().put("mandatory", 999))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> parameters.versions().put(CourseParameters.PAR_01, 999))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void globalCatalogRejectsNullCatalogAndNonObjectOrNonNumericValues() {
        assertInvalidGlobal(null);
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01, "not-a-map"));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01, Map.of("easy", 100, "medium", 250)));
        Map<String, Object> blankKey = new LinkedHashMap<>();
        blankKey.put("easy", 100);
        blankKey.put("medium", 250);
        blankKey.put("hard", 500);
        blankKey.put(" ", 10);
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01, blankKey));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01,
                Map.of("easy", "100", "medium", 250, "hard", 500)));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_01,
                Map.of("easy", -1, "medium", 250, "hard", 500)));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_02, "not-a-map"));
        assertInvalidGlobal(globalWith(CourseParameters.PAR_04, "15"));
    }

    @Test
    void effectiveCatalogIncludesValidOptionalKeysAndIgnoresIncompleteOnes() {
        String optionalPresent = CourseParameters.OPTIONAL_KEYS.get(0);
        String optionalIncomplete = CourseParameters.OPTIONAL_KEYS.get(1);
        Map<String, CourseConfigurationResponse.ParameterValue> values =
                new LinkedHashMap<>(configuration(COHORT_ID, 3L).parameters());
        values.put(optionalPresent, new CourseConfigurationResponse.ParameterValue(10, 2));
        values.put(optionalIncomplete, new CourseConfigurationResponse.ParameterValue(10, 0));

        CourseParameters parameters = CourseParameters.fromConfiguration(
                new CourseConfigurationResponse(COHORT_ID, 3L, values), COHORT_ID);

        assertThat(parameters.optionalValues()).containsEntry(optionalPresent, 10)
                .doesNotContainKey(optionalIncomplete);
        assertThat(parameters.optionalVersions()).containsEntry(optionalPresent, 2)
                .doesNotContainKey(optionalIncomplete);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidConstructorArguments")
    void constructorRejectsInvalidBoundsAndMalformedMaps(String expectedMessage, ThrowingCallable construction) {
        assertThatThrownBy(construction)
                .isInstanceOf(CourseServiceUnavailableException.class)
                .rootCause()
                .hasMessageStartingWith(expectedMessage);
    }

    private static Stream<Arguments> invalidConstructorArguments() {
        Map<String, Integer> blankXp = new LinkedHashMap<>(VALID_XP);
        blankXp.put(" ", 10);
        Map<String, Integer> negativeXp = new LinkedHashMap<>(VALID_XP);
        negativeXp.put("easy", -5);
        Map<String, Integer> zeroVersion = new LinkedHashMap<>(VALID_VERSIONS);
        zeroVersion.put(CourseParameters.PAR_01, 0);
        return Stream.of(
                invalid("qualityVariationPercent must be between 0 and 100",
                        () -> withBounds(101, 10, 1, 0L)),
                invalid("aiBonusPenaltyPercent must be between 0 and 100",
                        () -> withBounds(10, -1, 1, 0L)),
                invalid("maxRetries must be positive",
                        () -> withBounds(10, 10, 0, 0L)),
                invalid("configurationRevision must not be negative",
                        () -> withBounds(10, 10, 1, -1L)),
                invalid("xpByDifficulty must contain at least ",
                        () -> withMaps(Map.of("easy", 100), VALID_COMPLEXITY, VALID_VERSIONS)),
                invalid("xpByDifficulty contains a blank key",
                        () -> withMaps(blankXp, VALID_COMPLEXITY, VALID_VERSIONS)),
                invalid("xpByDifficulty.easy must be at least 0",
                        () -> withMaps(negativeXp, VALID_COMPLEXITY, VALID_VERSIONS)),
                invalid("personalizedXpByComplexity must contain exactly ",
                        () -> withMaps(VALID_XP, Map.of("low", 10), VALID_VERSIONS)),
                invalid("versions.PAR-01 must be at least 1",
                        () -> withMaps(VALID_XP, VALID_COMPLEXITY, zeroVersion)));
    }

    private static Arguments invalid(String expectedMessage, ThrowingCallable construction) {
        return Arguments.of(expectedMessage, construction);
    }

    private static CourseParameters withBounds(
            int qualityVariationPercent, int aiBonusPenaltyPercent, int maxRetries, Long revision) {
        return new CourseParameters(VALID_XP, VALID_COMPLEXITY, qualityVariationPercent, aiBonusPenaltyPercent,
                maxRetries, VALID_COINS, VALID_VERSIONS, revision, null, null);
    }

    private static CourseParameters withMaps(
            Map<String, Integer> xp, Map<String, Integer> complexity, Map<String, Integer> versions) {
        return new CourseParameters(xp, complexity, 10, 10, 1, VALID_COINS, versions, null, null, null);
    }

    private static void assertInvalidGlobal(List<CourseParameterResponse> catalog) {
        assertThatThrownBy(() -> CourseParameters.fromGlobal(catalog))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    private static void assertInvalidConfiguration(CourseConfigurationResponse response) {
        assertThatThrownBy(() -> CourseParameters.fromConfiguration(response, COHORT_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    private static List<CourseParameterResponse> globalWith(String key, Object value) {
        return globalCatalog().stream()
                .map(response -> response.key().equals(key)
                        ? new CourseParameterResponse(key, value, response.version())
                        : response)
                .toList();
    }

    private static List<CourseParameterResponse> globalWithVersion(String key, int version) {
        return globalCatalog().stream()
                .map(response -> response.key().equals(key)
                        ? new CourseParameterResponse(key, response.value(), version)
                        : response)
                .toList();
    }

    private static List<CourseParameterResponse> globalCatalog() {
        return List.of(
                new CourseParameterResponse(
                        CourseParameters.PAR_01,
                        Map.of("easy", 100, "medium", 250, "hard", 500), 1),
                new CourseParameterResponse(
                        CourseParameters.PAR_02,
                        Map.of("low", 10, "medium", 20, "high", 30), 1),
                new CourseParameterResponse(
                        CourseParameters.PAR_03,
                        Map.of("mandatory", 100, "optional", 50), 1),
                new CourseParameterResponse(CourseParameters.PAR_04, 15, 1),
                new CourseParameterResponse(CourseParameters.PAR_05, 20, 1),
                new CourseParameterResponse(CourseParameters.PAR_13, 3, 1));
    }

    private static CourseConfigurationResponse configuration(UUID cohortId, Long revision) {
        Map<String, CourseConfigurationResponse.ParameterValue> values = new LinkedHashMap<>();
        for (CourseParameterResponse response : globalCatalog()) {
            values.put(response.key(), new CourseConfigurationResponse.ParameterValue(
                    response.value(), response.version()));
        }
        return new CourseConfigurationResponse(cohortId, revision, values);
    }
}
