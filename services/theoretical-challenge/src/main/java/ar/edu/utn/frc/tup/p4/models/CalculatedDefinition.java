package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;

/**
 * Lo que define una pregunta calculada (HU38): las variables del {@code payload} y la
 * formula del {@code criterion}.
 *
 * <p>La formula va en el {@code criterion} y no en el {@code payload} porque es la
 * clave de correccion: con ella el alumno obtiene la respuesta directamente, y lo que
 * es clave nunca viaja a la vista del alumno (HU15). El {@code payload} solo declara
 * las variables; lo que ve el alumno son los valores sorteados para su intento.</p>
 *
 * <p>Se lee siempre de una pregunta ya validada al darla de alta: si algo falta se
 * saltea en vez de fallar, y la validacion es la que dice que campo esta mal.</p>
 *
 * @param formula   la expresion en funcion de las variables
 * @param variables las variables declaradas, en el orden del payload
 */
public record CalculatedDefinition(String formula, List<CalculatedVariable> variables) {

    /** Decimales de las opciones de una opcion multiple: dos opciones son distintas si difieren aca. */
    public static final int OPTION_SCALE = 2;

    /** Distractores de una opcion multiple cuando el criterion no dice cuantos. */
    public static final int DEFAULT_DISTRACTORS = 3;

    /**
     * Semilla fija de las muestras de validacion: el mismo alta da siempre el mismo
     * resultado, y un 400 se puede reproducir. No se usa para sortear intentos.
     */
    private static final long SAMPLE_SEED = 38L;

    /** Sorteos al azar que se suman a los extremos al muestrear el rango. */
    private static final int RANDOM_SAMPLES = 30;

    /**
     * Lee la definicion de una pregunta.
     *
     * @param payload   trae {@code variables}: {@code [{name, min, max, type}]}
     * @param criterion trae {@code formula}
     * @return la definicion; sin tipo declarado, una variable es {@link CalculatedVariable.Kind#DECIMAL}
     */
    public static CalculatedDefinition of(final JsonNode payload, final JsonNode criterion) {
        final JsonNode formula = criterion == null ? null : criterion.path("formula");
        final List<CalculatedVariable> variables = new ArrayList<>();
        final JsonNode declared = payload == null ? null : payload.path("variables");
        if (declared != null && declared.isArray()) {
            declared.forEach(variable -> variableOf(variable).ifPresent(variables::add));
        }
        return new CalculatedDefinition(formula != null && formula.isString() ? formula.stringValue().trim() : "",
                List.copyOf(variables));
    }

    private static Optional<CalculatedVariable> variableOf(final JsonNode variable) {
        if (!variable.path("name").isString() || !variable.path("min").isNumber() || !variable.path("max").isNumber()) {
            return Optional.empty();
        }
        final JsonNode type = variable.path("type");
        final CalculatedVariable.Kind kind = type.isString()
                ? CalculatedVariable.Kind.parse(type.stringValue()).orElse(CalculatedVariable.Kind.DECIMAL)
                : CalculatedVariable.Kind.DECIMAL;
        return Optional.of(new CalculatedVariable(variable.path("name").stringValue().trim(),
                variable.path("min").decimalValue(), variable.path("max").decimalValue(), kind));
    }

    /**
     * Cuantos distractores pide una opcion multiple.
     *
     * @param criterion la clave de la pregunta
     * @return {@code criterion.distractor_count}, o {@value #DEFAULT_DISTRACTORS} si no vino
     */
    public static int distractorCountOf(final JsonNode criterion) {
        final JsonNode count = criterion.path("distractor_count");
        return count.canConvertToInt() ? count.asInt() : DEFAULT_DISTRACTORS;
    }

    /**
     * Redondea un resultado a los decimales con los que se muestran las opciones.
     *
     * @param result el resultado de la formula
     * @return el mismo valor con {@value #OPTION_SCALE} decimales
     */
    public static BigDecimal asOption(final BigDecimal result) {
        return result.setScale(OPTION_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Sortea un valor para cada variable.
     *
     * @param random la fuente de azar
     * @return el valor de cada variable por nombre, en el orden declarado
     */
    public Map<String, BigDecimal> draw(final RandomGenerator random) {
        final Map<String, BigDecimal> values = new LinkedHashMap<>();
        variables.forEach(variable -> values.put(variable.name(), variable.draw(random)));
        return values;
    }

    /**
     * Valores de prueba para validar la formula al darla de alta: todas las variables
     * en su minimo, todas en su maximo, y {@value #RANDOM_SAMPLES} sorteos con semilla fija.
     *
     * <p>Los extremos son donde suelen aparecer una division por cero o una raiz de un
     * negativo ({@code a/b} con {@code b} desde 0, {@code sqrt(x)} con {@code x}
     * negativo). No es una demostracion de que la formula de un numero en todo el
     * rango, pero atrapa los casos comunes; lo que se escape lo reintenta el sorteo.</p>
     *
     * @return los valores de cada muestra
     */
    public List<Map<String, BigDecimal>> samples() {
        final List<Map<String, BigDecimal>> samples = new ArrayList<>();
        final Map<String, BigDecimal> lowest = new LinkedHashMap<>();
        final Map<String, BigDecimal> highest = new LinkedHashMap<>();
        variables.forEach(variable -> {
            lowest.put(variable.name(), variable.min());
            highest.put(variable.name(), variable.max());
        });
        samples.add(lowest);
        samples.add(highest);
        final SplittableRandom random = new SplittableRandom(SAMPLE_SEED);
        for (int i = 0; i < RANDOM_SAMPLES; i++) {
            samples.add(draw(random));
        }
        return samples;
    }

    /**
     * Una fuente de azar con semilla fija, para las comprobaciones del alta.
     *
     * @return siempre la misma secuencia
     */
    public static RandomGenerator validationRandom() {
        return new SplittableRandom(SAMPLE_SEED);
    }
}
