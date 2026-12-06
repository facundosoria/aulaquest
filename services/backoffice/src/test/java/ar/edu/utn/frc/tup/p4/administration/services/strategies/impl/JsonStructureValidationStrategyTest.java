package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("JsonStructureValidationStrategy Tests")
class JsonStructureValidationStrategyTest {

    /** Code of a value that breaks a business rule of its key, which the PUT answers with 422. */
    private static final String BUSINESS_RULE_VIOLATION = "BUSINESS_RULE_VIOLATION";

    private JsonStructureValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new JsonStructureValidationStrategy();
    }

    @Test
    @DisplayName("supports should return true for OBJECT and JSON_STRUCTURE synonym")
    void supports_objectAndJsonStructureTypes_returnsTrue() {
        // GIVEN / WHEN / THEN
        assertTrue(strategy.supports("OBJECT"));
        assertTrue(strategy.supports("object"));
        assertTrue(strategy.supports("JSON_STRUCTURE"));
        assertTrue(strategy.supports("json_structure"));
        assertFalse(strategy.supports("INTEGER"));
    }

    @Test
    @DisplayName("validate should accept valid JSON map without rules")
    void validate_validMap_accepts() {
        // GIVEN
        String key = "test.object";
        Map<String, Object> map = Map.of("key1", "val1", "key2", 100);

        // WHEN
        ValidationResult result = strategy.validate(key, map, null);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should reject null")
    void validate_nullValue_returnsInvalid() {
        // GIVEN
        String key = "test.object";

        // WHEN
        ValidationResult result = strategy.validate(key, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
        assertEquals("Parameter value cannot be null for test.object", result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject non-map value")
    void validate_nonMapValue_returnsInvalid() {
        // GIVEN
        String key = "test.object";

        // WHEN
        ValidationResult result = strategy.validate(key, "not a map", null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
        assertTrue(result.getErrors().get(0).getMessage().contains("must be a JSON object/map"));
    }

    @Test
    @DisplayName("validate should enforce required keys")
    void validate_missingRequiredKeys_returnsInvalid() {
        // GIVEN
        String key = "test.object";
        Map<String, Object> map = Map.of("easy", 100);
        Map<String, Object> rules = Map.of("required_keys", List.of("easy", "medium", "hard"));

        // WHEN
        ValidationResult result = strategy.validate(key, map, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(2, result.getErrors().size());
        assertEquals(ValidationErrorCode.REQUIRED_FIELD_MISSING, result.getErrors().get(0).getCode());
        assertEquals("medium", result.getErrors().get(0).getField());
        assertEquals("hard", result.getErrors().get(1).getField());
    }

    @Test
    @DisplayName("validate should accept when all required keys are present")
    void validate_allRequiredKeysPresent_accepts() {
        // GIVEN
        String key = "test.object";
        Map<String, Object> map = Map.of("easy", 100, "medium", 250, "hard", 500);
        Map<String, Object> rules = Map.of("required_keys", List.of("easy", "medium", "hard"));

        // WHEN
        ValidationResult result = strategy.validate(key, map, rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should enforce property count boundaries")
    void validate_propertyCountLimits_returnsInvalid() {
        // GIVEN
        String key = "test.object";
        Map<String, Object> map = Map.of("k1", 1, "k2", 2, "k3", 3);

        Map<String, Object> minRules = Map.of("min_properties", 4);
        Map<String, Object> maxRules = Map.of("max_properties", 2);

        // WHEN / THEN
        ValidationResult resMin = strategy.validate(key, map, minRules);
        assertFalse(resMin.isValid());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, resMin.getErrors().get(0).getCode());
        assertTrue(resMin.getErrors().get(0).getMessage().contains("requires at least 4 properties"));

        ValidationResult resMax = strategy.validate(key, map, maxRules);
        assertFalse(resMax.isValid());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, resMax.getErrors().get(0).getCode());
        assertTrue(resMax.getErrors().get(0).getMessage().contains("allows at most 2 properties"));
    }

    @Test
    @DisplayName("validate should enforce numeric value limits on map entries")
    void validate_numericValueLimits_returnsInvalid() {
        // GIVEN
        String key = "test.object";
        Map<String, Object> map = Map.of("p1", 5, "p2", 150);
        Map<String, Object> rules = Map.of("value_min", 10.0, "value_max", 100.0);

        // WHEN
        ValidationResult result = strategy.validate(key, map, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(2, result.getErrors().size());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(0).getCode());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, result.getErrors().get(1).getCode());
    }

    @Test
    @DisplayName("validate should enforce initial_lives <= max_lives relation")
    void validate_livesRelation_enforced() {
        // GIVEN
        String key = "PAR-12";
        Map<String, Object> validMap = Map.of("initial_lives", 3, "max_lives", 5);
        Map<String, Object> invalidMap = Map.of("initial_lives", 6, "max_lives", 5);
        Map<String, Object> negativeMap = Map.of("initial_lives", -1, "max_lives", 5);

        // WHEN / THEN
        ValidationResult validRes = strategy.validate(key, validMap, null);
        assertTrue(validRes.isValid());

        ValidationResult invalidRes = strategy.validate(key, invalidMap, null);
        assertFalse(invalidRes.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, invalidRes.getErrors().get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10", invalidRes.getErrors().get(0).getMessage());

        ValidationResult negativeRes = strategy.validate(key, negativeMap, null);
        assertFalse(negativeRes.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, negativeRes.getErrors().get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10", negativeRes.getErrors().get(0).getMessage());

        Map<String, Object> above10Map = Map.of("initial_lives", 3, "max_lives", 11);
        ValidationResult above10Res = strategy.validate(key, above10Map, null);
        assertFalse(above10Res.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, above10Res.getErrors().get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10", above10Res.getErrors().get(0).getMessage());

        Map<String, Object> decimalMap = Map.of("initial_lives", 2.5, "max_lives", 5);
        ValidationResult decimalRes = strategy.validate(key, decimalMap, null);
        assertFalse(decimalRes.isValid());
        assertEquals(ValidationErrorCode.NOT_WHOLE_NUMBER, decimalRes.getErrors().get(0).getCode());

        // With canonical rule definition ("rule": "lives") as configured in V35:
        Map<String, Object> livesRuleDef = Map.of("type", "object", "rule", "lives");
        ValidationResult withDefValid = strategy.validate(key, Map.of("initial_lives", 10, "max_lives", 10), livesRuleDef);
        assertTrue(withDefValid.isValid());

        ValidationResult withDefAbove10 = strategy.validate(key, Map.of("initial_lives", 3, "max_lives", 11), livesRuleDef);
        assertFalse(withDefAbove10.isValid());
        assertEquals(1, withDefAbove10.getErrors().size(), "Must emit exactly ONE canonical error, without duplicates");
        assertEquals("value", withDefAbove10.getErrors().get(0).getField());
        assertEquals(ValidationErrorCode.RULE_VIOLATION, withDefAbove10.getErrors().get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10 (integers)",
                withDefAbove10.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject non-numeric values in lives relation")
    void validate_livesRelation_nonNumeric_returnsInvalid() {
        // GIVEN
        String key = "PAR-12";
        Map<String, Object> nonNumericMap = Map.of("initial_lives", "abc", "max_lives", 5);

        // WHEN
        ValidationResult result = strategy.validate(key, nonNumericMap, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should enforce average <= dimension relation")
    void validate_toleranceRelation_enforced() {
        // GIVEN
        String key = "PAR-14";
        Map<String, Object> validMap = Map.of("average", 5, "dimension", 10);
        Map<String, Object> invalidMap = Map.of("average", 15, "dimension", 10);
        Map<String, Object> zeroMap = Map.of("average", 0, "dimension", 10);

        // WHEN / THEN
        ValidationResult validRes = strategy.validate(key, validMap, null);
        assertTrue(validRes.isValid());

        ValidationResult invalidRes = strategy.validate(key, invalidMap, null);
        assertFalse(invalidRes.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, invalidRes.getErrors().get(0).getCode());
        assertEquals("Value for PAR-14 must satisfy 0 < average <= dimension <= 100", invalidRes.getErrors().get(0).getMessage());

        ValidationResult zeroRes = strategy.validate(key, zeroMap, null);
        assertFalse(zeroRes.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, zeroRes.getErrors().get(0).getCode());
        assertEquals("Value for PAR-14 must satisfy 0 < average <= dimension <= 100", zeroRes.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should reject non-numeric values in tolerance relation")
    void validate_toleranceRelation_nonNumeric_returnsInvalid() {
        // GIVEN
        String key = "PAR-14";
        Map<String, Object> nonNumericMap = Map.of("average", "invalid", "dimension", 10);

        // WHEN
        ValidationResult result = strategy.validate(key, nonNumericMap, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should accept default values for all structural seed rules")
    void validate_structuralSeedRules_acceptsValidDefaultValues() {
        // GIVEN: canonical seeds for PAR-01, PAR-02, PAR-03, PAR-07, PAR-09, PAR-12, PAR-14
        Map<String, Object> diffXpRule = Map.of("rule", "difficulty_xp");
        Map<String, Object> par01Default = Map.of("easy", 100, "medium", 250, "hard", 500);
        Map<String, Object> par02Default = Map.of("low", 10, "medium", 20, "high", 30);

        Map<String, Object> catalogRule = Map.of("rule", "catalog_amount");
        Map<String, Object> par03Default = Map.of("mandatory", 100, "optional", 50);
        Map<String, Object> par07Default = Map.of("avatarBorder", 150, "badgeGlow", 300, "titleColor", 500);

        Map<String, Object> levelCurveRule = Map.of("rule", "level_curve");
        Map<String, Object> par09Default = Map.of(
                "level_1", 0, "level_2", 250, "level_3", 600, "level_4", 1100, "level_5", 1800,
                "level_6", 2800, "level_7", 4200, "level_8", 6000, "level_9", 8500, "level_10", 12000
        );

        Map<String, Object> livesRule = Map.of("rule", "lives");
        Map<String, Object> par12Default = Map.of("initial_lives", 3, "max_lives", 3);

        Map<String, Object> toleranceRule = Map.of("rule", "tolerance");
        Map<String, Object> par14Default = Map.of("average", 5, "dimension", 10);

        // WHEN / THEN: all valid seeds pass
        assertTrue(strategy.validate("PAR-01", par01Default, diffXpRule).isValid());
        assertTrue(strategy.validate("PAR-02", par02Default, diffXpRule).isValid());
        assertTrue(strategy.validate("PAR-03", par03Default, catalogRule).isValid());
        assertTrue(strategy.validate("PAR-07", par07Default, catalogRule).isValid());
        assertTrue(strategy.validate("PAR-09", par09Default, levelCurveRule).isValid());
        assertTrue(strategy.validate("PAR-12", par12Default, livesRule).isValid());
        assertTrue(strategy.validate("PAR-14", par14Default, toleranceRule).isValid());
    }

    @Test
    @DisplayName("validate should reject invalid values for each structural seed rule")
    void validate_structuralSeedRules_rejectsInvalidValues() {
        // GIVEN: rules and invalid values
        Map<String, Object> diffXpRule = Map.of("rule", "difficulty_xp");
        Map<String, Object> invalidDiffOrder = Map.of("easy", 500, "medium", 250, "hard", 100);

        Map<String, Object> catalogRule = Map.of("rule", "catalog_amount");
        Map<String, Object> invalidCatalogNegative = Map.of("mandatory", -10, "optional", 50);

        Map<String, Object> levelCurveRule = Map.of("rule", "level_curve");
        Map<String, Object> invalidLevelNotGrowing = Map.of("level_1", 0, "level_2", 100, "level_3", 50);

        Map<String, Object> livesRule = Map.of("rule", "lives");
        Map<String, Object> invalidLivesInitialExceeds = Map.of("initial_lives", 5, "max_lives", 3);

        Map<String, Object> toleranceRule = Map.of("rule", "tolerance");
        Map<String, Object> invalidToleranceAvgExceeds = Map.of("average", 25, "dimension", 10);

        // WHEN
        ValidationResult resDiff = strategy.validate("PAR-01", invalidDiffOrder, diffXpRule);
        ValidationResult resCat = strategy.validate("PAR-03", invalidCatalogNegative, catalogRule);
        ValidationResult resLvl = strategy.validate("PAR-09", invalidLevelNotGrowing, levelCurveRule);
        ValidationResult resLives = strategy.validate("PAR-12", invalidLivesInitialExceeds, livesRule);
        ValidationResult resTol = strategy.validate("PAR-14", invalidToleranceAvgExceeds, toleranceRule);

        // THEN: the difficulty XP and level curve rules are business rules (BUSINESS_RULE_VIOLATION);
        // the catalog, lives and tolerance rules report RULE_VIOLATION
        assertFalse(resDiff.isValid());
        assertEquals(BUSINESS_RULE_VIOLATION, resDiff.getErrors().get(0).getCode());

        assertFalse(resCat.isValid());
        assertEquals(ValidationErrorCode.RULE_VIOLATION, resCat.getErrors().get(0).getCode());

        assertFalse(resLvl.isValid());
        assertEquals(BUSINESS_RULE_VIOLATION, resLvl.getErrors().get(0).getCode());

        assertFalse(resLives.isValid());
        assertEquals(ValidationErrorCode.RULE_VIOLATION, resLives.getErrors().get(0).getCode());

        assertFalse(resTol.isValid());
        assertEquals(ValidationErrorCode.RULE_VIOLATION, resTol.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should report a broken business rule of the key with BUSINESS_RULE_VIOLATION")
    void validate_businessRuleBroken_reportsBusinessRuleViolation() {
        // GIVEN: two difficulties that grant the same XP, which PAR-01 forbids
        Map<String, Object> rules = Map.of("rule", "difficulty_xp");
        Map<String, Object> repeatedXp = Map.of("easy", 100, "medium", 100, "hard", 500);

        // WHEN
        ValidationResult result = strategy.validate("PAR-01", repeatedXp, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(BUSINESS_RULE_VIOLATION, result.getErrors().get(0).getCode());
        assertEquals("value", result.getErrors().get(0).getField());
        assertEquals("XP values for PAR-01 must be different for each difficulty",
                result.getErrors().get(0).getMessage());
    }

    @Test
    @DisplayName("validate should report RULE_VIOLATION for a malformed value inside a domain rule")
    void validate_malformedValueInRule_reportsRuleViolation() {
        // GIVEN: a difficulty name that does not start with a letter
        Map<String, Object> rules = Map.of("rule", "difficulty_xp");
        Map<String, Object> badName = Map.of("1bad", 100);

        // WHEN
        ValidationResult result = strategy.validate("PAR-01", badName, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(ValidationErrorCode.RULE_VIOLATION, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should accept a level curve sent as a list of ten XP values")
    void validate_levelCurveAsList_accepts() {
        // GIVEN: the level curve rule reads lists as well as maps
        Map<String, Object> rules = Map.of("rule", "level_curve");
        List<Integer> tenLevels = List.of(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000);

        // WHEN
        ValidationResult result = strategy.validate("PAR-09", tenLevels, rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should accept a level curve sent as a list of level objects")
    void validate_levelCurveAsListOfObjects_accepts() {
        // GIVEN
        Map<String, Object> rules = Map.of("rule", "level_curve");
        List<Object> tenLevels = levelObjects(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000);

        // WHEN
        ValidationResult result = strategy.validate("PAR-09", tenLevels, rules);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate should report fractional XP in a level curve list as a business rule")
    void validate_levelCurveListWithFractionalXp_reportsBusinessRuleViolation() {
        // GIVEN: the last level asks for 12000.5 XP
        Map<String, Object> rules = Map.of("rule", "level_curve");
        List<Number> fractional = List.of(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000.5);

        // WHEN
        ValidationResult result = strategy.validate("PAR-09", fractional, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(BUSINESS_RULE_VIOLATION, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should still reject a list when the definition has no rule")
    void validate_listWithoutRule_returnsWrongType() {
        // GIVEN
        List<Integer> list = List.of(1, 2, 3);

        // WHEN
        ValidationResult result = strategy.validate("test.object", list, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should still reject a list when the rule is not a known one")
    void validate_listWithUnknownRule_returnsWrongType() {
        // GIVEN
        Map<String, Object> rules = Map.of("rule", "unknown_rule");
        List<Integer> list = List.of(1, 2, 3);

        // WHEN
        ValidationResult result = strategy.validate("test.object", list, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate should reject a list when the rule only reads maps")
    void validate_listForMapOnlyRule_returnsInvalid() {
        // GIVEN: the difficulty XP rule needs a map of difficulties
        Map<String, Object> rules = Map.of("rule", "difficulty_xp");
        List<Integer> list = List.of(100, 250, 500);

        // WHEN
        ValidationResult result = strategy.validate("PAR-01", list, rules);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
    }

    private static List<Object> levelObjects(int... xp) {
        List<Object> levels = new ArrayList<>();
        for (int amount : xp) {
            levels.add(Map.of("xpRequerida", amount));
        }
        return levels;
    }
}

