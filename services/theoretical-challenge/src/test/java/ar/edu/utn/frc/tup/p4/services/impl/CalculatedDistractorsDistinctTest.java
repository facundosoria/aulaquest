package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import ar.edu.utn.frc.tup.p4.models.CalculatedDefinition;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.repositories.CalculatedItemDrawRepository;
import ar.edu.utn.frc.tup.p4.validation.impl.CalculatedDefinitionRules;
import ar.edu.utn.frc.tup.p4.validation.impl.CalculatedMultipleChoicePayloadValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * HU38 #3078 (CA4): los distractores de una calculada de opcion multiple son distintos
 * entre si y distintos del resultado correcto.
 *
 * <p>"Distintos" es como los ve el alumno: con 2 decimales. Dos valores que solo
 * difieren en el tercer decimal se verian iguales, asi que cuentan como repetidos.</p>
 */
class CalculatedDistractorsDistinctTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Sorteos por caso: suficientes para que una repeticion ocasional aparezca. */
    private static final int ROUNDS = 300;

    private final Exp4jFormulaEvaluator evaluator = new Exp4jFormulaEvaluator();

    private final CalculatedDistractorGeneratorImpl generator = new CalculatedDistractorGeneratorImpl(evaluator);

    /**
     * Formulas elegidas para provocar repeticiones: rangos chicos, cuadrados (x y -x dan lo
     * mismo), divisiones con decimales periodicos y valores que solo difieren en el tercer
     * decimal.
     */
    @ParameterizedTest(name = "{0}, x en [{1}, {2}] {3}, {4} distractores")
    @CsvSource({
            "x * 3,       1,    50,   INTEGER, 3",
            "x ^ 2,       -5,   5,    INTEGER, 3",
            "x / 3,       1,    30,   INTEGER, 5",
            "x / 1000,    1,    9000, INTEGER, 4",
            "x + 0.001,   0.5,  0.9,  DECIMAL, 3",
            "100000 * x,  1,    10,   INTEGER, 2",
            "x,           1,    4,    INTEGER, 3"})
    @DisplayName("#3078 - CA4: en cada sorteo las opciones son todas distintas y la correcta aparece una sola vez")
    void everyDrawHasDistinctOptionsAndTheCorrectOnce(final String formula, final String min, final String max,
                                                      final String type, final int distractors) {
        final CalculatedDefinition definition = definition(formula, min, max, type);
        final SplittableRandom random = new SplittableRandom(3078);

        for (int round = 0; round < ROUNDS; round++) {
            final Map<String, BigDecimal> values = definition.draw(random);
            final BigDecimal correct = CalculatedDefinition.asOption(evaluator.result(formula, values));

            final List<BigDecimal> options = generator.options(definition, values, distractors, random);

            assertThat(options).hasSize(distractors + 1);
            assertThat(options).allSatisfy(option -> assertThat(option.scale()).isEqualTo(2));
            assertThat(new TreeSet<>(options)).as("opciones repetidas en %s", options).hasSize(distractors + 1);
            assertThat(options.stream().filter(option -> option.compareTo(correct) == 0))
                    .as("la correcta %s en %s", correct, options).hasSize(1);
        }
    }

    @Test
    @DisplayName("#3078 - CA4: los distractores de 2 decimales no repiten un valor que solo difiere en el tercero")
    void distractorsThatDifferOnlyInTheThirdDecimalCountAsRepeated() {
        final CalculatedDefinition definition = definition("x / 1000", "1000", "1010", "INTEGER");

        final List<BigDecimal> options = generator.options(definition, Map.of("x", new BigDecimal("1004")), 3,
                new SplittableRandom(1));

        assertThat(new TreeSet<>(options)).hasSize(4);
    }

    @Test
    @DisplayName("#3078 - CA4: lo que se persiste con el sorteo del intento tambien son opciones distintas")
    void thePersistedOptionsAreDistinct() {
        final CalculatedItemDrawRepository repository = mock(CalculatedItemDrawRepository.class);
        final CalculatedDrawServiceImpl draws = new CalculatedDrawServiceImpl(repository, evaluator, generator, MAPPER,
                Clock.systemUTC(), new SplittableRandom(3078));
        final JsonNode payload = MAPPER.readTree("""
                {"variables": [{"name": "b", "min": 1, "max": 10, "type": "INTEGER"},
                               {"name": "h", "min": 1, "max": 10, "type": "INTEGER"}]}
                """);

        final CalculatedDrawResult draw = draws.drawOrGet(UUID.randomUUID(), 1L, ItemType.CALCULATED_MULTIPLE_CHOICE,
                payload, MAPPER.readTree("{\"formula\": \"b * h\", \"distractor_count\": 5}"));

        final ArgumentCaptor<CalculatedItemDrawEntity> saved = ArgumentCaptor.forClass(CalculatedItemDrawEntity.class);
        verify(repository).saveAndFlush(saved.capture());
        final List<BigDecimal> persisted = MAPPER.readValue(saved.getValue().getOptions(), new TypeReference<>() { });
        assertThat(new TreeSet<>(persisted)).hasSize(6);
        assertThat(persisted).hasSameSizeAs(draw.options());
    }

    @Test
    @DisplayName("#3078 - Escenario 4: una configuracion que solo genera distractores repetidos se rechaza al dar de alta")
    void aConfigurationThatRepeatsDistractorsIsRejected() {
        final CalculatedMultipleChoicePayloadValidator validator =
                new CalculatedMultipleChoicePayloadValidator(new CalculatedDefinitionRules(evaluator), generator);

        final List<PayloadViolation> constant = validator.validate(MAPPER.readTree("""
                {"variables": [{"name": "x", "min": 1, "max": 10, "type": "INTEGER"}]}
                """), MAPPER.readTree("{\"formula\": \"x - x + 7\"}"));
        final List<PayloadViolation> tooFewValues = validator.validate(MAPPER.readTree("""
                {"variables": [{"name": "x", "min": 1, "max": 3, "type": "INTEGER"}]}
                """), MAPPER.readTree("{\"formula\": \"x\", \"distractor_count\": 3}"));

        final PayloadViolation repeated = new PayloadViolation("criterion.formula",
                "item.criterion.calculated_multiple_choice.distractors_not_distinct");
        assertThat(constant).containsExactly(repeated);
        assertThat(tooFewValues).containsExactly(repeated);
    }

    private static CalculatedDefinition definition(final String formula, final String min, final String max,
                                                   final String type) {
        return CalculatedDefinition.of(MAPPER.readTree("""
                {"variables": [{"name": "x", "min": %s, "max": %s, "type": "%s"}]}
                """.formatted(min, max, type)), MAPPER.readTree("{\"formula\": \"" + formula + "\"}"));
    }
}

