package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import ar.edu.utn.frc.tup.p4.models.ScoringMode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * HU15 y HU89: lo que se puede mostrar de una pregunta sin dar la clave de correccion.
 *
 * <p>Lo usan la vista del alumno ({@link StudentContentReader}) y la vista previa del
 * marketplace: las dos proyectan solo los campos publicos del tipo y mezclan las listas cuyo
 * orden cargado es la respuesta (INT-05, CI-53).</p>
 */
final class VisiblePayload {

    /** Cantidad minima de opciones correctas para que sea seleccion multiple. */
    private static final int MULTIPLE_ANSWERS_THRESHOLD = 1;

    /** Tipo con opciones y seleccion simple o multiple. */
    private static final String MULTIPLE_CHOICE = PublicPayload.MULTIPLE_CHOICE;

    private VisiblePayload() {
    }

    /**
     * El payload visible de una pregunta, mezclado con la semilla dada.
     *
     * @param question la pregunta, con su payload y su criterio
     * @param seed     la semilla de la mezcla: por alumno en un intento, por version en una vista previa
     * @return el payload sin criterio ni ids de opcion
     */
    static JsonNode of(final ReadableContent.Question question, final String seed) {
        final JsonNode safePayload = ClozeBlankSubtypes.withSubtypes(question,
                PublicPayload.project(question.type(), question.payload(), question.criterion()));
        return present(question.type(), safePayload, question.criterion(), seed);
    }

    private static JsonNode present(final String type, final JsonNode payload, final JsonNode criterion, final String seed) {
        final JsonNode shuffled = shuffledForStudent(type, payload, seed);
        if (MULTIPLE_CHOICE.equals(type) && shuffled instanceof ObjectNode object) {
            object.put("multiple_answers", hasMultipleAnswers(criterion));
        } else if ("CLOZE".equals(type) && criterion != null) {
            final JsonNode blanks = shuffled.path("blanks");
            for (int index = 0; index < blanks.size(); index++) {
                if (blanks.get(index) instanceof ObjectNode blank) {
                    final JsonNode key = criterion.path("blanks").path(index);
                    blank.set("payload", present(key.path("type").asText(""), blank.path("payload"),
                            key.path("criterion"), seed + ":blank:" + index));
                }
            }
        }
        return shuffled;
    }

    /**
     * HU89: la pregunta como la veria un alumno, para mostrarsela a otro profesor en el
     * marketplace. Sin clave y mezclada igual que para un alumno: en ordenar y emparejar el orden
     * cargado es la respuesta. La semilla es la version, asi la vista previa no cambia entre
     * lecturas.
     *
     * @param question la pregunta, con su payload y su criterio
     * @param seed semilla privada derivada de la version
     * @return el payload visible, sin criterio ni ids de opcion
     */
    static JsonNode preview(final ReadableContent.Question question, final String seed) {
        return of(question, seed);
    }

    /**
     * Deuda de HU15: el orden cargado de {@code items} (ORDERING) y de {@code right}
     * (MATCHING, RANDOM_MATCHING) suele ser la clave. Se mezclan por alumno, siempre igual
     * para el mismo alumno y pregunta; los correctores comparan por texto, no por posicion.
     *
     * @param type    el tipo de la pregunta
     * @param payload la copia sin criterio, que se puede modificar
     * @param seed    la semilla del alumno y la pregunta
     * @return el mismo payload, con la lista visible mezclada si corresponde
     */
    private static JsonNode shuffledForStudent(final String type, final JsonNode payload, final String seed) {
        final String field = switch (type) {
            case "ORDERING" -> "items";
            case "MATCHING", "RANDOM_MATCHING" -> "right";
            default -> null;
        };
        if (field == null || !(payload instanceof ObjectNode object) || !object.path(field).isArray()) {
            return payload;
        }
        final List<JsonNode> elements = new ArrayList<>();
        object.path(field).forEach(elements::add);
        final List<JsonNode> shuffled = IntStream.range(0, elements.size()).boxed()
                .sorted(Comparator.comparing(index -> UUID.nameUUIDFromBytes(
                        (seed + ":" + index).getBytes(StandardCharsets.UTF_8))))
                .map(elements::get)
                .toList();
        final ArrayNode array = object.putArray(field);
        shuffled.forEach(array::add);
        return object;
    }

    /**
     * Una copia sin las claves {@code criterion} en ningun nivel.
     *
     * @param original el JSON guardado, que no se modifica
     * @return la copia sin criterio, o {@code null}
     */
    static JsonNode withoutCriterion(final JsonNode original) {
        if (original == null) {
            return null;
        }
        // La copia evita alterar tanto la entidad como la posterior vista del profesor.
        final JsonNode copy = original.deepCopy();
        removeCriterion(copy);
        return copy;
    }

    private static void removeCriterion(final JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove("criterio");
            object.remove("criterion");
        }
        node.forEach(VisiblePayload::removeCriterion);
    }

    /**
     * Si el alumno marca varias opciones o elige una sola.
     *
     * <p>Con {@code scoring.mode} lo dice el modo: todos menos {@code SINGLE} dejan
     * marcar varias, tambien los que no usan pesos (todo o nada, parcial). Sin modo,
     * una clave de HU69 deja marcar varias si tiene mas de una opcion con peso
     * positivo.</p>
     *
     * @param criterion la clave de la pregunta
     * @return {@code true} si la pregunta es de seleccion multiple
     */
    private static boolean hasMultipleAnswers(final JsonNode criterion) {
        if (criterion == null || !criterion.isObject()) {
            return false;
        }
        final Optional<ScoringMode> mode = ScoringRule.declaredModeOf(criterion);
        if (mode.isPresent()) {
            return mode.get() != ScoringMode.SINGLE;
        }
        final JsonNode weights = criterion.path("weights");
        if (!weights.isArray()) {
            return false;
        }
        int positiveCount = 0;
        for (final JsonNode weight : weights) {
            if (weight.isNumber() && weight.decimalValue().signum() > 0) {
                positiveCount++;
                if (positiveCount > MULTIPLE_ANSWERS_THRESHOLD) {
                    return true;
                }
            }
        }
        return false;
    }
}
