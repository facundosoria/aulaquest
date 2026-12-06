package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.ArrayValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.BooleanValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.DecimalValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.IntegerValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.JsonStructureValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.StringValidationStrategy;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Characterization of S3-02. The legacy engine, called the way the PUT calls it (normalize, then validate), is the
 * oracle: for the same raw input, {@link ParameterValidationServiceImpl} must reach the same outcome (accepted,
 * rejected with 400 or rejected with 422) using the definitions that V35 seeds.
 *
 * <p>This class is expected to be RED until the integration steps of S3-02 are done. Every failing row is a
 * regression the new engine would introduce if it replaced the rules by key ({@link ParameterRulesByKey}). Messages are not compared
 * here: unifying them is a separate step.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterValidationService parity with the legacy rules")
class ParameterValidationParityTest {

    /** What a caller of the PUT sees for a given value. */
    private enum Outcome { ACCEPTED, REJECTED_400, REJECTED_422 }

    /** Keys seeded as whole percentages. */
    private static final List<String> PERCENTAGE_KEYS = List.of("PAR-04", "PAR-05", "PAR-10", "PAR-11", "PAR-19");

    /** Keys seeded as integers from 1 up to Integer.MAX_VALUE. */
    private static final List<String> POSITIVE_KEYS =
            List.of("PAR-06", "PAR-08", "PAR-13", "PAR-16", "PAR-17", "PAR-18", "PAR-24");

    /** Definitions as V35 seeds them, by parameter key. */
    private static final Map<String, ParameterDefinition> DEFINITIONS = seededDefinitions();

    @Mock
    private ParameterDefinitionRepository repository;

    private ParameterValidationServiceImpl service;

