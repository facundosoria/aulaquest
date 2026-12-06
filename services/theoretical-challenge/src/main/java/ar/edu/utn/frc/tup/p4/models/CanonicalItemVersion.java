package ar.edu.utn.frc.tup.p4.models;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * CI-67 - Una version de una pregunta separada en lo que es <em>texto</em> y lo que es
 * <em>clave</em>, para que el diff entre dos versiones diga si una edicion es una errata o
 * un recalculo (HU48).
 *
 * <p>La {@link #key()} es la version <strong>completa</strong> ({@code type}, {@code payload} y
 * {@code criterion}) con dos cambios y nada mas:</p>
 * <ul>
 *   <li>las referencias por posicion o por texto a una opcion con identidad ({@link OptionList})
 *       se reemplazan por su id: {@code correct_index} pasa a {@code correct_id}, los pares de
 *       emparejar y el orden de ordenar pasan a ids, y cada lista visible pasa a su lista de ids;</li>
 *   <li>se sacan los textos que lee el alumno (enunciado, texto de cada opcion, consigna).</li>
 * </ul>
 * <p>Cualquier otro campo, conocido o no, queda en la clave tal cual: un campo que este diff no
 * conoce cuenta como cambio de clave, nunca como errata. Es la mitigacion del riesgo de la HU.</p>
 *
 * @param type  el tipo de la version
 * @param texts cada texto que lee el alumno, por su lugar ({@code statement}, {@code options/b})
 * @param key   la clave canonica, comparable con {@link JsonNode#equals(Object)}
 * @param roles el papel de cada opcion en la clave, por su lugar ({@code options/b} → correcta y peso)
 */
public record CanonicalItemVersion(ItemType type, Map<String, String> texts, JsonNode key,
                                   Map<String, JsonNode> roles) {

    /** Campos del payload que son solo texto para el alumno, por tipo: cambiarlos es una errata. */
    private static final Map<ItemType, List<String>> TEXT_FIELDS = Map.of(
            ItemType.OPEN_ANSWER, List.of("instructions"),
            ItemType.MISSING_WORD, List.of("text"));

    /** El lugar del enunciado en {@link #texts()}. */
    public static final String STATEMENT = "statement";

    /** Fabrica de los nodos de la clave canonica. */
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    /**
     * Arma la forma canonica de una version.
     *
     * @param version la version, con el payload y la clave como JSON
     * @return su forma canonica
     */
    public static CanonicalItemVersion of(final ItemVersionView version) {
        final ItemType type = version.type();
        final JsonNode payload = version.payload() == null ? JSON.objectNode() : version.payload();
        final JsonNode criterion = version.criterion() == null ? JSON.objectNode() : version.criterion();
        final Map<String, String> texts = new LinkedHashMap<>();
        texts.put(STATEMENT, version.statement());
        final Map<String, List<String>> idsByList = optionTexts(type, payload, texts);
        final JsonNode canonicalPayload = canonicalPayload(type, payload, texts);
        final JsonNode canonicalCriterion = criterion.deepCopy();
        final Map<String, JsonNode> roles = new TreeMap<>();
        if (canonicalCriterion instanceof ObjectNode object && type != null) {
            switch (type) {
                case MULTIPLE_CHOICE -> multipleChoice(object, idsByList.get("options"), roles);
                case MATCHING -> matching(object, payload, idsByList, roles);
                case ORDERING -> ordering(object, payload, idsByList.get("items"), roles);
                default -> {
                    // Sin opciones con identidad: la clave se compara tal cual.
                }
            }
        }
        final ObjectNode key = JSON.objectNode();
        key.put("type", type == null ? null : type.name());
        key.set("payload", canonicalPayload);
        key.set("criterion", canonicalCriterion);
        return new CanonicalItemVersion(type, texts, key, roles);
    }

    /**
     * Anota el texto de cada opcion con identidad, por su lugar ({@code options/b}).
     *
     * @param type    el tipo de la version
     * @param payload el payload original
     * @param texts   donde se anotan los textos
     * @return los ids de cada lista, por el nombre de la lista
     */
    private static Map<String, List<String>> optionTexts(final ItemType type, final JsonNode payload,
                                                         final Map<String, String> texts) {
        final Map<String, List<String>> idsByList = new LinkedHashMap<>();
        for (final OptionList list : OptionList.of(type)) {
            final List<String> optionTexts = list.texts(payload);
            final List<String> ids = list.ids(payload);
            idsByList.put(list.field(), ids);
            for (int index = 0; index < ids.size(); index++) {
                texts.put(list.field() + "/" + ids.get(index), optionTexts.get(index));
            }
        }
        return idsByList;
    }

    /**
     * El payload canonico: cada lista con identidad pasa a su lista de ids, y se sacan los campos
     * que son solo texto para el alumno (que se anotan en {@code texts}).
     *
     * @param type    el tipo de la version
     * @param payload el payload original, que no se modifica
     * @param texts   donde se anotan los campos de texto
     * @return una copia canonica del payload
     */
    private static JsonNode canonicalPayload(final ItemType type, final JsonNode payload,
                                             final Map<String, String> texts) {
        final JsonNode canonical = payload.deepCopy();
        if (!(canonical instanceof ObjectNode object)) {
            return canonical;
        }
        for (final OptionList list : OptionList.of(type)) {
            if (list.list(payload).isArray()) {
                object.remove(list.idsField());
                final ArrayNode idArray = object.putArray(list.field());
                list.ids(payload).forEach(idArray::add);
            }
        }
        for (final String field : TEXT_FIELDS.getOrDefault(type, List.of())) {
            final JsonNode text = object.remove(field);
            if (text != null) {
                texts.put("payload/" + field, text.isValueNode() ? text.asString() : text.toString());
            }
        }
        return object;
    }

    /**
     * Opcion multiple: la correcta, las correctas y los pesos pasan de posicion a id.
     *
     * @param criterion la copia de la clave, que se modifica
     * @param ids       los ids de las opciones, en orden
     * @param roles     donde se anota si cada opcion es correcta y su peso
     */
    private static void multipleChoice(final ObjectNode criterion, final List<String> ids,
                                       final Map<String, JsonNode> roles) {
        final SortedSet<String> correct = new TreeSet<>();
        final JsonNode single = criterion.path("correct_index");
        if (single.isIntegralNumber() && single.canConvertToInt() && inRange(single.asInt(), ids)) {
            criterion.remove("correct_index");
            criterion.put("correct_id", ids.get(single.asInt()));
            correct.add(ids.get(single.asInt()));
        }
        final JsonNode many = criterion.path("correct_indexes");
        if (many.isArray() && allInRange(many, ids)) {
            final SortedSet<String> manyIds = new TreeSet<>();
            many.forEach(index -> manyIds.add(ids.get(index.asInt())));
            criterion.remove("correct_indexes");
            final ArrayNode array = criterion.putArray("correct_ids");
            manyIds.forEach(array::add);
            correct.addAll(manyIds);
        }
        final JsonNode weights = criterion.path("weights");
        final Map<String, JsonNode> weightById = new TreeMap<>();
        if (weights.isArray() && weights.size() == ids.size()) {
            final ObjectNode byId = JSON.objectNode();
            for (int index = 0; index < ids.size(); index++) {
                byId.set(ids.get(index), weights.get(index));
                weightById.put(ids.get(index), weights.get(index));
            }
            criterion.remove("weights");
            criterion.set("weights_by_id", byId);
        }
        for (final String id : ids) {
            final ObjectNode role = JSON.objectNode();
            role.put("correct", correct.contains(id));
            role.set("weight", weightById.get(id));
            roles.put("options/" + id, role);
        }
    }

    /**
     * Emparejar: cada par pasa de textos a ids, y los pares se ordenan porque su orden no importa.
     *
     * @param criterion la copia de la clave, que se modifica
     * @param payload   el payload, para traducir texto a id
     * @param idsByList los ids de {@code left} y {@code right}
     * @param roles     donde se anota la pareja de cada elemento
     */
    private static void matching(final ObjectNode criterion, final JsonNode payload,
                                 final Map<String, List<String>> idsByList, final Map<String, JsonNode> roles) {
        final JsonNode pairs = criterion.path("pairs");
        if (!pairs.isArray()) {
            return;
        }
        final Map<String, String> leftIds = idByText(OptionList.of(ItemType.MATCHING).get(0), payload);
        final Map<String, String> rightIds = idByText(OptionList.of(ItemType.MATCHING).get(1), payload);
        final List<ObjectNode> canonical = StreamSupport.stream(pairs.spliterator(), false)
                .map(pair -> canonicalPair(pair, leftIds, rightIds))
                .sorted(Comparator.comparing(ObjectNode::toString))
                .toList();
        final ArrayNode sorted = criterion.putArray("pairs");
        canonical.forEach(sorted::add);
        final Map<String, SortedSet<String>> partners = new TreeMap<>(partnersOf(canonical, "left", "right"));
        partners.putAll(partnersOf(canonical, "right", "left"));
        for (final Map.Entry<String, List<String>> list : idsByList.entrySet()) {
            for (final String id : list.getValue()) {
                final ArrayNode role = JSON.arrayNode();
                partners.getOrDefault(list.getKey() + "/" + id, Collections.emptySortedSet()).forEach(role::add);
                roles.put(list.getKey() + "/" + id, role);
            }
        }
    }

    /**
     * Un par de emparejar con sus dos lados traducidos a id, si existen.
     *
     * @param pair     el par original
     * @param leftIds  el id de cada texto de la izquierda
     * @param rightIds el id de cada texto de la derecha
     * @return una copia del par con ids
     */
    private static ObjectNode canonicalPair(final JsonNode pair, final Map<String, String> leftIds,
                                            final Map<String, String> rightIds) {
        final ObjectNode copy = pair.isObject() ? (ObjectNode) pair.deepCopy() : JSON.objectNode();
        translate(copy, "left", leftIds);
        translate(copy, "right", rightIds);
        return copy;
    }

    /**
     * Con quien queda emparejado cada elemento de un lado.
     *
     * @param pairs los pares ya traducidos a ids
     * @param from  el lado del elemento ({@code left} o {@code right})
     * @param to    el otro lado
     * @return las parejas de cada elemento, por su lugar ({@code left/a})
     */
    private static Map<String, SortedSet<String>> partnersOf(final List<ObjectNode> pairs, final String from,
                                                            final String to) {
        return pairs.stream().collect(Collectors.groupingBy(pair -> from + "/" + pair.path(from).asString(""),
                TreeMap::new, Collectors.mapping(pair -> pair.path(to).asString(""),
                        Collectors.toCollection(TreeSet::new))));
    }

    /**
     * Ordenar: el orden correcto pasa de textos a ids.
     *
     * @param criterion la copia de la clave, que se modifica
     * @param payload   el payload, para traducir texto a id
     * @param ids       los ids de los elementos, en el orden cargado
     * @param roles     donde se anota la posicion correcta de cada elemento
     */
    private static void ordering(final ObjectNode criterion, final JsonNode payload, final List<String> ids,
                                 final Map<String, JsonNode> roles) {
        final JsonNode order = criterion.path("order");
        if (!order.isArray()) {
            return;
        }
        final Map<String, String> byText = idByText(OptionList.of(ItemType.ORDERING).get(0), payload);
        final ArrayNode canonical = JSON.arrayNode();
        for (int position = 0; position < order.size(); position++) {
            final JsonNode element = order.get(position);
            final String id = element.isValueNode() ? byText.get(element.asString()) : null;
            if (id == null) {
                canonical.add(element.deepCopy());
            } else {
                canonical.add(id);
                roles.put("items/" + id, JSON.numberNode(position));
            }
        }
        criterion.set("order", canonical);
        for (final String id : ids) {
            roles.putIfAbsent("items/" + id, JSON.nullNode());
        }
    }

    private static Map<String, String> idByText(final OptionList list, final JsonNode payload) {
        final Map<String, String> byText = new LinkedHashMap<>();
        final List<String> texts = list.texts(payload);
        final List<String> ids = list.ids(payload);
        for (int index = 0; index < texts.size(); index++) {
            byText.putIfAbsent(texts.get(index), ids.get(index));
        }
        return byText;
    }

    /**
     * Cambia el texto de un lado del par por su id, si existe; si no, lo deja como estaba.
     *
     * @param pair el par, que se modifica
     * @param side {@code left} o {@code right}
     * @param ids  el id de cada texto de ese lado
     */
    private static void translate(final ObjectNode pair, final String side, final Map<String, String> ids) {
        final JsonNode value = pair.path(side);
        final String id = value.isValueNode() ? ids.get(value.asString()) : null;
        if (id != null) {
            pair.put(side, id);
        }
    }

    private static boolean inRange(final int index, final List<String> ids) {
        return ids != null && index >= 0 && index < ids.size();
    }

    private static boolean allInRange(final JsonNode indexes, final List<String> ids) {
        for (final JsonNode index : indexes) {
            if (!index.isIntegralNumber() || !index.canConvertToInt() || !inRange(index.asInt(), ids)) {
                return false;
            }
        }
        return true;
    }
}
