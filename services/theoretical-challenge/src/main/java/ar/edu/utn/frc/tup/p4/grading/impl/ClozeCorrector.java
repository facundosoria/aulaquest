package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ScoringMode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Corrige respuestas anidadas / Cloze (HU40): corrige cada hueco con el
 * {@link Corrector} de su subtipo y devuelve el promedio ponderado por los pesos de los
 * huecos, como fraccion 0..1.
 *
 * <p>Es un contenedor sin regla de correccion propia: lo unico que hace es despachar.
 * Para cada hueco de {@code criterion.blanks} busca el {@link Corrector} registrado para su
 * {@code type} y le pasa el {@code criterion} del hueco y la respuesta que el alumno dio a
 * ese hueco (la de {@code response.blanks[].index}); despues pondera la fraccion que
 * devuelve por {@code points}. Reusa los correctores de cada subtipo, no reimplementa ninguno,
 * asi que los formatos de {@code criterion} y de respuesta de cada hueco son los mismos que
 * los de ese subtipo suelto (HU37, HU41). Un hueco cuyo subtipo no tiene corrector suma 0 sin
 * romper la correccion del resto, igual que el resto del puerto {@link Corrector}. Un hueco no
 * puede ser CLOZE.</p>
 *
 * <p>Como en Moodle, una opcion multiple por pesos con peso negativo resta en su hueco, hasta el
 * valor completo del hueco. Los huecos de texto no restan nunca. El total de la pregunta no baja
 * del piso de su clave ({@code scoring.floor}: 0 por defecto, -1 con penalizacion).</p>
 *
 * <p>No hubo cambio de interfaz: {@link Corrector} sigue siendo
 * {@code score(criterion, response)} y CLOZE se registra como un tipo mas.</p>
 *
 * <p>Recibe los correctores por {@link ObjectProvider} y no directamente: como esta
 * clase es a su vez un {@link Corrector}, la inyeccion directa de la lista se
 * referenciaria a si misma y Spring detectaria un ciclo.</p>
 */
@Component
@RequiredArgsConstructor
public class ClozeCorrector implements Corrector {

    /** Escala del cociente interno, antes de que GradingService redondee la nota a 2 decimales. */
    private static final int FRACTION_SCALE = 10;

    /** Lo que mas puede restar un hueco: su valor completo, en negativo. */
    private static final BigDecimal FULL_BLANK_PENALTY = BigDecimal.ONE.negate();

    /** Provee los correctores de subtipo, resuelto en forma diferida para romper el ciclo. */
    private final ObjectProvider<List<Corrector>> correctorsProvider;

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return {@link ItemType#CLOZE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.CLOZE;
    }

    /**
     * Corrige cada hueco con el corrector de su subtipo y pondera por su peso.
     *
     * @param criterion trae {@code total_points}, {@code scoring} opcional y {@code blanks} con
     *                  {@code type}, {@code points} y {@code criterion} por hueco
     * @param response  trae {@code blanks} con {@code index} y {@code response} por hueco
     * @return la fraccion acertada del item: de 0 a 1, o negativa (no menor que el piso de la
     *         pregunta) si los huecos restaron
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        final JsonNode blanks = criterion.path("blanks");
        final JsonNode totalNode = criterion.path("total_points");
        if (!blanks.isArray() || blanks.isEmpty() || !totalNode.isNumber()) {
            return BigDecimal.ZERO;
        }
        final BigDecimal total = totalNode.decimalValue();
        if (total.signum() <= 0) {
            return BigDecimal.ZERO;
        }

        BigDecimal earned = BigDecimal.ZERO;
        BigDecimal possible = BigDecimal.ZERO;
        boolean invalidWeight = false;
        for (final BlankScore blank : scoreBlanks(criterion, response)) {
            earned = earned.add(blank.earned());
            possible = possible.add(blank.possible());
            invalidWeight |= blank.possible().signum() == 0;
        }
        // Se normaliza por la suma real de los pesos y no por total_points: tres 33,33 suman 99,99 y una
        // respuesta perfecta tiene que dar 1. Si la suma no sirve (cero, o algun peso invalido en un criterion
        // mal cargado), queda total_points como antes.
        final BigDecimal denominator = possible.signum() > 0 && !invalidWeight ? possible : total;
        // El total no baja del piso de la pregunta: 0 por defecto, -1 si la clave trae penalizacion.
        return earned.divide(denominator, FRACTION_SCALE, RoundingMode.HALF_UP)
                .max(ScoringRule.floorOf(criterion));
    }

    /**
     * HU74 (tarea #8195) - Lo que vale y lo que obtuvo cada hueco, con la misma regla de {@link #score}:
     * la revision del alumno muestra por hueco lo mismo con lo que se puntuo el item.
     *
     * @param criterion trae {@code blanks} con {@code type}, {@code points} y {@code criterion} por hueco
     * @param response  trae {@code blanks} con {@code index} y {@code response} por hueco
     * @return una entrada por hueco, en el orden del criterio, con los puntos en la escala de {@code total_points}
     *         (lo obtenido puede ser negativo, hasta lo que valia el hueco);
     *         vacio si el criterio no tiene huecos
     */
    public List<BlankScore> scoreBlanks(final JsonNode criterion, final JsonNode response) {
        final JsonNode blanks = criterion.path("blanks");
        if (!blanks.isArray()) {
            return List.of();
        }
        final Map<Integer, JsonNode> answers = answersByIndex(response);
        final Map<ItemType, Corrector> subCorrectors = subCorrectors();
        final List<BlankScore> scores = new ArrayList<>();
        for (int i = 0; i < blanks.size(); i++) {
            final JsonNode blank = blanks.get(i);
            final JsonNode answer = answers.getOrDefault(i, MissingNode.getInstance());
            final JsonNode points = blank.path("points");
            final BigDecimal possible = points.isNumber() && points.decimalValue().signum() > 0
                    ? points.decimalValue() : BigDecimal.ZERO;
            scores.add(new BlankScore(i, possible, blankEarned(blank, answer, subCorrectors)));
        }
        return scores;
    }

