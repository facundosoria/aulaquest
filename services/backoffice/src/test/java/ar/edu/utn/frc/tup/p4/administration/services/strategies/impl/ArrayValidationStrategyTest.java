package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("ArrayValidationStrategy Unit Tests")
class ArrayValidationStrategyTest {

    private ArrayValidationStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new ArrayValidationStrategy();
    }

    @Test
    @DisplayName("supports() should return true for ARRAY and LIST ignoring case")
    void supports_validTypes_returnsTrue() {
        assertTrue(strategy.supports("ARRAY"));
        assertTrue(strategy.supports("array"));
        assertTrue(strategy.supports("LIST"));
        assertTrue(strategy.supports("list"));
        assertFalse(strategy.supports("STRING"));
        assertFalse(strategy.supports("OBJECT"));
    }

    @Test
    @DisplayName("validate() should fail when value is null")
    void validate_nullValue_fails() {
        // GIVEN
        String paramKey = "test.array";

        // WHEN
        ValidationResult result = strategy.validate(paramKey, null, null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.EMPTY_VALUE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate() should fail when value is not a list")
    void validate_notAList_fails() {
        // GIVEN
        String paramKey = "test.array";

        // WHEN
        ValidationResult result = strategy.validate(paramKey, "not-a-list", null);

        // THEN
        assertFalse(result.isValid());
        assertEquals(1, result.getErrors().size());
        assertEquals(ValidationErrorCode.WRONG_TYPE, result.getErrors().get(0).getCode());
    }

    @Test
    @DisplayName("validate() should succeed for valid list without extra rules")
    void validate_validList_succeeds() {
        // GIVEN
        String paramKey = "test.array";
        List<String> list = List.of("item1", "item2");

        // WHEN
        ValidationResult result = strategy.validate(paramKey, list, null);

        // THEN
        assertTrue(result.isValid());
        assertTrue(result.getErrors().isEmpty());
    }

    @Test
    @DisplayName("validate() should enforce min_items and max_items boundaries")
    void validate_itemBoundaries_enforced() {
        // GIVEN
        String paramKey = "test.array";
        Map<String, Object> rules = Map.of("min_items", 2, "max_items", 3);

        // WHEN (too few)
        ValidationResult tooFew = strategy.validate(paramKey, List.of("one"), rules);
        // THEN
        assertFalse(tooFew.isValid());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, tooFew.getErrors().get(0).getCode());

        // WHEN (too many)
        ValidationResult tooMany = strategy.validate(paramKey, List.of("1", "2", "3", "4"), rules);
        // THEN
        assertFalse(tooMany.isValid());
        assertEquals(ValidationErrorCode.OUT_OF_RANGE, tooMany.getErrors().get(0).getCode());

        // WHEN (in range)
        ValidationResult ok = strategy.validate(paramKey, List.of("1", "2"), rules);
        // THEN
        assertTrue(ok.isValid());
    }

    @Test
    @DisplayName("validate() should enforce email_domains rule for PAR-26")
    void validate_emailDomainsRule_enforced() {
        // GIVEN
        String paramKey = "PAR-26";
        Map<String, Object> rules = Map.of("rule", "email_domains");

        // WHEN: valid domain list
        ValidationResult validResult = strategy.validate(paramKey, List.of("frc.utn.edu.ar", "gmail.com"), rules);
        // THEN
        assertTrue(validResult.isValid());

        // WHEN: invalid domain with uppercase and space
        ValidationResult invalidResult = strategy.validate(paramKey, List.of("INVALID @ DOMAIN"), rules);
        // THEN
        assertFalse(invalidResult.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, invalidResult.getErrors().get(0).getCode());

        // WHEN: duplicate domain
        ValidationResult duplicateResult = strategy.validate(paramKey, List.of("frc.utn.edu.ar", "frc.utn.edu.ar"), rules);
        // THEN
        assertFalse(duplicateResult.isValid());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, duplicateResult.getErrors().get(0).getCode());
    }
}
