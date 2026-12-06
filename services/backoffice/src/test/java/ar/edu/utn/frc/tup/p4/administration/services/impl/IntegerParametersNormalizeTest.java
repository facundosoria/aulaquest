package ar.edu.utn.frc.tup.p4.administration.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Checks that the integer parameters (PAR-12 lives, the coins and prices of PAR-03
 * and PAR-07, and the INTEGER scalars) are written as integers by normalize(),
 * so the GET and the event serve the same integer type to every consumer (issue #172).
 */
@Tag("unit")
@DisplayName("ParameterValueRules.normalize - integer parameters")
class IntegerParametersNormalizeTest {

    /**
     * Builds the PAR-12 value as it arrives in the request.
     *
     * @param initialLives value of initial_lives
     * @param maxLives value of max_lives
     * @return the lives map
     */
    private static Map<String, Object> lives(Object initialLives, Object maxLives) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("initial_lives", initialLives);
        value.put("max_lives", maxLives);
        return value;
    }

    @Test
    @DisplayName("PAR-12 with whole decimals is written as integers")
    void normalize_par12WholeDecimals_writtenAsLong() {
        // GIVEN
        Map<String, Object> sent = lives(2.0, new BigDecimal("5.00"));

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-12", sent);

        // THEN
        assertEquals(2L, result.get("initial_lives"));
        assertEquals(5L, result.get("max_lives"));
    }

    @Test
    @DisplayName("PAR-12 that already holds integers keeps them with the same type")
    void normalize_par12Integers_keepType() {
        // GIVEN
        Map<String, Object> sent = lives(3, 3);

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-12", sent);

        // THEN
        assertEquals(3, result.get("initial_lives"));
        assertEquals(3, result.get("max_lives"));
    }

    @Test
    @DisplayName("PAR-12 with a real decimal is kept so validation rejects it")
    void normalize_par12FractionalLives_keptAsSent() {
        // GIVEN
        Map<String, Object> sent = lives(1, 3.5);

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-12", sent);

        // THEN
        assertEquals(3.5, result.get("max_lives"));
    }

    @Test
    @DisplayName("PAR-12 with text is kept as sent: validation rejects it, normalize does not convert it")
    void normalize_par12TextLives_keptAsSent() {
        // GIVEN
        Map<String, Object> sent = lives("3", 3);

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize("PAR-12", sent);

        // THEN
        assertEquals("3", result.get("initial_lives"));
    }

    @Test
    @DisplayName("PAR-12 sent as 3.0 passes validation once normalized")
    void normalizeThenValidate_par12WholeDecimals_isAccepted() {
        // GIVEN
        Object normalized = ParameterValueRules.normalize("PAR-12", lives(3.0, 3.0));

        // WHEN
        Executable validation = () -> ParameterRulesByKey.validate("PAR-12", normalized);

        // THEN
        assertDoesNotThrow(validation);
        assertEquals(3L, ((Map<?, ?>) normalized).get("initial_lives"));
    }

    @ParameterizedTest(name = "{0} sent as 12.0 is written as 12")
    @ValueSource(strings = {"PAR-04", "PAR-05", "PAR-06", "PAR-08", "PAR-10", "PAR-11", "PAR-13", "PAR-16",
            "PAR-17", "PAR-18", "PAR-19", "PAR-20", "PAR-22", "PAR-23", "PAR-24"})
    @DisplayName("Every INTEGER scalar writes a whole decimal as an integer")
    void normalize_integerScalarWholeDecimal_writtenAsLong(String key) {
        // GIVEN
        Object sent = 12.0;

        // WHEN
        Object result = ParameterValueRules.normalize(key, "INTEGER", sent);

        // THEN
        assertEquals(12L, result);
    }

    @Test
    @DisplayName("An INTEGER scalar that is already an integer keeps its type")
    void normalize_integerScalarInteger_keepsType() {
        // GIVEN
        Object sent = 300;

        // WHEN
        Object result = ParameterValueRules.normalize("PAR-06", "INTEGER", sent);

        // THEN
        assertEquals(300, result);
    }

    @Test
    @DisplayName("An INTEGER scalar with a real decimal is kept so validation rejects it")
    void normalize_integerScalarFractional_keptAsSent() {
        // GIVEN
        Object sent = 300.5;

        // WHEN
        Object result = ParameterValueRules.normalize("PAR-06", "INTEGER", sent);

        // THEN
        assertEquals(300.5, result);
    }

    @ParameterizedTest(name = "{0} with a field sent as 150.0 writes it as 150")
    @ValueSource(strings = {"PAR-03", "PAR-07"})
    @DisplayName("PAR-03 coins and PAR-07 prices write each whole decimal field as an integer")
    void normalize_coinsAndPricesWholeDecimals_writtenAsLong(String key) {
        // GIVEN
        Map<String, Object> sent = new LinkedHashMap<>();
        sent.put("first", 150.0);
        sent.put("second", 300);
        sent.put("third", 2.5);

        // WHEN
        Map<?, ?> result = (Map<?, ?>) ParameterValueRules.normalize(key, sent);

        // THEN
        assertEquals(150L, result.get("first"));
        assertEquals(300, result.get("second"));
        assertEquals(2.5, result.get("third"));
    }

    @Test
    @DisplayName("Keys that are not integers (PAR-14 tolerance, PAR-15 text) come back unchanged")
    void normalize_nonIntegerKeys_unchanged() {
        // GIVEN
        Map<String, Object> tolerance = Map.of("low", 2.0);

        // WHEN
        Object toleranceResult = ParameterValueRules.normalize("PAR-14", tolerance);
        Object textResult = ParameterValueRules.normalize("PAR-15", "text");

        // THEN
        assertSame(tolerance, toleranceResult);
        assertEquals("text", textResult);
    }

    @Test
    @DisplayName("A null value stays null for PAR-12")
    void normalize_par12Null_returnsNull() {
        // GIVEN
        Object sent = null;

        // WHEN
        Object result = ParameterValueRules.normalize("PAR-12", sent);

        // THEN
        assertNull(result);
    }

    @Test
    @DisplayName("A BigDecimal with a tiny real decimal is kept: it is checked exactly, not as a double")
    void normalize_bigDecimalWithTinyFraction_keptAsSent() {
        // GIVEN
        BigDecimal sent = new BigDecimal("2.0000000000000000001");

        // WHEN
        Object result = ParameterValueRules.normalize("PAR-06", "INTEGER", sent);

        // THEN
        assertSame(sent, result);
    }

    @Test
    @DisplayName("A whole BigDecimal beyond Long.MAX_VALUE is kept so validation rejects it")
    void normalize_bigDecimalAboveLong_keptAsSent() {
        // GIVEN
        BigDecimal sent = new BigDecimal("9223372036854775808");

        // WHEN
        Object result = ParameterValueRules.normalize("PAR-06", "INTEGER", sent);

        // THEN
        assertSame(sent, result);
    }
}
