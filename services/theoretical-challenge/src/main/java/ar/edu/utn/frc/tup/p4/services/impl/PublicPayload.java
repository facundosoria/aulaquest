package ar.edu.utn.frc.tup.p4.services.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * INT-05 / CI-53: la proyeccion del payload a los campos publicos de cada tipo de pregunta.
 *
 * <p>Se arma un objeto nuevo con la lista de campos permitidos del tipo, en vez de borrar los conocidos: una clave
 * de correccion copiada en el payload por error (por ejemplo {@code correct_value} en verdadero/falso) nunca llega
 * al alumno. Los objetos anidados (huecos, zonas, variables) se proyectan igual.</p>
 */
final class PublicPayload {

    /** Tipo con opciones y seleccion simple o multiple; tambien la forma de un hueco de MISSING_WORD. */
    static final String MULTIPLE_CHOICE = "MULTIPLE_CHOICE";

    /** Campo de los huecos de CLOZE, cada uno con su propio payload. */
    private static final String BLANKS = "blanks";

    /** Campo del payload de cada hueco de CLOZE. */
    private static final String PAYLOAD = "payload";

    private PublicPayload() {
    }

    /**
     * Solo los campos publicos del tipo; una clave adicional nunca se copia.
     *
     * @param type      tipo de pregunta
     * @param payload   datos guardados sin modificar
     * @param criterion clave usada solo para identificar subtipos de CLOZE
     * @return objeto nuevo con los datos visibles
     */
    static ObjectNode project(final String type, final JsonNode payload, final JsonNode criterion) {
        final ObjectNode visible = JsonNodeFactory.instance.objectNode();
        if (payload == null || !payload.isObject()) {
            return visible;
        }
        for (final String field : fieldsOf(type)) {
            final JsonNode value = payload.path(field);
            if (value.isArray()) {
                final ArrayNode array = visible.putArray(field);
                for (int index = 0; index < value.size(); index++) {
                    addElement(array, field, value.get(index), blankKey(criterion, field, index));
                }
            } else if (value.isValueNode()) {
                visible.set(field, value.deepCopy());
            }
        }
        return visible;
    }

    /**
     * Los campos que el alumno puede ver de cada tipo.
     *
     * @param type el tipo de pregunta
     * @return los nombres permitidos; ninguno para un tipo sin campos publicos, como verdadero/falso
     */
    private static List<String> fieldsOf(final String type) {
        return switch (type) {
            case MULTIPLE_CHOICE -> List.of("options");
            case "ORDERING" -> List.of("items");
            case "MATCHING", "RANDOM_MATCHING" -> List.of("left", "right");
            case "SHORT_ANSWER" -> List.of("letter", "mode");
            case "OPEN_ANSWER" -> List.of("instructions");
            case "MISSING_WORD" -> List.of("text", "interaction", "gaps");
            case "CLOZE" -> List.of("text", BLANKS);
            case "DRAG_AND_DROP_MARKERS" -> List.of("markers", "zones");
            case "DRAG_AND_DROP_IMAGE" -> List.of("image_url", "markers", "zones");
            case "CALCULATED", "CALCULATED_SIMPLE", "CALCULATED_MULTIPLE_CHOICE" -> List.of("variables");
            default -> List.of();
        };
    }

    /**
     * La clave del hueco de CLOZE en esa posicion, para proyectar su payload segun su subtipo.
     *
     * @param criterion la clave de la pregunta, o {@code null}
     * @param field     el campo que se recorre
     * @param index     la posicion del elemento
     * @return la clave del hueco, o {@code null} si el campo no es de huecos o no hay clave
     */
    private static JsonNode blankKey(final JsonNode criterion, final String field, final int index) {
        return BLANKS.equals(field) && criterion != null ? criterion.path(BLANKS).path(index) : null;
    }

    /**
     * Agrega la version publica de un elemento de una lista.
     *
     * @param array    la lista visible
     * @param field    el campo al que pertenece
     * @param element  el elemento guardado
     * @param blankKey la clave del hueco si es de CLOZE, o {@code null}
     */
    private static void addElement(final ArrayNode array, final String field, final JsonNode element,
                                   final JsonNode blankKey) {
        switch (field) {
            case BLANKS -> {
                final String subtype = blankKey == null ? "" : blankKey.path("type").asText("");
                array.addObject().set(PAYLOAD, project(subtype, element.path(PAYLOAD),
                        blankKey == null ? null : blankKey.path("criterion")));
            }
            case "gaps" -> array.add(project(MULTIPLE_CHOICE, element, null));
            case "zones" -> array.add(publicObject(element, List.of("id", "shape", "x", "y"), true));
            case "variables" -> array.add(publicObject(element, List.of("name", "min", "max", "type"), false));
            default -> {
                if (element.isTextual()) {
                    array.add(element.deepCopy());
                }
            }
        }
    }

    /**
     * Copia campos escalares y, solo para geometria, los puntos publicos del poligono.
     *
     * @param source   objeto original
     * @param fields   nombres escalares permitidos
     * @param geometry si admite el arreglo de puntos
     * @return objeto independiente sin propiedades adicionales
     */
    private static ObjectNode publicObject(final JsonNode source, final List<String> fields, final boolean geometry) {
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        for (final String field : fields) {
            if (source.path(field).isValueNode()) {
                result.set(field, source.path(field).deepCopy());
            }
        }
        if (geometry && source.path("points").isArray()) {
            final ArrayNode points = result.putArray("points");
            source.path("points").forEach(point -> points.add(publicObject(point, List.of("x", "y"), false)));
        }
        return result;
    }
}
