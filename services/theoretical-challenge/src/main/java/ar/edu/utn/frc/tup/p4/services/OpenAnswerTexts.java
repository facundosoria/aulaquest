package ar.edu.utn.frc.tup.p4.services;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.util.HashMap;
import java.util.Map;

/**
 * Como se leen los textos de una respuesta abierta guardados como JSON: la respuesta del alumno en el
 * snapshot de la entrega y la consigna y la rubrica de la pregunta.
 *
 * <p>La usan la cola del profesor (HU36) y el pedido de sugerencia al Tema 07 (HU91), para que los dos
 * lean exactamente lo mismo que contesto el alumno.</p>
 */
public final class OpenAnswerTexts {

    private OpenAnswerTexts() {
    }

    /**
     * Las respuestas de una entrega por version vista. El borrador guarda {@code [{item_version_id, response}]},
     * igual que lo lee {@code GradingService}.
     *
     * @param mapper      el mapper de la aplicacion
     * @param answersJson el snapshot de la entrega
     * @return la respuesta de cada version; vacio si el snapshot no es una lista
     */
    public static Map<Long, JsonNode> responsesByVersion(final JsonMapper mapper, final String answersJson) {
        final Map<Long, JsonNode> responses = new HashMap<>();
        final JsonNode answers = read(mapper, answersJson);
        if (!answers.isArray()) {
            return responses;
        }
        for (final JsonNode answer : answers) {
            final JsonNode version = answer.path("item_version_id");
            if (version.canConvertToLong()) {
                responses.putIfAbsent(version.asLong(), answer.path("response"));
            }
        }
        return responses;
    }

    /**
     * El texto que escribio el alumno. El front guarda la respuesta abierta como {@code {answer: texto}}, la
     * misma forma que lee {@code ShortAnswerCorrector}. Un texto suelto se acepta igual; cualquier otra forma
     * se devuelve tal cual para no perder lo que escribio.
     *
     * @param response la respuesta guardada, o {@code null}
     * @return el texto, o {@code null} si no contesto
     */
    public static String answerText(final JsonNode response) {
        if (response != null && response.isObject() && response.path("answer").isString()) {
            return response.path("answer").stringValue();
        }
        return text(response);
    }

    /**
     * Un texto de la pregunta, como la consigna o la rubrica. Si trajeron otra cosa se devuelve tal cual.
     *
     * @param node el valor guardado
     * @return el texto, o {@code null} si no hay nada
     */
    public static String text(final JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return node.isString() ? node.stringValue() : node.toString();
    }

    /**
     * La consigna de una respuesta abierta. Es opcional: si el payload no la trae, o la trae en blanco, se usa el
     * enunciado, que es lo que el alumno siempre ve. Es el unico lugar que decide ese respaldo.
     *
     * @param payload   el payload de la pregunta, ya leido
     * @param statement el enunciado de la pregunta
     * @return la consigna, o el enunciado si no hay consigna
     */
    public static String instructionsOrStatement(final JsonNode payload, final String statement) {
        final String instructions = text(payload.path("instructions"));
        return instructions == null || instructions.isBlank() ? statement : instructions;
    }

    /**
     * Lee un JSON guardado como texto, sin fallar por uno roto.
     *
     * @param mapper el mapper de la aplicacion
     * @param json   el texto
     * @return el arbol, o un nodo ausente si es {@code null} o no se puede leer
     */
    public static JsonNode read(final JsonMapper mapper, final String json) {
        if (json == null) {
            return MissingNode.getInstance();
        }
        try {
            return mapper.readTree(json);
        } catch (JacksonException ex) {
            return MissingNode.getInstance();
        }
    }
}
