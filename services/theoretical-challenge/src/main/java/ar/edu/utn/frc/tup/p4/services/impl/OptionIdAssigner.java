package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import ar.edu.utn.frc.tup.p4.models.OptionList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * HU48 (FIX-5) - Completa los ids de las opciones de una version antes de guardarla, para que la
 * identidad de cada opcion siga de una version a la siguiente (CI-67).
 *
 * <p>Si el pedido trae los ids, se respetan: es el profesor diciendo que opcion es cual. Si no
 * los trae (el front de hoy manda solo los textos), se heredan de la version anterior, en este
 * orden:</p>
 * <ol>
 *   <li>la opcion con el <strong>mismo texto</strong> conserva su id: reordenar o borrar otra
 *       opcion no le cambia la identidad;</li>
 *   <li>una opcion de texto nuevo toma el id de la <strong>misma posicion</strong>, si nadie lo
 *       uso: es la forma de corregir una errata sin mandar ids;</li>
 *   <li>lo que queda recibe un id que no existia en la version anterior.</li>
 * </ol>
 *
 * <p>Un id nuevo nunca repite uno que la lista tuvo en alguna version anterior.</p>
 *
 * <p>La heuristica es conservadora a proposito: si adivina mal, la edicion se clasifica como
 * recalculo o se rechaza por reutilizar un id (HU48, CA3), nunca pasa como errata.</p>
 */
public final class OptionIdAssigner {

    private OptionIdAssigner() {
    }

    /**
     * El payload a guardar, con un id por opcion en cada lista con identidad.
     *
     * @param type    el tipo de la version nueva
     * @param payload el payload nuevo, ya normalizado a snake_case
     * @param history las versiones anteriores, de la mas vieja a la mas nueva; vacia en un alta
     * @return una copia del payload con los ids completos; el mismo nodo si el tipo no tiene listas con id
     */
    public static JsonNode assign(final ItemType type, final JsonNode payload, final List<ItemVersionView> history) {
        final List<OptionList> lists = OptionList.of(type);
        if (lists.isEmpty() || !(payload instanceof ObjectNode object)) {
            return payload;
        }
        final ObjectNode result = object.deepCopy();
        final ItemVersionView previous = history.isEmpty() ? null : history.getLast();
        final boolean samePreviousType = previous != null && previous.type() == type;
        for (final OptionList list : lists) {
            if (!list.list(result).isArray() || list.declaredIds(result).isArray()) {
                continue;
            }
            final List<String> previousTexts = samePreviousType ? list.texts(previous.payload()) : List.of();
            final List<String> previousIds = samePreviousType ? list.ids(previous.payload()) : List.of();
            final ArrayNode ids = result.putArray(list.idsField());
            inherit(list.texts(result), previousTexts, previousIds, reservedIds(list, type, history)).forEach(ids::add);
        }
        return result;
    }

    /**
     * Los ids de una lista sin ids declarados, heredados de la version anterior.
     *
     * @param texts         los textos nuevos, en orden
     * @param previousTexts los textos de la version anterior
     * @param previousIds   los ids de la version anterior, en el mismo orden que sus textos
     * @param reserved      los ids que la lista tuvo alguna vez: uno nuevo nunca repite ninguno
     * @return un id por texto nuevo, sin repetir
     */
    static List<String> inherit(final List<String> texts, final List<String> previousTexts,
                                final List<String> previousIds, final Set<String> reserved) {
        final String[] assigned = new String[texts.size()];
        final Set<String> used = new HashSet<>();
        for (int index = 0; index < texts.size(); index++) {
            final int previous = unusedIndexOfText(texts.get(index), previousTexts, previousIds, used);
            if (previous >= 0) {
                assigned[index] = previousIds.get(previous);
                used.add(assigned[index]);
            }
        }
        for (int index = 0; index < texts.size(); index++) {
            if (assigned[index] == null && index < previousIds.size() && !used.contains(previousIds.get(index))) {
                assigned[index] = previousIds.get(index);
                used.add(assigned[index]);
            }
        }
        int next = 0;
        for (int index = 0; index < texts.size(); index++) {
            if (assigned[index] == null) {
                while (reserved.contains(OptionList.implicitId(next)) || used.contains(OptionList.implicitId(next))) {
                    next++;
                }
                assigned[index] = OptionList.implicitId(next);
                used.add(assigned[index]);
            }
        }
        return new ArrayList<>(List.of(assigned));
    }

    /**
     * Los ids que la lista tuvo en cualquier version anterior del mismo tipo, implicitos incluidos.
     *
     * <p>Un id retirado no se vuelve a generar: una version vieja que todavia usa un contenido o un
     * borrador lo sigue nombrando con su significado de entonces (HU48, R1 de la revision).</p>
     *
     * @param list    la lista
     * @param type    el tipo de la version nueva
     * @param history las versiones anteriores
     * @return los ids usados alguna vez
     */
    private static Set<String> reservedIds(final OptionList list, final ItemType type,
                                           final List<ItemVersionView> history) {
        final Set<String> reserved = new HashSet<>();
        for (final ItemVersionView version : history) {
            if (version.type() == type) {
                reserved.addAll(list.ids(version.payload()));
            }
        }
        return reserved;
    }

    private static int unusedIndexOfText(final String text, final List<String> previousTexts,
                                         final List<String> previousIds, final Set<String> used) {
        for (int previous = 0; previous < previousTexts.size(); previous++) {
            if (previousTexts.get(previous).equals(text) && !used.contains(previousIds.get(previous))) {
                return previous;
            }
        }
        return -1;
    }
}
