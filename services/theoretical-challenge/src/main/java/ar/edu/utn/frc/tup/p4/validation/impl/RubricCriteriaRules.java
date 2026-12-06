package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * D24 (registro tpi-llm 2026-10-31, R1 y R2): las reglas de los criterios de una rubrica, {@code criteria}.
 *
 * <p>Son las mismas que aplica el Tema 07 ({@code GradingCriteria} de tpi-llm), para que una pregunta que
 * Teoricos acepta nunca reciba un 400 del corrector: de {@value #MAX_CRITERIA} criterios como maximo, cada uno
 * con {@code key}, {@code name}, {@code description} y {@code weight}; pesos mayores que 0 y hasta 100, con hasta
 * {@value #WEIGHT_SCALE} decimales (CI-69), que suman 100 con una tolerancia de 0,05 (tres 33,33
 * suman 99,99 y se aceptan), comparados en decimal; y un tope conjunto de
 * {@value #MAX_TOTAL_TEXT} caracteres para los nombres, las descripciones y la instruccion general. Los largos se
 * cuentan en code points, como {@code grading_instructions}.</p>
 *
 * <p>Vive aparte del validador de la pregunta abierta porque la biblioteca de rubricas guardadas (T-R4) valida
 * sus criterios con estas mismas reglas.</p>
 *
 * <p>Penalizaciones (2026-11-12): las reglas que descuentan un porcentaje de la pregunta si la respuesta no las
 * cumple usan las mismas reglas por entrada, con codigos {@code penalties_*}; ver {@link #validatePenalties}.</p>
 */
public final class RubricCriteriaRules {

    /** R1: cantidad maxima de criterios de una rubrica. */
    public static final int MAX_CRITERIA = 10;

    /** R2: largo maximo del nombre de un criterio, en code points. */
    public static final int MAX_NAME_LENGTH = 100;

    /** R2: largo maximo de la descripcion de un criterio, en code points. */
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

    /** R2: tope de nombres, descripciones e instruccion general juntos, en code points. */
    public static final int MAX_TOTAL_TEXT = 4000;

    /**
     * D19: largo maximo del texto de la rubrica ({@code grading_instructions}) solo, en code points. Es el mismo
     * numero que {@link #MAX_TOTAL_TEXT} pero otra regla: este mide el texto, aquel la suma con los criterios.
     */
    public static final int MAX_GRADING_INSTRUCTIONS = 4000;

    /**
     * CI-69: los 2 decimales de los puntajes. El Tema 07 acepta mas, pero en Teoricos todo puntaje lleva 2 y la
     * biblioteca guarda los pesos en {@code NUMERIC(5,2)}: sin el tope, 33.333 se redondearia en silencio.
     */
    public static final int WEIGHT_SCALE = 2;

    /** R1: lo que tienen que sumar los pesos de los criterios. */
    public static final BigDecimal TOTAL_WEIGHT = BigDecimal.valueOf(100);

    /**
     * Desvio admitido entre la suma de los pesos de los criterios y 100: tres 33,33 suman 99,99 y se aceptan;
     * 99,90 o 100,10 ya se rechazan. Es la misma tolerancia que los huecos de la cloze y las opciones de la
     * opcion multiple.
     */
    public static final BigDecimal SUM_TOLERANCE = new BigDecimal("0.05");

    /**
     * R1: la misma clave que las dimensiones de practicos: letras minusculas, digitos y {@code _}. Publica para el
     * criterio suelto de la biblioteca (T-R4), que la valida con Bean Validation.
     */
    public static final String KEY_REGEX = "^[\\p{Ll}\\p{Nd}_]{1,40}$";

    /** Prefijo de los codigos de error, en la linea de los demas de la respuesta abierta. */
    public static final String CODE = "item.criterion.open_answer.";

    /** D19: el texto de la rubrica pasa {@link #MAX_GRADING_INSTRUCTIONS}. */
    public static final String GRADING_INSTRUCTIONS_TOO_LONG = CODE + "grading_instructions_too_long";

    /** R1: la clave compilada. */
    private static final Pattern KEY = Pattern.compile(KEY_REGEX);

    private RubricCriteriaRules() {
    }

    /**
     * Valida los criterios. Una lista ausente, {@code null} o vacia es valida: la rubrica sigue siendo un solo texto.
     * La vacia vale lo mismo que ausente, como en la biblioteca (T-R4), que devuelve {@code []} para una rubrica de
     * solo texto; asi el front la carga en la pregunta tal como llega. El pedido al Tema 07 no la manda.
     *
     * <p>La suma de los pesos solo se revisa si cada criterio es valido, igual que el Tema 07: con un peso
     * invalido la suma no dice nada nuevo.</p>
     *
     * @param criteria            el valor de {@code criteria}, nunca {@code null} (usar {@link JsonNode#path(String)})
     * @param generalInstructions la instruccion general que viaja con los criterios ({@code grading_instructions});
     *                            cuenta para el tope conjunto si es texto
     * @param path                la ruta de {@code criteria} en los errores, por ejemplo {@code criterion.criteria}
     * @return los problemas encontrados, cada uno con su ruta; vacio si son validos
     */
    public static List<PayloadViolation> validate(final JsonNode criteria, final JsonNode generalInstructions,
                                                  final String path) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final int own = validateList(criteria, path, ListKind.CRITERIA, Set.of(), violations);
        // Sin criterios, la instruccion general sola tiene su propio tope (MAX_GRADING_INSTRUCTIONS).
        if (own > 0 && textLength(generalInstructions) + own > MAX_TOTAL_TEXT) {
            violations.add(new PayloadViolation(path, CODE + "criteria_text_too_long"));
        }
        return violations;
    }

    /**
     * Penalizaciones (2026-11-12): valida las reglas que descuentan puntaje si la respuesta no las cumple. Son las
     * mismas reglas que los criterios, con dos diferencias: los pesos suman <em>hasta</em> 100 (no exactamente
     * 100), porque cada peso es el porcentaje de la pregunta que se descuenta; y una clave no puede repetir la de
     * un criterio, porque el Tema 07 las evalua en la misma salida. Una lista ausente, {@code null} o vacia es
     * valida: la pregunta no penaliza. Sus textos suman al tope conjunto de {@value #MAX_TOTAL_TEXT} con los
     * criterios y la instruccion general; si los criterios solos ya lo pasan, el problema es de ellos y no se
     * repite aca.
     *
     * @param penalties           el valor de {@code penalties}, nunca {@code null}
     * @param criteria            el valor de {@code criteria}, para las claves y el tope de texto; nunca {@code null}
     * @param generalInstructions la instruccion general ({@code grading_instructions}), si es texto
     * @param path                la ruta de {@code penalties} en los errores, por ejemplo {@code criterion.penalties}
     * @return los problemas encontrados, cada uno con su ruta; vacio si son validas
     */
    public static List<PayloadViolation> validatePenalties(final JsonNode penalties, final JsonNode criteria,
                                                           final JsonNode generalInstructions, final String path) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final int before = textLength(generalInstructions) + listText(criteria);
        final int own = validateList(penalties, path, ListKind.PENALTIES, keysOf(criteria), violations);
        if (own > 0 && before <= MAX_TOTAL_TEXT && before + own > MAX_TOTAL_TEXT) {
            violations.add(new PayloadViolation(path, CODE + "penalties_text_too_long"));
        }
        return violations;
    }

    /**
     * Las reglas comunes de una lista de criterios o de penalizaciones: forma, cantidad, claves, textos y pesos.
     * La suma de los pesos solo se revisa si cada entrada es valida.
     *
     * @param list       la lista, nunca {@code null}
     * @param path       su ruta en los errores
     * @param kind       si son criterios o penalizaciones: el prefijo de los codigos y la regla de la suma
     * @param reserved   claves que la lista no puede usar (las de los criterios, para las penalizaciones)
     * @param violations donde se suman los problemas
     * @return los code points de los nombres y descripciones; 0 si la lista esta ausente, vacia o no es una lista
     */
    private static int validateList(final JsonNode list, final String path, final ListKind kind,
                                    final Set<String> reserved, final List<PayloadViolation> violations) {
        if (list.isMissingNode() || list.isNull()) {
            return 0;
        }
        final String code = CODE + kind.prefix;
        if (!list.isArray()) {
            violations.add(new PayloadViolation(path, code + "_must_be_array"));
            return 0;
        }
        if (list.isEmpty()) {
            return 0;
        }
        if (list.size() > MAX_CRITERIA) {
            violations.add(new PayloadViolation(path, code + "_count"));
            return 0;
        }
        final int found = violations.size();
        final KeySets keys = new KeySets(new HashSet<>(), reserved);
        BigDecimal weights = BigDecimal.ZERO;
        for (int index = 0; index < list.size(); index++) {
            final JsonNode entry = list.get(index);
            final String at = path + "[" + index + "]";
            validateKey(entry.path("key"), at, code, keys, violations);
            validateText(entry.path("name"), at + ".name", MAX_NAME_LENGTH, code + "_name", violations);
            validateText(entry.path("description"), at + ".description", MAX_DESCRIPTION_LENGTH,
                    code + "_description", violations);
            weights = weights.add(validateWeight(entry.path("weight"), at, code, violations));
        }
        if (violations.size() == found && !kind.sumIsValid(weights)) {
            violations.add(new PayloadViolation(path, code + "_weights_sum"));
        }
        return listText(list);
    }

    private static void validateKey(final JsonNode key, final String at, final String code, final KeySets sets,
                                    final List<PayloadViolation> violations) {
        if (!key.isString() || !KEY.matcher(key.stringValue()).matches()) {
            violations.add(new PayloadViolation(at + ".key", code + "_key_invalid"));
        } else if (sets.reserved().contains(key.stringValue())) {
            violations.add(new PayloadViolation(at + ".key", code + "_key_matches_criterion"));
        } else if (!sets.seen().add(key.stringValue())) {
            violations.add(new PayloadViolation(at + ".key", code + "_key_repeated"));
        }
    }

    private static void validateText(final JsonNode text, final String at, final int max, final String code,
                                     final List<PayloadViolation> violations) {
        if (!text.isString() || text.stringValue().isBlank()) {
            violations.add(new PayloadViolation(at, code + "_required"));
        } else if (codePoints(text.stringValue()) > max) {
            violations.add(new PayloadViolation(at, code + "_too_long"));
        }
    }

    /**
     * Los code points de los nombres y descripciones de una lista, para el tope conjunto.
     *
     * @param list la lista; si no es una lista, cuenta 0
     * @return la suma
     */
    private static int listText(final JsonNode list) {
        if (!list.isArray()) {
            return 0;
        }
        int text = 0;
        for (final JsonNode entry : list) {
            text += textLength(entry.path("name")) + textLength(entry.path("description"));
        }
        return text;
    }

    private static Set<String> keysOf(final JsonNode criteria) {
        final Set<String> keys = new HashSet<>();
        if (criteria.isArray()) {
            for (final JsonNode entry : criteria) {
                if (entry.path("key").isString()) {
                    keys.add(entry.path("key").stringValue());
                }
            }
        }
        return keys;
    }

    /**
     * El peso, si es valido, para sumarlo; si no, cero y el problema anotado.
     *
     * @param weight     el valor de {@code weight}
     * @param at         la ruta del criterio
     * @param code       el prefijo del codigo, de criterio o de penalizacion
     * @param violations donde se suman los problemas
     * @return el peso en decimal, o cero si no es valido
     */
    private static BigDecimal validateWeight(final JsonNode weight, final String at, final String code,
                                             final List<PayloadViolation> violations) {
        if (!JsonNumbers.isFinite(weight)) {
            violations.add(new PayloadViolation(at + ".weight", code + "_weight_invalid"));
            return BigDecimal.ZERO;
        }
        final BigDecimal value = weight.decimalValue();
        if (value.signum() <= 0 || value.compareTo(TOTAL_WEIGHT) > 0) {
            violations.add(new PayloadViolation(at + ".weight", code + "_weight_invalid"));
            return BigDecimal.ZERO;
        }
        if (value.stripTrailingZeros().scale() > WEIGHT_SCALE) {
            violations.add(new PayloadViolation(at + ".weight", code + "_weight_scale"));
            return BigDecimal.ZERO;
        }
        return value;
    }

    private static int textLength(final JsonNode text) {
        return text.isString() ? codePoints(text.stringValue()) : 0;
    }

    /**
     * El largo de un texto en code points: un emoji o un caracter fuera del BMP cuenta como uno, igual que lo
     * cuenta el docente y el Tema 07.
     *
     * @param text el texto, no {@code null}
     * @return la cantidad de code points
     */
    public static int codePoints(final String text) {
        return text.codePointCount(0, text.length());
    }

    /**
     * Las claves ya vistas en la lista y las que no puede usar.
     *
     * @param seen     las claves de la lista hasta ahora
     * @param reserved las de los criterios, para una lista de penalizaciones
     */
    private record KeySets(Set<String> seen, Set<String> reserved) {
    }

    /**
     * Si una lista es de criterios o de penalizaciones: el prefijo de sus codigos de error y la regla de la suma.
     */
    private enum ListKind {
        /** D24: los criterios suman 100, con la tolerancia de {@link #SUM_TOLERANCE}. */
        CRITERIA("criteria", true),
        /** Penalizaciones: suman hasta 100, el porcentaje de la pregunta que se puede descontar. */
        PENALTIES("penalties", false);

        /** El prefijo de los codigos, despues de {@link #CODE}. */
        private final String prefix;

        /** Si la suma tiene que dar 100 con tolerancia; si no, hasta 100. */
        private final boolean exactSum;

        ListKind(final String codePrefix, final boolean exact) {
            this.prefix = codePrefix;
            this.exactSum = exact;
        }

        private boolean sumIsValid(final BigDecimal weights) {
            if (exactSum) {
                return weights.subtract(TOTAL_WEIGHT).abs().compareTo(SUM_TOLERANCE) <= 0;
            }
            return weights.compareTo(TOTAL_WEIGHT) <= 0;
        }
    }
}