    @BeforeEach
    void setUp() {
        List<ParameterValidationStrategy> strategies = List.of(
                new IntegerValidationStrategy(),
                new DecimalValidationStrategy(),
                new BooleanValidationStrategy(),
                new StringValidationStrategy(),
                new ArrayValidationStrategy(),
                new JsonStructureValidationStrategy());
        service = new ParameterValidationServiceImpl(strategies, repository);
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("scenarios")
    @DisplayName("The service reaches the same outcome as the legacy rules for the same input")
    void validateOrThrow_sameInputAsLegacy_sameOutcome(String key, Object value, String scenario) {
        // GIVEN
        Outcome legacy = legacyOutcome(key, value);
        ParameterDefinition definition = DEFINITIONS.get(key);

        // WHEN
        Outcome current = serviceOutcome(definition, value);

        // THEN
        assertEquals(legacy, current, "Legacy rules and the service disagree on " + key + " (" + scenario + ")");
    }

    @Test
    @DisplayName("Every seeded definition is exercised by at least one scenario")
    void scenarios_seededDefinitions_areAllCovered() {
        // WHEN
        Set<String> covered = scenarios()
                .map(arguments -> (String) arguments.get()[0])
                .collect(Collectors.toSet());

        // THEN
        assertEquals(DEFINITIONS.keySet(), covered);
    }

    private static Outcome legacyOutcome(String key, Object value) {
        try {
            Object normalized = ParameterValueRules.normalize(key, DEFINITIONS.get(key).getValueType(), value);
            ParameterRulesByKey.validate(key, normalized);
            return Outcome.ACCEPTED;
        } catch (BusinessRuleViolationException ex) {
            return Outcome.REJECTED_422;
        } catch (InvalidParameterValueException ex) {
            return Outcome.REJECTED_400;
        }
    }

    private Outcome serviceOutcome(ParameterDefinition definition, Object value) {
        try {
            service.validateOrThrow(definition, value);
            return Outcome.ACCEPTED;
        } catch (BusinessRuleViolationException ex) {
            return Outcome.REJECTED_422;
        } catch (InvalidParameterValueException ex) {
            return Outcome.REJECTED_400;
        }
    }

    static Stream<Arguments> scenarios() {
        return merge(percentages(), positiveIntegers(), ranges(), text(), difficulties(), catalogs(),
                levelCurve(), lives(), tolerance(), emailDomains());
    }

    private static Stream<Arguments> percentages() {
        return merge(
                forKeys(PERCENTAGE_KEYS, 0, "lower boundary"),
                forKeys(PERCENTAGE_KEYS, 100, "upper boundary"),
                forKeys(PERCENTAGE_KEYS, 50.0, "whole decimal"),
                forKeys(PERCENTAGE_KEYS, -1, "below the range"),
                forKeys(PERCENTAGE_KEYS, 101, "above the range"),
                forKeys(PERCENTAGE_KEYS, 50.5, "fraction"),
                forKeys(PERCENTAGE_KEYS, "50", "numeric text"),
                forKeys(PERCENTAGE_KEYS, true, "boolean"),
                forKeys(PERCENTAGE_KEYS, null, "null"));
    }

    private static Stream<Arguments> positiveIntegers() {
        return merge(
                forKeys(POSITIVE_KEYS, 1, "lower boundary"),
                forKeys(POSITIVE_KEYS, Integer.MAX_VALUE, "Integer.MAX_VALUE"),
                forKeys(POSITIVE_KEYS, 5.0, "whole decimal"),
                forKeys(POSITIVE_KEYS, 0, "zero"),
                forKeys(POSITIVE_KEYS, -3, "negative"),
                forKeys(POSITIVE_KEYS, 2_147_483_648L, "above Integer.MAX_VALUE"),
                forKeys(POSITIVE_KEYS, 2.5, "fraction"),
                forKeys(POSITIVE_KEYS, "10", "numeric text"),
                forKeys(POSITIVE_KEYS, null, "null"));
    }

    private static Stream<Arguments> ranges() {
        return merge(
                forKeys(List.of("PAR-20"), 1, "lower boundary"),
                forKeys(List.of("PAR-20"), 168, "upper boundary"),
                forKeys(List.of("PAR-20"), 0, "below the range"),
                forKeys(List.of("PAR-20"), 169, "above the range"),
                forKeys(List.of("PAR-20"), 12.5, "fraction"),
                forKeys(List.of("PAR-20"), "5", "numeric text"),
                forKeys(List.of("PAR-22"), 20, "upper boundary"),
                forKeys(List.of("PAR-22"), 21, "above the range"),
                forKeys(List.of("PAR-23"), 120, "upper boundary"),
                forKeys(List.of("PAR-23"), 121, "above the range"),
                forKeys(List.of("PAR-27"), 0, "lower boundary, feature off"),
                forKeys(List.of("PAR-27"), 10, "upper boundary"),
                forKeys(List.of("PAR-27"), 5, "usual value"),
                forKeys(List.of("PAR-27"), 5.0, "whole decimal"),
                forKeys(List.of("PAR-27"), -1, "below the range"),
                forKeys(List.of("PAR-27"), 11, "above the range"),
                forKeys(List.of("PAR-27"), 5.5, "fraction"),
                forKeys(List.of("PAR-27"), "5", "numeric text"),
                forKeys(List.of("PAR-27"), true, "boolean"),
                forKeys(List.of("PAR-27"), null, "null"));
    }

    private static Stream<Arguments> text() {
        return merge(
                forKeys(List.of("PAR-15"), "weekly", "non-blank text"),
                forKeys(List.of("PAR-15"), "   ", "blank text"),
                forKeys(List.of("PAR-15"), "", "empty text"),
                forKeys(List.of("PAR-15"), 5, "number"),
                forKeys(List.of("PAR-15"), null, "null"));
    }

    private static Stream<Arguments> difficulties() {
        Map<String, Object> elevenLevels = new LinkedHashMap<>();
        for (int i = 1; i <= 11; i++) {
            elevenLevels.put("level" + i, i);
        }
        return merge(
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", 500), "base difficulties"),
                forKeys(List.of("PAR-01"), mapOf("easy", 0, "medium", 250, "hard", 500), "zero XP on the easiest"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", 500, "expert", 900),
                        "extra difficulty"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250), "missing a base difficulty"),
                forKeys(List.of("PAR-01"), mapOf("easy", 5, "medium", 5, "hard", 9), "repeated XP"),
                forKeys(List.of("PAR-01"), mapOf("easy", 300, "medium", 200, "hard", 500), "base XP not growing"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", 10_001), "XP above the limit"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", 500.5), "fractional XP"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", "x"), "non numeric XP"),
                forKeys(List.of("PAR-01"), mapOf("easy", 100, "medium", 250, "hard", 500, "1bad", 900),
                        "invalid difficulty name"),
                forKeys(List.of("PAR-01"), elevenLevels, "more than ten difficulties"),
                forKeys(List.of("PAR-01"), Map.of(), "empty object"),
                forKeys(List.of("PAR-01"), "x", "not an object"),
                forKeys(List.of("PAR-01"), null, "null"),
                forKeys(List.of("PAR-02"), mapOf("low", 10, "medium", 20, "high", 30), "base difficulties"),
                forKeys(List.of("PAR-02"), mapOf("easy", 10, "medium", 20, "hard", 30), "PAR-01 names on PAR-02"),
                forKeys(List.of("PAR-02"), mapOf("low", 30, "medium", 20, "high", 10), "base XP not growing"));
    }

