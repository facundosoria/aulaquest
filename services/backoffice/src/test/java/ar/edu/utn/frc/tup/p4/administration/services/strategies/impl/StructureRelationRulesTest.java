package ar.edu.utn.frc.tup.p4.administration.services.strategies.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("StructureRelationRules Tests")
class StructureRelationRulesTest {

    private static List<ValidationError> run(Map<String, Object> value, Map<String, Object> rules) {
        return run("PAR-12", value, rules);
    }

    private static List<ValidationError> run(String paramKey, Map<String, Object> value, Map<String, Object> rules) {
        List<ValidationError> errors = new ArrayList<>();
        StructureRelationRules.validate(paramKey, value, rules, errors);
        return errors;
    }

    @Test
    @DisplayName("lives relation is inferred for PAR-12 from the keys even with no declarative rule")
    void livesInferredFromKeys() {
        assertTrue(run(Map.of("initial_lives", 3, "max_lives", 5), Map.of()).isEmpty());

        List<ValidationError> errors = run(Map.of("initial_lives", 6, "max_lives", 5), Map.of());
        assertEquals(1, errors.size());
        assertEquals("lives", errors.get(0).getField());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, errors.get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10", errors.get(0).getMessage());

        List<ValidationError> maxAbove10 = run(Map.of("initial_lives", 3, "max_lives", 11), Map.of());
        assertEquals(1, maxAbove10.size());
        assertEquals("lives", maxAbove10.get(0).getField());
        assertEquals(ValidationErrorCode.INVALID_STRUCTURE, maxAbove10.get(0).getCode());
        assertEquals("Value for PAR-12 must satisfy 0 <= initial_lives <= max_lives <= 10", maxAbove10.get(0).getMessage());
    }

    @Test
    @DisplayName("equal initial and max lives up to 10 are valid, negatives and above 10 are not")
    void livesBoundaries() {
        assertTrue(run(Map.of("initial_lives", 5, "max_lives", 5), Map.of()).isEmpty());
        assertTrue(run(Map.of("initial_lives", 10, "max_lives", 10), Map.of()).isEmpty());
        assertEquals(1, run(Map.of("initial_lives", -1, "max_lives", 5), Map.of()).size());
        assertEquals(1, run(Map.of("initial_lives", 0, "max_lives", 11), Map.of()).size());
    }

    @Test
    @DisplayName("lives must be numbers and whole numbers, reported with distinct codes")
    void livesTypeAndWholeNumber() {
        assertEquals(ValidationErrorCode.WRONG_TYPE,
                run(Map.of("initial_lives", "3", "max_lives", 5), Map.of()).get(0).getCode());
        assertEquals(ValidationErrorCode.NOT_WHOLE_NUMBER,
                run(Map.of("initial_lives", 2.5, "max_lives", 5), Map.of()).get(0).getCode());
    }

    @Test
    @DisplayName("the relation text forces the lives check even when keys are missing")
    void livesForcedByDeclarativeRule() {
        List<ValidationError> viaRelation = run("PAR-CUSTOM", Map.of(), Map.of("relation", "initial_lives <= max_lives"));
        assertEquals(ValidationErrorCode.WRONG_TYPE, viaRelation.get(0).getCode());
    }

    @Test
    @DisplayName("arbitrary dynamic parameters with initial_lives and max_lives keys are not constrained by PAR-12 rule")
    void arbitraryParametersNotConstrained() {
        assertTrue(run("PAR-CUSTOM", Map.of("initial_lives", 3, "max_lives", 50), Map.of()).isEmpty());
    }

    @Test
    @DisplayName("tolerance requires 0 < average <= dimension <= 100 for PAR-14 or declarative relation")
    void toleranceBounds() {
        assertTrue(run("PAR-14", Map.of("average", 50, "dimension", 100), Map.of()).isEmpty());
        assertEquals(1, run("PAR-14", Map.of("average", 60, "dimension", 50), Map.of()).size());
        assertEquals(1, run("PAR-14", Map.of("average", 0, "dimension", 50), Map.of()).size());
        assertEquals(1, run("PAR-14", Map.of("average", 50, "dimension", 101), Map.of()).size());
    }

    @Test
    @DisplayName("tolerance values must be numbers")
    void toleranceWrongType() {
        List<ValidationError> errors = run("PAR-14", Map.of("average", "x", "dimension", 50), Map.of());

        assertEquals("tolerance", errors.get(0).getField());
        assertEquals(ValidationErrorCode.WRONG_TYPE, errors.get(0).getCode());
    }

    @Test
    @DisplayName("unrelated maps and non-string rules produce no errors")
    void unrelatedValueIsIgnored() {
        assertTrue(run("PAR-X", Map.of("foo", 1), Map.of("relation", 42, "rule", 7)).isEmpty());
    }
}
