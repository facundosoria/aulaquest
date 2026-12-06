package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Scaling rules of PAR-01 and PAR-02 (difficulties and XP) and PAR-09 (level curve):
 * what they accept, what they reject, and the whole-number writing of normalize().
 */
@Tag("unit")
class StructureRulesTest {

    /**
     * Builds a level curve map level_1..level_count, with XP 0, 100, 200...
     *
     * @param count number of levels
     * @return the map, in insertion order
     */
    private static Map<String, Integer> levelMap(int count) {
        Map<String, Integer> levels = new LinkedHashMap<>();
        for (int level = 1; level <= count; level++) {
            levels.put("level_" + level, (level - 1) * 100);
        }
        return levels;
    }

    /**
     * Builds a PAR-01 value: easy, medium, hard (10, 20, 30) and tier4.. up to count.
     *
     * @param count number of difficulties, at least 3
     * @return the map, in insertion order
     */
    private static Map<String, Integer> difficultyMap(int count) {
        Map<String, Integer> difficulties = new LinkedHashMap<>();
        difficulties.put("easy", 10);
        difficulties.put("medium", 20);
        difficulties.put("hard", 30);
        for (int tier = 4; tier <= count; tier++) {
            difficulties.put("tier" + tier, tier * 10);
        }
        return difficulties;
    }

    /**
     * Asserts the rule rejects a well-formed value that breaks a business rule (HTTP 422).
     *
     * @param fragment text the error message must contain
     * @param action the validation to run
     */
    private static void assertRuleBroken(String fragment, Executable action) {
        BusinessRuleViolationException exception = assertThrows(BusinessRuleViolationException.class, action);
        assertTrue(exception.getReason().contains(fragment),
                () -> "Expected reason to contain '" + fragment + "' but was '" + exception.getReason() + "'");
    }

    /**
     * Asserts the rule rejects a value it cannot interpret (HTTP 400).
     *
     * @param fragment text the error message must contain
     * @param action the validation to run
     */
    private static void assertRejected(String fragment, Executable action) {
        InvalidParameterValueException exception = assertThrows(InvalidParameterValueException.class, action);
        assertTrue(exception.getMessage().contains(fragment),
                () -> "Expected message to contain '" + fragment + "' but was '" + exception.getMessage() + "'");
    }

