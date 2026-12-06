package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
@DisplayName("XpValueRules Tests")
class XpValueRulesTest {

    @Test
    @DisplayName("accepts whole values from 0 up to and including the limit")
    void acceptsBoundaries() {
        assertEquals(0L, XpValueRules.requireWholeXp("PAR-X", 0, 100));
        assertEquals(100L, XpValueRules.requireWholeXp("PAR-X", 100, 100));
        assertEquals(40L, XpValueRules.requireWholeXp("PAR-X", 40.0, 100));
    }

    @Test
    @DisplayName("fractions, negatives and values over the limit break the business rule")
    void rejectsOutOfRule() {
        assertThrows(BusinessRuleViolationException.class, () -> XpValueRules.requireWholeXp("PAR-X", 1.5, 100));
        assertThrows(BusinessRuleViolationException.class, () -> XpValueRules.requireWholeXp("PAR-X", -1, 100));
        assertThrows(BusinessRuleViolationException.class, () -> XpValueRules.requireWholeXp("PAR-X", 101, 100));
    }

    @Test
    @DisplayName("a non numeric value is an invalid parameter value")
    void rejectsNonNumeric() {
        assertThrows(InvalidParameterValueException.class, () -> XpValueRules.requireWholeXp("PAR-X", "10", 100));
        assertThrows(InvalidParameterValueException.class, () -> XpValueRules.requireWholeXp("PAR-X", null, 100));
    }

    @Test
    @DisplayName("requireNonEmptyMap returns the same map and rejects empty or non map values")
    void nonEmptyMap() {
        Map<String, Object> value = Map.of("a", 1);

        assertSame(value, XpValueRules.requireNonEmptyMap("PAR-X", value));
        assertThrows(InvalidParameterValueException.class, () -> XpValueRules.requireNonEmptyMap("PAR-X", Map.of()));
        assertThrows(InvalidParameterValueException.class, () -> XpValueRules.requireNonEmptyMap("PAR-X", "x"));
    }
}
