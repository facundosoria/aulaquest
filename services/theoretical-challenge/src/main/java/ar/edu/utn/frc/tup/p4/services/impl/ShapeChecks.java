package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.function.Predicate;

/**
 * H-06 - Las comprobaciones de forma que usa {@link AnswerShapes} para declarar la forma de cada tipo: claves
 * permitidas, valores de cada tipo y el mensaje de rechazo con la version y, en un Cloze, el hueco.
 */
final class ShapeChecks {

    /** Como se nombra un campo de texto en los mensajes de rechazo. */
    static final String TEXT_EXPECTED = "un texto";

    /** La clave de la lista de huecos de un Cloze, en la respuesta, el payload y la clave. */
    static final String BLANKS = "blanks";

    private ShapeChecks() {
    }

    /**
     * Si el nodo es un entero que entra en {@code int}.
     *
     * @param node el valor a mirar
     * @return {@code true} si es un entero
     */
    static boolean isInt(final JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt();
    }

    /**
     * La respuesta tiene que ser un objeto JSON.
     *
     * @param at       donde esta la respuesta, para el mensaje
     * @param response la respuesta ya normalizada
     * @throws ResponseStatusException 400 si no es un objeto
     */
    static void object(final Where at, final JsonNode response) {
        if (!response.isObject()) {
            throw at.fail("la respuesta tiene que ser un objeto");
        }
    }

    /**
     * Ninguna clave del objeto puede quedar fuera de las permitidas.
     *
     * @param at       donde esta la respuesta, para el mensaje
     * @param node     el objeto a mirar
     * @param allowed  las claves que el tipo usa
     * @param subject  como se nombra lo que se valida, para el mensaje
     * @throws ResponseStatusException 400 con la primera clave que no existe
     */
    static void keys(final Where at, final JsonNode node, final Set<String> allowed, final String subject) {
        for (final var entry : node.properties()) {
            if (!allowed.contains(entry.getKey())) {
                throw at.fail("la clave " + entry.getKey() + " no existe en " + subject);
            }
        }
    }

    /**
     * Si el campo esta, tiene que cumplir el predicado.
     *
     * @param at       donde esta la respuesta, para el mensaje
     * @param node     el objeto que contiene el campo
     * @param field    el nombre del campo
     * @param valid    la condicion que tiene que cumplir
     * @param expected como se describe lo esperado, para el mensaje
     * @throws ResponseStatusException 400 si el campo esta y no cumple
     */
    static void ifPresent(final Where at, final JsonNode node, final String field, final Predicate<JsonNode> valid,
                          final String expected) {
        if (node.has(field) && !valid.test(node.get(field))) {
            throw at.fail(field + " tiene que ser " + expected);
        }
    }

    /**
     * Un entero cualquiera, sin minimo: en opcion multiple un {@code -1} puede ser "deseleccionado".
     *
     * @param at    donde esta la respuesta, para el mensaje
     * @param node  el valor
     * @param field el nombre del campo
     * @throws ResponseStatusException 400 si no es entero
     */
    static void integer(final Where at, final JsonNode node, final String field) {
        if (!isInt(node)) {
            throw at.fail(field + " tiene que ser un entero");
        }
    }

    /**
     * Un arreglo de enteros cualesquiera, sin minimo y sin {@code null}.
     *
     * @param at    donde esta la respuesta, para el mensaje
     * @param array el valor
     * @param field el nombre del campo
     * @throws ResponseStatusException 400 si no es un arreglo de enteros
     */
    static void integers(final Where at, final JsonNode array, final String field) {
        intArray(at, array, field, false);
    }

    /**
     * Un arreglo de enteros que no puede tener valores por debajo de {@code min}. Con {@code nullAllowed} un
     * {@code null} cuenta como hueco sin elegir.
     *
     * @param at          donde esta la respuesta, para el mensaje
     * @param array       el valor
     * @param field       el nombre del campo
     * @param min         el minimo permitido para cada valor
     * @param nullAllowed si un {@code null} se acepta como valor
     * @throws ResponseStatusException 400 si no es un arreglo de enteros o si un valor es menor que el minimo
     */
    static void integers(final Where at, final JsonNode array, final String field, final int min,
                         final boolean nullAllowed) {
        intArray(at, array, field, nullAllowed);
        for (final JsonNode value : array) {
            if (!value.isNull() && value.asInt() < min) {
                throw at.fail(field + " no puede ser menor que " + min);
            }
        }
    }

    /**
     * Que el valor sea un arreglo y cada elemento un entero (o {@code null}, si se acepta).
     *
     * @param at          donde esta la respuesta, para el mensaje
     * @param array       el valor
     * @param field       el nombre del campo
     * @param nullAllowed si un {@code null} se acepta como valor
     * @throws ResponseStatusException 400 si no es un arreglo de enteros
     */
    private static void intArray(final Where at, final JsonNode array, final String field, final boolean nullAllowed) {
        if (!array.isArray()) {
            throw at.fail(field + " tiene que ser un arreglo de enteros");
        }
        for (final JsonNode value : array) {
            if (!isInt(value) && !(nullAllowed && value.isNull())) {
                throw at.fail(field + " tiene que ser un arreglo de enteros");
            }
        }
    }

    /**
     * Un arreglo en el que cada valor es un texto.
     *
     * @param at    donde esta la respuesta, para el mensaje
     * @param array el valor
     * @param field el nombre del campo
     * @throws ResponseStatusException 400 si no es un arreglo de textos
     */
    static void texts(final Where at, final JsonNode array, final String field) {
        if (!array.isArray()) {
            throw at.fail(field + " tiene que ser un arreglo de textos");
        }
        for (final JsonNode value : array) {
            if (!value.isString()) {
                throw at.fail(field + " tiene que ser un arreglo de textos");
            }
        }
    }

    /**
     * Donde esta la respuesta que se valida: la version, y el prefijo del hueco si es un hueco de CLOZE.
     *
     * @param itemVersionId la version que contesta
     * @param prefix        "" para la pregunta, "hueco N: " para un hueco
     */
    record Where(Long itemVersionId, String prefix) {

        /**
         * El mensaje de rechazo, con el prefijo del campo y la version al final.
         *
         * @param detail lo que falla, en castellano
         * @return la excepcion 400
         */
        ResponseStatusException fail(final String detail) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "answers: " + prefix + detail + " (version " + itemVersionId + ")");
        }

        /**
         * Como se nombra el tipo en los mensajes de clave desconocida.
         *
         * @param type el tipo que se valida
         * @return la descripcion del tipo
         */
        String subject(final ItemType type) {
            return prefix.isEmpty() ? "una pregunta " + type : "un hueco " + type;
        }

        /**
         * El lugar de un hueco de Cloze, para validar su respuesta.
         *
         * @param position el indice del hueco dentro de la version
         * @return el lugar con el prefijo del hueco
         */
        Where blank(final int position) {
            return new Where(itemVersionId, "hueco " + position + ": ");
        }
    }
}