    @Test
    @DisplayName("PAR-01 accepts the base difficulties and an extra one with its own XP")
    void validate_baseDifficultiesPlusCustom_accepted() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01",
                Map.of("easy", 100, "medium", 250, "hard", 500, "legendary", 900)));
    }

    @Test
    @DisplayName("A custom difficulty has no order against the base ones")
    void validate_customDifficultyAboveHard_accepted() {
        // WHEN / THEN: muy_facil grants more than hard and nothing complains
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01",
                Map.of("easy", 100, "medium", 250, "hard", 500, "muy_facil", 900)));
    }

    @Test
    @DisplayName("A difficulty map accepts up to ten difficulties")
    void validate_tenDifficulties_accepted() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01", difficultyMap(10)));
    }

    @Test
    @DisplayName("A difficulty map with eleven difficulties is rejected")
    void validate_elevenDifficulties_rejected() {
        // WHEN / THEN
        assertRuleBroken("allows at most 10 difficulties",
                () -> ParameterRulesByKey.validate("PAR-01", difficultyMap(11)));
    }

    @Test
    @DisplayName("PAR-01 requires easy, medium and hard to stay")
    void validate_missingBaseDifficulty_rejected() {
        // WHEN / THEN
        assertRuleBroken("must keep the difficulties easy, medium, hard",
                () -> ParameterRulesByKey.validate("PAR-01", Map.of("easy", 100, "hard", 500)));
    }

    @Test
    @DisplayName("PAR-02 requires low, medium and high to stay")
    void validate_missingBaseDifficultyInPar02_rejected() {
        // WHEN / THEN
        assertRuleBroken("must keep the difficulties low, medium, high",
                () -> ParameterRulesByKey.validate("PAR-02", Map.of("low", 10, "medium", 20, "legendary", 40)));
    }

    @Test
    @DisplayName("PAR-01 rejects base difficulties whose XP does not grow")
    void validate_baseXpNotGrowing_rejected() {
        // WHEN / THEN: easy was raised above the others
        assertRuleBroken("must increase from easy to medium to hard",
                () -> ParameterRulesByKey.validate("PAR-01", Map.of("easy", 1000, "medium", 250, "hard", 500)));
    }

    @Test
    @DisplayName("PAR-02 rejects base difficulties whose XP does not grow")
    void validate_baseXpNotGrowingInPar02_rejected() {
        // WHEN / THEN
        assertRuleBroken("must increase from low to medium to high",
                () -> ParameterRulesByKey.validate("PAR-02", Map.of("low", 10, "medium", 30, "high", 20)));
    }

    @Test
    @DisplayName("A difficulty XP at the limit is accepted and one above it is rejected")
    void validate_difficultyXpBoundary_acceptsLimitRejectsAbove() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01",
                Map.of("easy", 100, "medium", 250, "hard", 10_000)));
        assertRuleBroken("XP values for PAR-01 must be whole numbers between 0 and 10000",
                () -> ParameterRulesByKey.validate("PAR-01",
                        Map.of("easy", 100, "medium", 250, "hard", 10_001)));
    }

    @Test
    @DisplayName("The 123.123 XP accepted before the cap is now rejected")
    void validate_xpFarAboveCap_rejected() {
        // WHEN / THEN
        assertRuleBroken("must be whole numbers between 0 and 10000",
                () -> ParameterRulesByKey.validate("PAR-01",
                        Map.of("easy", 100, "medium", 250, "hard", 123_123)));
    }

    @Test
    @DisplayName("A negative or fractional difficulty XP is rejected")
    void validate_negativeOrFractionalXp_rejected() {
        // WHEN / THEN
        assertRuleBroken("must be whole numbers", () -> ParameterRulesByKey.validate("PAR-02",
                Map.of("low", -1, "medium", 20, "high", 30)));
        assertRuleBroken("must be whole numbers", () -> ParameterRulesByKey.validate("PAR-02",
                Map.of("low", 2.5, "medium", 20, "high", 30)));
    }

    @Test
    @DisplayName("A difficulty name that starts with a digit is rejected")
    void validate_difficultyNameStartingWithDigit_rejected() {
        // WHEN / THEN
        assertRejected("must start with a letter", () -> ParameterRulesByKey.validate("PAR-01",
                Map.of("easy", 100, "medium", 250, "hard", 500, "1facil", 50)));
    }

    @Test
    @DisplayName("Two difficulties with the same XP are rejected")
    void validate_sameXpInTwoDifficulties_rejected() {
        // WHEN / THEN
        assertRuleBroken("must be different for each difficulty", () -> ParameterRulesByKey.validate("PAR-01",
                Map.of("easy", 100, "medium", 100, "hard", 500)));
    }

    @Test
    @DisplayName("A level curve with eleven levels is rejected, as a map or a list (RF-NIV-04)")
    void validate_elevenLevels_rejected() {
        // GIVEN
        List<Integer> elevenLevels = List.of(0, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000);

        // WHEN / THEN
        assertRuleBroken("allows at most 10 levels",
                () -> ParameterRulesByKey.validate("PAR-09", levelMap(11)));
        assertRuleBroken("allows at most 10 levels",
                () -> ParameterRulesByKey.validate("PAR-09", elevenLevels));
    }

    @Test
    @DisplayName("A level curve sorts keys by their number, so level_10 follows level_2")
    void validate_levelKeysSortedByNumber_accepted() {
        // GIVEN: a map whose text order would put level_10 before level_2
        Map<String, Integer> levels = new LinkedHashMap<>();
        levels.put("level_10", 900);
        for (int level = 1; level <= 9; level++) {
            levels.put("level_" + level, level * 100 - 100);
        }

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levels));
    }

    @Test
    @DisplayName("A level that earns less than the one before is rejected, not corrected")
    void validate_levelBelowThePreviousOne_rejected() {
        // WHEN / THEN: level_2 1000 and level_3 600
        assertRuleBroken("XP must increase strictly", () -> ParameterRulesByKey.validate("PAR-09",
                Map.of("level_1", 0, "level_2", 1000, "level_3", 600)));
    }

    @Test
    @DisplayName("A level curve whose XP does not increase is rejected")
    void validate_nonIncreasingXp_rejected() {
        // WHEN / THEN
        assertRuleBroken("XP must increase strictly",
                () -> ParameterRulesByKey.validate("PAR-09", List.of(0, 500, 500)));
        assertRuleBroken("XP must increase strictly",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_1", 0, "level_2", 300, "level_3", 200)));
    }

    @Test
    @DisplayName("A level key without a number is rejected, even for a single level")
    void validate_levelKeyWithoutNumber_rejected() {
        // WHEN / THEN
        assertRejected("must end with the level number",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("basic", 0, "advanced", 100)));
        assertRejected("must end with the level number",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level", 1)));
    }

    @Test
    @DisplayName("A level curve accepts ten levels")
    void validate_tenLevels_accepted() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levelMap(10)));
    }

    @Test
    @DisplayName("The seeded XP of PAR-01 (V2) is valid")
    void validate_seededPar01_accepted() {
        // GIVEN: the value PAR-01 has since V2
        Map<String, Integer> seed = new LinkedHashMap<>();
        seed.put("easy", 100);
        seed.put("medium", 250);
        seed.put("hard", 500);

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-01", seed));
    }

    @Test
    @DisplayName("The seeded XP of PAR-02 (V2) is valid")
    void validate_seededPar02_accepted() {
        // GIVEN: the value PAR-02 has since V2
        Map<String, Integer> seed = new LinkedHashMap<>();
        seed.put("low", 10);
        seed.put("medium", 20);
        seed.put("high", 30);

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-02", seed));
    }

    @Test
    @DisplayName("The ten predefined levels of the PRD (V32) are valid")
    void validate_prdLevelCurve_accepted() {
        // GIVEN: the curve of PAR-09 in the PRD (Tabla 4, §4.1)
        Map<String, Integer> prdCurve = new LinkedHashMap<>();
        prdCurve.put("level_1", 0);
        prdCurve.put("level_2", 250);
        prdCurve.put("level_3", 600);
        prdCurve.put("level_4", 1100);
        prdCurve.put("level_5", 1800);
        prdCurve.put("level_6", 2800);
        prdCurve.put("level_7", 4200);
        prdCurve.put("level_8", 6000);
        prdCurve.put("level_9", 8500);
        prdCurve.put("level_10", 12000);

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", prdCurve));
    }

    @Test
    @DisplayName("A level curve whose first level is not 0 XP is rejected, as a map or a list")
    void validate_firstLevelNotZero_rejected() {
        // WHEN / THEN: Roadmap reads the curve only if it starts at 0
        assertRuleBroken("first level must start at 0 XP",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_1", 100, "level_2", 200)));
        assertRuleBroken("first level must start at 0 XP",
                () -> ParameterRulesByKey.validate("PAR-09", List.of(100, 200)));
    }

    @Test
    @DisplayName("A level curve with a gap in the level numbers is rejected")
    void validate_levelNumberGap_rejected() {
        // WHEN / THEN: level_3 is missing
        assertRuleBroken("levels must be numbered 1, 2, 3... without gaps",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_1", 0, "level_2", 100, "level_4", 400)));
        assertRuleBroken("levels must be numbered 1, 2, 3... without gaps",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_2", 0, "level_3", 100)));
    }

    @Test
    @DisplayName("A level curve accepts from one up to ten levels, so levels can be deleted")
    void validate_betweenOneAndTenLevels_accepted() {
        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levelMap(1)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", List.of(0)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levelMap(2)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levelMap(9)));
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", List.of(0, 100, 200, 300, 400)));
    }

    @Test
    @DisplayName("A level number with more than six digits is rejected")
    void validate_levelNumberTooLong_rejected() {
        // WHEN / THEN: level_1234567 must not be read as 234567
        assertRejected("must end with the level number",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_1234567", 100, "level_2", 200)));
    }

    @Test
    @DisplayName("Two levels with the same number are rejected")
    void validate_duplicateLevelNumber_rejected() {
        // WHEN / THEN
        assertRuleBroken("has two levels with the same number",
                () -> ParameterRulesByKey.validate("PAR-09", Map.of("level_1", 100, "nivel_1", 200)));
    }

    @Test
    @DisplayName("A level curve accepts level objects with xpRequerida that increase")
    void validate_levelObjectsIncreasing_accepted() {
        // GIVEN
        List<Map<String, Object>> levels = new ArrayList<>();
        for (int level = 1; level <= 10; level++) {
            levels.add(Map.of("nivel", level, "xpRequerida", (level - 1) * 500));
        }

        // WHEN / THEN
        assertDoesNotThrow(() -> ParameterRulesByKey.validate("PAR-09", levels));
    }

    @Test
    @DisplayName("A level curve object with a decreasing xpRequerida is rejected")
    void validate_levelObjectsDecreasing_rejected() {
        // GIVEN
        List<Map<String, Object>> levels = List.of(
                Map.of("nivel", 1, "xpRequerida", 0),
                Map.of("nivel", 2, "xpRequerida", 500),
                Map.of("nivel", 3, "xpRequerida", 400));

        // WHEN / THEN
        assertRuleBroken("XP must increase strictly",
                () -> ParameterRulesByKey.validate("PAR-09", levels));
    }

    @Test
    @DisplayName("A level with a null XP is rejected with a rule message, not a null pointer")
    void validate_nullLevelXp_rejectedWithRuleMessage() {
        // GIVEN
        Map<String, Object> level = new LinkedHashMap<>();
        level.put("level_1", null);

        // WHEN / THEN
        assertRejected("must be a number or an object with xpRequerida",
                () -> ParameterRulesByKey.validate("PAR-09", List.of(level)));
    }

    @Test
    @DisplayName("Whole decimals are written as integers in PAR-01")
    void normalize_wholeDecimalsInPar01_writtenAsLong() {
        // GIVEN
        Map<String, Number> sent = new LinkedHashMap<>();
        sent.put("easy", 100.0);
        sent.put("medium", 250);
        sent.put("hard", new BigDecimal("500.00"));

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-01", sent);

        // THEN
        assertEquals(100L, result.get("easy"));
        assertEquals(250, result.get("medium"));
        assertEquals(500L, result.get("hard"));
    }

    @Test
    @DisplayName("Whole decimals are written as integers in a level list and in level objects")
    void normalize_wholeDecimalsInPar09_writtenAsLong() {
        // GIVEN
        List<Object> sent = List.of(0.0, Map.of("nivel", 2, "xpRequerida", 500.0));

        // WHEN
        List<?> result = (List<?>) ParameterValueRules.normalize("PAR-09", sent);

        // THEN
        assertEquals(0L, result.get(0));
        assertEquals(500L, ((Map<?, ?>) result.get(1)).get("xpRequerida"));
    }

    @Test
    @DisplayName("A decimal that is not whole is kept so validation rejects it")
    void normalize_fractionalXp_keptAsSent() {
        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-02",
                Map.of("low", 2.5, "medium", 20, "high", 30));

        // THEN
        assertEquals(2.5, result.get("low"));
    }

    @Test
    @DisplayName("Normalizing never reorders: the XP comes back as it was sent")
    void normalize_difficultiesOutOfOrder_notReordered() {
        // GIVEN
        Map<String, Integer> sent = new LinkedHashMap<>();
        sent.put("easy", 1000);
        sent.put("medium", 250);
        sent.put("hard", 500);

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-01", sent);

        // THEN
        assertEquals(1000, result.get("easy"));
        assertEquals(250, result.get("medium"));
        assertEquals(500, result.get("hard"));
    }

    @Test
    @DisplayName("A key without whole-number rules and a null value come back unchanged")
    void normalize_keyWithoutRuleOrNullValue_unchanged() {
        // GIVEN
        Map<String, Integer> sent = new LinkedHashMap<>();
        sent.put("a", 3);

        // WHEN / THEN
        assertSame(sent, ParameterValueRules.normalize("PAR-14", sent));
        assertNull(ParameterValueRules.normalize("PAR-01", null));
    }
}
