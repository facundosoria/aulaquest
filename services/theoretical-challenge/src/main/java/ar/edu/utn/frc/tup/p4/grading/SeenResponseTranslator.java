package ar.edu.utn.frc.tup.p4.grading;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.OptionList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * CI-68 (HU52) - Lleva la respuesta que el alumno dio sobre la version que vio a la version
 * vigente de la pregunta, para corregirla con el criterio vigente.
 *
 * <p>La respuesta nombra las opciones por posicion (opcion multiple) o por texto (emparejar y
 * ordenar), y las dos cosas pueden cambiar entre versiones sin que cambie la opcion: una errata
 * corrige un texto, un recalculo reordena. Lo que no cambia es el id de la opcion (HU48, FIX-5):
 * cada referencia se traduce posicion o texto visto → id → posicion o texto vigente. La identidad
 * de opcion de HU48 es la que garantiza que la clave nueva no se aplica sobre una opcion distinta.</p>
 *
 * <p>Dos reglas, iguales en los tres tipos:</p>
 * <ul>
 *   <li><strong>Lo que era invalido sobre la version vista sigue invalido.</strong> Un indice fuera
 *       de rango o un texto que la version vista no tenia no nombra ninguna opcion, y no puede
 *       pasar a nombrar una vigente solo porque el profesor agrego opciones.</li>
 *   <li><strong>Una opcion retirada se descarta.</strong> No suma ni penaliza: se corrige lo que el
 *       alumno respondio sobre las opciones que siguen existiendo. Contarla como incorrecta
 *       aplicaria el piso por una opcion que el profesor retiro.</li>
 * </ul>
 *
 * <p>Los tipos sin opciones con id ({@link OptionList#of(ItemType)} vacio) no se traducen: si la
 * clave vigente se les puede aplicar lo decide {@link #carriesOver}.</p>
 */
public final class SeenResponseTranslator {

    /** La marca de opcion multiple de una sola respuesta, como se guarda (HU7281: solo snake_case). */
    private static final String SELECTED_INDEX = "selected_index";

    /** Las marcas de opcion multiple de varias respuestas, como se guardan. */
    private static final String SELECTED_INDEXES = "selected_indexes";

    /** La marca que nunca es una opcion: la que recibe un indice que la version vista no tenia. */
    private static final int NO_OPTION = -1;

    /**
     * Los tipos cuya respuesta es un valor que no nombra nada del payload ({@code value},
     * {@code answer}): se leen igual sobre cualquier version.
     */
    private static final Set<ItemType> SELF_CONTAINED = EnumSet.of(ItemType.TRUE_FALSE, ItemType.SHORT_ANSWER,
            ItemType.NUMERIC);

    /**
     * El unico campo del payload que no cambia como se lee una respuesta posicional: si palabra
     * perdida se completa arrastrando (HU39). El texto si cuenta: es lo que da sentido a cada hueco.
     */
    private static final String INTERACTION = "interaction";

    private SeenResponseTranslator() {
    }

    /**
     * Si una respuesta dada sobre la version vista se puede leer sobre la vigente.
     *
     * <ul>
     *   <li>Con ids de opcion (opcion multiple, emparejar, ordenar): siempre, {@link #toCurrent}
     *       la traduce.</li>
     *   <li>Con una respuesta que es un valor (verdadero/falso, respuesta corta, numerica):
     *       siempre, no nombra nada que pueda cambiar.</li>
     *   <li>El resto (palabra perdida, cloze, arrastrar y soltar, calculadas y cualquier tipo
     *       nuevo) responde por posicion o contra el sorteo de lo que vio, sin una identidad con
     *       la que traducir: solo si el payload que vio el alumno es el mismo, salvo
     *       {@code interaction}. Ante la duda se lee la respuesta sobre lo que vio.</li>
     * </ul>
     *
     * @param type           el tipo de las dos versiones
     * @param seenPayload    el payload de la version que vio el alumno
     * @param currentPayload el payload de la version vigente
     * @return {@code true} si la clave vigente se puede aplicar a esa respuesta
     */
    public static boolean carriesOver(final ItemType type, final JsonNode seenPayload, final JsonNode currentPayload) {
        return !OptionList.of(type).isEmpty() || SELF_CONTAINED.contains(type)
                || withoutInteraction(seenPayload).equals(withoutInteraction(currentPayload));
    }

    /**
     * Una copia del payload sin {@code interaction}, a cualquier profundidad: cloze guarda el
     * payload de cada hueco anidado en {@code blanks[i].payload}.
     *
     * @param payload el payload, puede no ser un objeto
     * @return la copia sin ese campo; el payload original no se modifica
     */
    private static JsonNode withoutInteraction(final JsonNode payload) {
        if (payload == null || !payload.isContainer()) {
            return payload;
        }
        final JsonNode copy = payload.deepCopy();
        stripInteraction(copy);
        return copy;
    }

    /**
     * Saca {@code interaction} de un nodo y de todos sus hijos.
     *
     * @param node la copia, que se modifica
     */
    private static void stripInteraction(final JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove(INTERACTION);
        }
        node.forEach(SeenResponseTranslator::stripInteraction);
    }

    /**
     * La respuesta dada sobre la version vista, expresada sobre la version vigente.
     *
     * @param type           el tipo de las dos versiones (el llamador garantiza que es el mismo)
     * @param seenPayload    el payload de la version que vio el alumno
     * @param currentPayload el payload de la version vigente
     * @param response       la respuesta del alumno; no se modifica
     * @return una copia traducida, o la misma respuesta si el tipo no tiene opciones con id
     */
    public static JsonNode toCurrent(final ItemType type, final JsonNode seenPayload, final JsonNode currentPayload,
                                     final JsonNode response) {
        final List<OptionList> lists = OptionList.of(type);
        if (lists.isEmpty() || response == null || !response.isObject()) {
            return response;
        }
        final ObjectNode copy = (ObjectNode) response.deepCopy();
        switch (type) {
            case MULTIPLE_CHOICE -> {
                final Translation options = new Translation(lists.get(0), seenPayload, currentPayload);
                selectedIndex(copy, options);
                selectedIndexes(copy, options);
            }
            case MATCHING -> pairs(copy, new Translation(lists.get(0), seenPayload, currentPayload),
                    new Translation(lists.get(1), seenPayload, currentPayload));
            case ORDERING -> order(copy, new Translation(lists.get(0), seenPayload, currentPayload));
            default -> {
                // OptionList solo define listas para los tres tipos de arriba.
            }
        }
        return copy;
    }

    /**
     * Opcion multiple, una sola marca: si la opcion ya no existe, el campo se saca.
     *
     * @param response la copia de la respuesta, que se modifica
     * @param options  la traduccion de las opciones
     */
    private static void selectedIndex(final ObjectNode response, final Translation options) {
        final String field = SELECTED_INDEX;
        final JsonNode selected = response.get(field);
        if (selected == null || !isIndex(selected)) {
            return;
        }
        if (!options.knowsIndex(selected)) {
            response.put(field, NO_OPTION);
            return;
        }
        final Optional<Integer> current = options.currentIndexOf(selected.asInt());
        if (current.isPresent()) {
            response.put(field, current.get());
        } else {
            response.remove(field);
        }
    }

    /**
     * Opcion multiple, varias marcas: cada una se traduce y las que ya no existen se descartan.
     *
     * @param response la copia de la respuesta, que se modifica
     * @param options  la traduccion de las opciones
     */
    private static void selectedIndexes(final ObjectNode response, final Translation options) {
        final String field = SELECTED_INDEXES;
        final JsonNode selected = response.get(field);
        if (selected == null || !selected.isArray()) {
            return;
        }
        final ArrayNode translated = response.putArray(field);
        for (final JsonNode index : selected) {
            if (!isIndex(index)) {
                translated.add(index);
            } else if (!options.knowsIndex(index)) {
                translated.add(NO_OPTION);
            } else {
                options.currentIndexOf(index.asInt()).ifPresent(translated::add);
            }
        }
    }

    /**
     * Emparejar: los dos lados de cada par pasan al texto vigente.
     *
     * <p>Antes se deja el primer par de cada {@code left}, con los dos lados de texto, como ya
     * hace {@code MatchingCorrector}: si no, descartar un par invalido dejaria contar a un segundo
     * par del mismo {@code left} que el corrector nunca miraba. Despues, un par con un lado
     * desconocido o retirado se descarta: antes tampoco acertaba.</p>
     *
     * @param response la copia de la respuesta, que se modifica
     * @param left     la traduccion de la columna izquierda
     * @param right    la traduccion de la columna derecha
     */
    private static void pairs(final ObjectNode response, final Translation left, final Translation right) {
        final JsonNode pairs = response.get("pairs");
        if (pairs == null || !pairs.isArray()) {
            return;
        }
        final Set<String> seenLeft = new HashSet<>();
        final ArrayNode translated = response.putArray("pairs");
        for (final JsonNode pair : pairs) {
            final JsonNode leftText = pair.path("left");
            final JsonNode rightText = pair.path("right");
            if (!leftText.isString() || !rightText.isString() || !seenLeft.add(leftText.asString())) {
                continue;
            }
            final Optional<String> currentLeft = left.currentTextOf(leftText);
            final Optional<String> currentRight = right.currentTextOf(rightText);
            if (currentLeft.isPresent() && currentRight.isPresent()) {
                final ObjectNode copy = ((ObjectNode) pair).deepCopy();
                copy.put("left", currentLeft.get());
                copy.put("right", currentRight.get());
                translated.add(copy);
            }
        }
    }

    /**
     * Ordenar: cada elemento pasa al texto vigente y uno retirado se descarta, asi se compara el
     * orden de los que siguen. Si algun elemento no es un texto de la version vista, la secuencia
     * queda vacia: antes no coincidia con la clave y tampoco puede coincidir con la vigente.
     *
     * @param response la copia de la respuesta, que se modifica
     * @param items    la traduccion de los elementos
     */
    private static void order(final ObjectNode response, final Translation items) {
        final JsonNode order = response.get("order");
        if (order == null || !order.isArray()) {
            return;
        }
        final List<String> current = new ArrayList<>();
        for (final JsonNode element : order) {
            if (!items.knowsText(element)) {
                response.putArray("order");
                return;
            }
            items.currentTextOf(element).ifPresent(current::add);
        }
        final ArrayNode translated = response.putArray("order");
        current.forEach(translated::add);
    }

    /**
     * Si el nodo es un indice, sin importar si esta en rango.
     *
     * @param node el nodo marcado por el alumno
     * @return {@code true} si es un entero representable como {@code int}
     */
    private static boolean isIndex(final JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt();
    }

    /**
     * Una lista con identidad vista en dos versiones: posicion y texto de cada id en cada una.
     */
    private static final class Translation {

        /** Los ids de la version vista, en el orden en que los vio el alumno. */
        private final List<String> seenIds;

        /** El id de cada texto de la version vista; ante textos repetidos, el primero. */
        private final Map<String, String> seenIdByText = new HashMap<>();

        /** La posicion de cada id en la version vigente. */
        private final Map<String, Integer> currentIndexById = new HashMap<>();

        /** El texto de cada id en la version vigente. */
        private final Map<String, String> currentTextById = new HashMap<>();

        /**
         * Indexa la lista en las dos versiones.
         *
         * @param list           la lista con identidad
         * @param seenPayload    el payload visto
         * @param currentPayload el payload vigente
         */
        Translation(final OptionList list, final JsonNode seenPayload, final JsonNode currentPayload) {
            seenIds = list.ids(seenPayload);
            final List<String> seenTexts = list.texts(seenPayload);
            for (int index = 0; index < seenIds.size(); index++) {
                seenIdByText.putIfAbsent(seenTexts.get(index), seenIds.get(index));
            }
            final List<String> currentIds = list.ids(currentPayload);
            final List<String> currentTexts = list.texts(currentPayload);
            for (int index = 0; index < currentIds.size(); index++) {
                currentIndexById.putIfAbsent(currentIds.get(index), index);
                currentTextById.putIfAbsent(currentIds.get(index), currentTexts.get(index));
            }
        }

        /**
         * Si el nodo es una posicion valida de la version vista.
         *
         * @param index el nodo marcado por el alumno
         * @return {@code true} si es un entero dentro de la lista vista
         */
        boolean knowsIndex(final JsonNode index) {
            return isIndex(index) && index.asInt() >= 0 && index.asInt() < seenIds.size();
        }

        /**
         * Si el nodo es el texto de una opcion de la version vista.
         *
         * @param text el nodo de la respuesta
         * @return {@code true} si es un texto que la version vista tenia
         */
        boolean knowsText(final JsonNode text) {
            return text.isString() && seenIdByText.containsKey(text.asString());
        }

        /**
         * La posicion vigente de la opcion que estaba en {@code seenIndex}.
         *
         * @param seenIndex una posicion valida de la version vista
         * @return la posicion vigente, o vacio si la opcion ya no existe
         */
        Optional<Integer> currentIndexOf(final int seenIndex) {
            return Optional.ofNullable(currentIndexById.get(seenIds.get(seenIndex)));
        }

        /**
         * El texto vigente de la opcion que en la version vista tenia ese texto.
         *
         * @param seenText el nodo de la respuesta
         * @return el texto vigente, o vacio si no es un texto de la version vista o la opcion ya no existe
         */
        Optional<String> currentTextOf(final JsonNode seenText) {
            if (!knowsText(seenText)) {
                return Optional.empty();
            }
            return Optional.ofNullable(currentTextById.get(seenIdByText.get(seenText.asString())));
        }
    }
}