    /**
     * El puntaje de un hueco.
     *
     * @param index    la posicion del hueco, desde 0
     * @param possible lo que vale, en la escala de {@code total_points} del criterio
     * @param earned   lo que obtuvo el alumno, de {@code -possible} a {@code possible}; negativo
     *                 solo si el hueco es de opcion multiple por pesos y marco un peso negativo
     */
    public record BlankScore(int index, BigDecimal possible, BigDecimal earned) {
    }

    private BigDecimal blankEarned(final JsonNode blank, final JsonNode response,
                                   final Map<ItemType, Corrector> subCorrectors) {
        final JsonNode points = blank.path("points");
        if (!points.isNumber() || points.decimalValue().signum() <= 0) {
            // Peso no valido o no positivo: suma 0, nunca resta (defensa ante un criterion mal cargado por API).
            return BigDecimal.ZERO;
        }
        final ItemType subType = parseType(blank.path("type").asText(""));
        final Corrector corrector = subType == null ? null : subCorrectors.get(subType);
        if (corrector == null) {
            // Hueco con subtipo sin corrector: suma 0, no rompe la correccion del resto (tarea 9).
            return BigDecimal.ZERO;
        }
        final BigDecimal fraction = blankFraction(subType, blank.path("criterion"), response, corrector);
        return points.decimalValue().multiply(fraction);
    }

    /**
     * La fraccion de un hueco. Solo una opcion multiple por pesos puede bajar de 0, hasta -1: su
     * corrector recorta al piso de su propia clave (0), asi que para ese hueco se pide el piso
     * {@code -100} en una copia de la clave. Los demas subtipos, y la opcion multiple sin pesos,
     * no restan: su penalizacion es de la pregunta entera.
     *
     * @param subType      el subtipo del hueco
     * @param subCriterion la clave del hueco, sin modificar
     * @param response     la respuesta del alumno a ese hueco
     * @param corrector    el corrector del subtipo
     * @return la fraccion del hueco, de -1 a 1
     */
    private static BigDecimal blankFraction(final ItemType subType, final JsonNode subCriterion,
                                            final JsonNode response, final Corrector corrector) {
        if (subType == ItemType.MULTIPLE_CHOICE && subCriterion.isObject()
                && ScoringRule.modeOf(subCriterion) == ScoringMode.WEIGHTED) {
            return corrector.score(withFullPenaltyFloor((ObjectNode) subCriterion), response)
                    .max(FULL_BLANK_PENALTY)
                    .min(BigDecimal.ONE);
        }
        return corrector.score(subCriterion, response).max(BigDecimal.ZERO);
    }

    private static ObjectNode withFullPenaltyFloor(final ObjectNode criterion) {
        final ObjectNode copy = criterion.deepCopy();
        final JsonNode existing = copy.path("scoring");
        final ObjectNode scoring = existing.isObject() ? (ObjectNode) existing : copy.putObject("scoring");
        scoring.put("floor", ScoringRule.FULL_PENALTY);
        return copy;
    }

    private Map<Integer, JsonNode> answersByIndex(final JsonNode response) {
        final Map<Integer, JsonNode> byIndex = new HashMap<>();
        if (response == null) {
            return byIndex;
        }
        final JsonNode blanks = response.path("blanks");
        if (!blanks.isArray()) {
            return byIndex;
        }
        for (final JsonNode blank : blanks) {
            final JsonNode index = blank.path("index");
            if (index.canConvertToInt()) {
                byIndex.putIfAbsent(index.asInt(), blank.path("response"));
            }
        }
        return byIndex;
    }

    private ItemType parseType(final String raw) {
        return Arrays.stream(ItemType.values())
                .filter(type -> type.name().equals(raw))
                .findFirst()
                .orElse(null);
    }

    private Map<ItemType, Corrector> subCorrectors() {
        return correctorsProvider.getObject().stream()
                .filter(corrector -> corrector.supportedType() != ItemType.CLOZE)
                .collect(Collectors.toMap(Corrector::supportedType, Function.identity()));
    }
}
