package ar.edu.utn.frc.tup.p4.services.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Emparejar y ordenar como los arman y leen todos los formatos de archivo, con la misma forma que el alta manual.
 *
 * <ul>
 *   <li>Emparejar: {@code payload.left} y {@code payload.right}, y {@code criterion.pairs} con {@code {left, right}}.
 *       Un elemento de la derecha que no esta en ningun par es un distractor. Dos de la izquierda pueden ir a la misma
 *       de la derecha, asi que la derecha se arma sin repetidos.</li>
 *   <li>Ordenar: {@code payload.items} y {@code criterion.order}. Un archivo solo trae el orden correcto, asi que los
 *       dos son la misma lista: el servicio mezcla {@code items} por alumno al mostrarla (HU15).</li>
 * </ul>
 *
 * <p>No valida: las reglas de cada tipo las aplica despues el validador del alta, igual que para el resto de los
 * tipos de un archivo.</p>
 */
final class MatchingAndOrdering {

    /** El lado izquierdo de emparejar. */
    static final String LEFT = "left";

    /** El lado derecho de emparejar. */
    static final String RIGHT = "right";

    /** Los pares correctos de emparejar. */
    static final String PAIRS = "pairs";

    /** Los elementos de ordenar. */
    static final String ITEMS = "items";

    /** El orden correcto de ordenar. */
    static final String ORDER = "order";

    private MatchingAndOrdering() {
    }

    /**
     * Arma un emparejar.
     *
     * @param pairs       los pares correctos, en el orden del archivo
     * @param distractors los elementos de la derecha que no van con ninguno
     * @param payload     donde se ponen {@code left} y {@code right}
     * @param criterion   donde se ponen los {@code pairs}
     */
    static void matching(final List<Pair> pairs, final List<String> distractors, final ObjectNode payload,
                         final ObjectNode criterion) {
        final ArrayNode left = payload.putArray(LEFT);
        final Set<String> right = new LinkedHashSet<>();
        final ArrayNode keys = criterion.putArray(PAIRS);
        for (final Pair pair : pairs) {
            left.add(pair.left());
            right.add(pair.right());
            keys.addObject().put(LEFT, pair.left()).put(RIGHT, pair.right());
        }
        final ArrayNode rightNode = payload.putArray(RIGHT);
        right.forEach(rightNode::add);
        // Un distractor repetido o igual a una correcta queda repetido: el alta lo rechaza con su regla.
        distractors.forEach(rightNode::add);
    }

    /**
     * Arma un ordenar.
     *
     * @param order     los elementos en el orden correcto
     * @param payload   donde se ponen los {@code items}
     * @param criterion donde se pone el {@code order}
     */
    static void ordering(final List<String> order, final ObjectNode payload, final ObjectNode criterion) {
        final ArrayNode items = payload.putArray(ITEMS);
        final ArrayNode key = criterion.putArray(ORDER);
        order.forEach(items::add);
        order.forEach(key::add);
    }

    /**
     * Los pares correctos de un emparejar del banco.
     *
     * @param criterion el criterio
     * @return los pares, en orden
     */
    static List<Pair> pairsOf(final JsonNode criterion) {
        final List<Pair> pairs = new ArrayList<>();
        for (final JsonNode pair : criterion.path(PAIRS)) {
            pairs.add(new Pair(pair.path(LEFT).asText(""), pair.path(RIGHT).asText("")));
        }
        return pairs;
    }

    /**
     * Los distractores de un emparejar del banco: los de la derecha que no estan en ningun par.
     *
     * @param payload   el contenido visible
     * @param criterion el criterio
     * @return los distractores, en orden
     */
    static List<String> distractorsOf(final JsonNode payload, final JsonNode criterion) {
        final Set<String> paired = new LinkedHashSet<>();
        pairsOf(criterion).forEach(pair -> paired.add(pair.right()));
        final List<String> distractors = new ArrayList<>();
        for (final JsonNode right : payload.path(RIGHT)) {
            if (!paired.contains(right.asText(""))) {
                distractors.add(right.asText(""));
            }
        }
        return distractors;
    }

    /**
     * El orden correcto de un ordenar del banco.
     *
     * @param criterion el criterio
     * @return los elementos en el orden correcto
     */
    static List<String> orderOf(final JsonNode criterion) {
        final List<String> order = new ArrayList<>();
        criterion.path(ORDER).forEach(item -> order.add(item.asText("")));
        return order;
    }

    /**
     * Un par correcto de emparejar.
     *
     * @param left  el elemento de la izquierda
     * @param right el de la derecha que le corresponde
     */
    record Pair(String left, String right) {
    }
}
