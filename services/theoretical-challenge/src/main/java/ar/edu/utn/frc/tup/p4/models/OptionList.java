package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * HU48 (FIX-5) - Una lista del {@code payload} cuyas opciones tienen identidad propia: el id
 * de una opcion es su significado, no su posicion ni su texto (CI-67).
 *
 * <p>Los ids viajan en un arreglo paralelo a la lista ({@code options} y {@code option_ids}),
 * en el mismo orden. Se eligio un arreglo aparte y no opciones como objetos porque la clave
 * ({@code correct_index}, {@code pairs}, {@code order}), la respuesta del alumno y el front
 * siguen siendo por posicion o por texto, y ninguno de ellos tiene que cambiar.</p>
 *
 * <p>Una version guardada antes de HU48 no tiene el arreglo: sus ids son <em>implicitos</em> y
 * salen de la posicion ({@code a}, {@code b}, {@code c}...). Asi no hace falta reescribir
 * versiones que ya usa un contenido.</p>
 *
 * @param field      la lista visible, por ejemplo {@code options}
 * @param idsField   su arreglo de ids, en snake_case como se guarda ({@code option_ids})
 */
public record OptionList(String field, String idsField) {

    /** Las listas con identidad de cada tipo; los demas tipos no tienen opciones con id. */
    private static final Map<ItemType, List<OptionList>> BY_TYPE = Map.of(
            ItemType.MULTIPLE_CHOICE, List.of(new OptionList("options", "option_ids")),
            ItemType.MATCHING, List.of(new OptionList("left", "left_ids"),
                    new OptionList("right", "right_ids")),
            ItemType.ORDERING, List.of(new OptionList("items", "item_ids")));

    /** Cantidad de letras del alfabeto de los ids implicitos. */
    private static final int ALPHABET = 26;

    /**
     * Las listas con identidad de un tipo de pregunta.
     *
     * @param type el tipo, puede ser {@code null}
     * @return las listas, vacia si el tipo no tiene opciones con id
     */
    public static List<OptionList> of(final ItemType type) {
        return type == null ? List.of() : BY_TYPE.getOrDefault(type, List.of());
    }

    /**
     * Los nombres de todos los arreglos de ids, de todos los tipos: lo que no tiene que ver el alumno.
     *
     * @return los campos de ids en snake_case
     */
    public static List<String> allIdsFields() {
        return BY_TYPE.values().stream().flatMap(List::stream).map(OptionList::idsField).distinct().toList();
    }

    /**
     * El id implicito de la posicion {@code index}: {@code a}..{@code z}, {@code aa}, {@code ab}...
     *
     * @param index la posicion, desde 0
     * @return el id que tiene la opcion de esa posicion si la version no guarda ids
     */
    public static String implicitId(final int index) {
        final StringBuilder id = new StringBuilder();
        int remaining = index + 1;
        while (remaining > 0) {
            remaining--;
            id.insert(0, (char) ('a' + remaining % ALPHABET));
            remaining /= ALPHABET;
        }
        return id.toString();
    }

    /**
     * La lista visible del payload.
     *
     * @param payload el payload, en snake_case; puede ser {@code null}
     * @return el nodo de la lista, o un nodo ausente si no hay payload o no trae la lista
     */
    public JsonNode list(final JsonNode payload) {
        return payload == null ? MissingNode.getInstance() : payload.path(field);
    }

    /**
     * El arreglo de ids tal como vino, sin completar.
     *
     * @param payload el payload, en snake_case; puede ser {@code null}
     * @return el nodo de ids, ausente si no hay payload o no vino
     */
    public JsonNode declaredIds(final JsonNode payload) {
        return payload == null ? MissingNode.getInstance() : payload.path(idsField);
    }

    /**
     * Los textos de la lista, en orden.
     *
     * @param payload el payload
     * @return un texto por opcion; vacia si la lista no es un arreglo
     */
    public List<String> texts(final JsonNode payload) {
        final List<String> texts = new ArrayList<>();
        final JsonNode list = list(payload);
        if (list.isArray()) {
            list.forEach(option -> texts.add(option.isValueNode() ? option.asString() : option.toString()));
        }
        return texts;
    }

    /**
     * Los ids de la lista, en el mismo orden que sus textos: los guardados si hay uno por
     * opcion, o los implicitos por posicion si no.
     *
     * @param payload el payload
     * @return un id por opcion
     */
    public List<String> ids(final JsonNode payload) {
        final int size = texts(payload).size();
        final JsonNode declared = declaredIds(payload);
        final List<String> ids = new ArrayList<>(size);
        if (declared.isArray() && declared.size() == size) {
            declared.forEach(id -> ids.add(id.asString()));
            return ids;
        }
        for (int index = 0; index < size; index++) {
            ids.add(implicitId(index));
        }
        return ids;
    }
}
