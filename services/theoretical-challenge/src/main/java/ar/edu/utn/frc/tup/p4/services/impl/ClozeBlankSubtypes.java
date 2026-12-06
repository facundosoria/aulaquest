package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReadableContent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * HU40 y HU74: el subtipo de cada hueco de un CLOZE, para la vista del alumno.
 *
 * <p>El front elige el control de cada hueco por su subtipo (opciones, verdadero o falso, texto
 * o numero), y ese subtipo vive solo en la clave. Copiarlo no revela la respuesta: el nombre del
 * tipo dice que control usar, no cual es la opcion correcta ni el valor esperado.</p>
 */
final class ClozeBlankSubtypes {

    private ClozeBlankSubtypes() {
    }

    /**
     * Copia {@code type} de la clave de cada hueco a {@code payload.blanks[i].type}, solo para
     * un CLOZE. Solo el nombre del tipo: ni los puntos ni la clave del hueco llegan al alumno.
     *
     * <p>Trabaja sobre la copia sin criterio que arma el lector, asi que la base y la vista del
     * profesor no cambian.</p>
     *
     * @param question la pregunta, con su clave
     * @param payload la copia del payload sin criterio, que se modifica
     * @return el mismo payload, con el subtipo de cada hueco si la pregunta es un CLOZE
     */
    static JsonNode withSubtypes(final ReadableContent.Question question, final JsonNode payload) {
        if (!ItemType.CLOZE.name().equals(question.type()) || !(payload instanceof ObjectNode)) {
            return payload;
        }
        final JsonNode blanks = payload.path("blanks");
        final JsonNode keyBlanks = question.criterion() == null ? null : question.criterion().path("blanks");
        if (!blanks.isArray() || keyBlanks == null || !keyBlanks.isArray()) {
            return payload;
        }
        for (int i = 0; i < blanks.size() && i < keyBlanks.size(); i++) {
            final JsonNode blank = blanks.get(i);
            final JsonNode subtype = keyBlanks.get(i).path("type");
            if (blank instanceof ObjectNode object && subtype.isTextual()) {
                object.put("type", subtype.asText());
            }
        }
        return payload;
    }
}