    private static Stream<Arguments> catalogs() {
        List<String> keys = List.of("PAR-03", "PAR-07");
        return merge(
                forKeys(keys, mapOf("mandatory", 100, "optional", 50), "usual keys"),
                forKeys(keys, mapOf("avatarBorder", 150, "badgeGlow", 300), "other keys"),
                forKeys(keys, mapOf("coins", 0), "zero amount"),
                forKeys(keys, mapOf("coins", -1), "negative amount"),
                forKeys(keys, mapOf("coins", 1.5), "fractional amount"),
                forKeys(keys, mapOf("coins", "x"), "non numeric amount"),
                forKeys(keys, mapOf("coins", 2_147_483_648L), "amount above Integer.MAX_VALUE"),
                forKeys(keys, Map.of(), "empty object"),
                forKeys(keys, List.of(1, 2), "list instead of object"));
    }

    private static Stream<Arguments> levelCurve() {
        List<String> key = List.of("PAR-09");
        return merge(
                forKeys(key, curve(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000), "ten levels as a map"),
                forKeys(key, levelList(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000), "ten levels as a list"),
                forKeys(key, levelObjects(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000),
                        "ten levels as objects"),
                forKeys(key, curve(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500), "nine levels"),
                forKeys(key, curve(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000, 15000), "eleven levels"),
                forKeys(key, curve(0, 250, 250, 1100, 1800, 2800, 4200, 6000, 8500, 12000), "XP not strictly increasing"),
                forKeys(key, curve(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 1_000_001), "XP above the limit"),
                forKeys(key, levelList(0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000.5), "fractional XP"),
                forKeys(key, mapOf("level_1", 0, "item_1", 5), "two levels with the same number"),
                forKeys(key, mapOf("first", 0), "level key without a number"),
                forKeys(key, List.of(mapOf("other", 1)), "level object without xpRequerida"),
                forKeys(key, List.of(), "empty list"),
                forKeys(key, Map.of(), "empty object"),
                forKeys(key, "x", "scalar"),
                forKeys(key, null, "null"));
    }

    private static Stream<Arguments> lives() {
        List<String> key = List.of("PAR-12");
        return merge(
                forKeys(key, mapOf("initial_lives", 3, "max_lives", 3), "usual value"),
                forKeys(key, mapOf("initial_lives", 3.0, "max_lives", 5.0), "whole decimals"),
                forKeys(key, mapOf("initial_lives", 0, "max_lives", 0), "zero lives"),
                forKeys(key, mapOf("initial_lives", 10, "max_lives", 10), "upper boundary of 10"),
                forKeys(key, mapOf("initial_lives", 3, "max_lives", 11), "max lives above 10"),
                forKeys(key, mapOf("initial_lives", 4, "max_lives", 3), "initial above max"),
                forKeys(key, mapOf("initial_lives", -1, "max_lives", 3), "negative initial"),
                forKeys(key, mapOf("initial_lives", 2.5, "max_lives", 3), "fractional initial"),
                forKeys(key, mapOf("initial_lives", 1, "max_lives", 2_147_483_648L), "max above Integer.MAX_VALUE"),
                forKeys(key, mapOf("initial_lives", 3), "missing max_lives"),
                forKeys(key, mapOf("initial_lives", 3, "max_lives", 3, "note", "x"), "extra non numeric field"),
                forKeys(key, Map.of(), "empty object"),
                forKeys(key, "x", "not an object"),
                forKeys(key, null, "null"));
    }

    private static Stream<Arguments> tolerance() {
        List<String> key = List.of("PAR-14");
        return merge(
                forKeys(key, mapOf("average", 5, "dimension", 10), "usual value"),
                forKeys(key, mapOf("average", 100, "dimension", 100), "upper boundary"),
                forKeys(key, mapOf("average", 11, "dimension", 10), "average above dimension"),
                forKeys(key, mapOf("average", 0, "dimension", 10), "zero average"),
                forKeys(key, mapOf("average", 5, "dimension", 101), "dimension above 100"),
                forKeys(key, mapOf("average", 5), "missing dimension"),
                forKeys(key, mapOf("average", 5, "dimension", 10, "note", "x"), "extra non numeric field"),
                forKeys(key, Map.of(), "empty object"),
                forKeys(key, null, "null"));
    }

    private static Stream<Arguments> emailDomains() {
        List<String> key = List.of("PAR-26");
        return merge(
                forKeys(key, List.of("frc.utn.edu.ar"), "one domain"),
                forKeys(key, List.of("frc.utn.edu.ar", "utn.edu.ar"), "two domains"),
                forKeys(key, List.of(), "empty list"),
                forKeys(key, List.of("FRC.utn.edu.ar"), "uppercase domain"),
                forKeys(key, List.of("utn.edu.ar", "utn.edu.ar"), "repeated domain"),
                forKeys(key, List.of("usuario73@example.com"), "address instead of domain"),
                forKeys(key, List.of(5), "non text item"),
                forKeys(key, "utn.edu.ar", "text instead of list"),
                forKeys(key, null, "null"));
    }

    private static Map<String, ParameterDefinition> seededDefinitions() {
        Map<String, ParameterDefinition> definitions = new LinkedHashMap<>();
        PERCENTAGE_KEYS.forEach(key -> definitions.put(key, definition(key, "INTEGER", mapOf("min", 0, "max", 100))));
        POSITIVE_KEYS.forEach(key ->
                definitions.put(key, definition(key, "INTEGER", mapOf("min", 1, "max", Integer.MAX_VALUE))));
        definitions.put("PAR-20", definition("PAR-20", "INTEGER", mapOf("min", 1, "max", 168)));
        definitions.put("PAR-22", definition("PAR-22", "INTEGER", mapOf("min", 1, "max", 20)));
        definitions.put("PAR-23", definition("PAR-23", "INTEGER", mapOf("min", 1, "max", 120)));
        definitions.put("PAR-27", definition("PAR-27", "INTEGER", mapOf("min", 0, "max", 10)));
        definitions.put("PAR-15", definition("PAR-15", "STRING", mapOf("type", "string", "min_length", 1)));
        definitions.put("PAR-01", definition("PAR-01", "OBJECT", mapOf("type", "object", "rule", "difficulty_xp")));
        definitions.put("PAR-02", definition("PAR-02", "OBJECT", mapOf("type", "object", "rule", "difficulty_xp")));
        definitions.put("PAR-03", definition("PAR-03", "OBJECT", mapOf("type", "object", "rule", "catalog_amount")));
        definitions.put("PAR-07", definition("PAR-07", "OBJECT", mapOf("type", "object", "rule", "catalog_amount")));
        definitions.put("PAR-09", definition("PAR-09", "OBJECT", mapOf("type", "object", "rule", "level_curve")));
        definitions.put("PAR-12", definition("PAR-12", "OBJECT", mapOf("type", "object", "rule", "lives")));
        definitions.put("PAR-14", definition("PAR-14", "OBJECT", mapOf("type", "object", "rule", "tolerance")));
        definitions.put("PAR-26", definition("PAR-26", "ARRAY",
                mapOf("type", "array", "min_items", 0, "rule", "email_domains")));
        return definitions;
    }

    private static ParameterDefinition definition(String key, String valueType, Map<String, Object> rules) {
        return ParameterDefinition.builder()
                .paramKey(key)
                .valueType(valueType)
                .validationRules(rules)
                .build();
    }

    private static Stream<Arguments> forKeys(List<String> keys, Object value, String scenario) {
        return keys.stream().map(key -> Arguments.of(key, value, scenario));
    }

    @SafeVarargs
    private static Stream<Arguments> merge(Stream<Arguments>... parts) {
        return Stream.of(parts).flatMap(Function.identity());
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static Map<String, Object> curve(long... xp) {
        Map<String, Object> levels = new LinkedHashMap<>();
        for (int i = 0; i < xp.length; i++) {
            levels.put("level_" + (i + 1), xp[i]);
        }
        return levels;
    }

    private static List<Object> levelList(double... xp) {
        return Arrays.stream(xp).mapToObj(value -> asNumber(value)).toList();
    }

    private static List<Object> levelObjects(long... xp) {
        return Arrays.stream(xp).mapToObj(value -> (Object) mapOf("xpRequerida", value)).toList();
    }

    /** Keeps whole values as integers, as the JSON parser gives them, and fractions as decimals. */
    private static Object asNumber(double value) {
        return value == Math.rint(value) ? (Object) (long) value : (Object) value;
    }
}
