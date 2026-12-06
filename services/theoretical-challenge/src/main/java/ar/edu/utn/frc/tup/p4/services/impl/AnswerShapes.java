package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.Where;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.function.Predicate;

import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.BLANKS;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.TEXT_EXPECTED;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.ifPresent;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.integer;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.integers;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.keys;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.object;
import static ar.edu.utn.frc.tup.p4.services.impl.ShapeChecks.texts;

/**
 * H-06 - La forma que tiene que tener la respuesta de cada tipo de pregunta, declarada en un solo lugar.
 *
 * <p>Se valida la respuesta ya normalizada (snake_case, sin choques de claves) contra la version que vio el
 * alumno. Es permisiva con lo parcial que manda el front: una respuesta sin todos los huecos, un {@code -1} o
 * {@code null} para el hueco sin elegir de una palabra perdida, una cadena vacia. Es estricta con las claves
 * que el tipo no usa y con los valores de otro tipo, que el corrector ignoraria en silencio y dejaria la
 * respuesta en blanco. Los tipos sin regla aca (arrastrar y soltar) no se rechazan.</p>
 */
final class AnswerShapes {

    /** La clave del valor de verdadero/falso, numerica y calculada. */
    private static final String VALUE = "value";

    /** La clave del texto de respuesta corta y abierta, y del subtipo de hueco de texto. */
    private static final String ANSWER = "answer";

    /** La clave del orden de una pregunta de ordenar. */
    private static final String ORDER = "order";

    /** La clave de los pares de un emparejamiento. */
    private static final String PAIRS = "pairs";

    /** La clave izquierda de un par. */
    private static final String LEFT = "left";

    /** La clave derecha de un par. */
    private static final String RIGHT = "right";

    /** La opcion elegida de opcion multiple de una sola opcion. */
    private static final String SELECTED_INDEX = "selected_index";

    /** Las opciones elegidas de opcion multiple de varias, o los huecos de palabra perdida. */
    private static final String SELECTED_INDEXES = "selected_indexes";

    /** Las claves que lleva una respuesta de opcion multiple, de una o de varias opciones. */
    private static final Set<String> MULTIPLE_CHOICE_KEYS = Set.of(SELECTED_INDEX, SELECTED_INDEXES);

    /** El valor de un hueco sin elegir en palabra perdida, que el front manda como -1. */
    private static final int NOT_CHOSEN = -1;

    private AnswerShapes() {
    }

    /**
     * Valida la forma de una respuesta. Un valor nulo o JSON {@code null} no se valida: significa que no contesto,
     * como hasta ahora. Un objeto vacio tampoco se rechaza.
     *
     * @param itemVersionId la version que contesta, para el mensaje
     * @param type          el tipo de la version
     * @param criterion     la clave de la version; solo la lee CLOZE, para el subtipo de cada hueco
     * @param response      la respuesta ya normalizada
     * @throws org.springframework.web.server.ResponseStatusException 400 si la respuesta no tiene la forma de su tipo
     */
    static void require(final Long itemVersionId, final ItemType type, final JsonNode criterion, final JsonNode response) {
        if (response == null || response.isNull()) {
            return;
        }
        check(new Where(itemVersionId, ""), type, criterion, response);
    }

    /**
     * La forma de la respuesta de un tipo: la tabla de reglas, una entrada por tipo.
     *
     * @param at       donde esta la respuesta, para el mensaje
     * @param type     el tipo que se valida
     * @param criterion la clave de la version, solo para CLOZE
     * @param response la respuesta ya normalizada, no nula
     * @throws org.springframework.web.server.ResponseStatusException 400 si no tiene la forma del tipo
     */
    static void check(final Where at, final ItemType type, final JsonNode criterion, final JsonNode response) {
        switch (type) {
            case MULTIPLE_CHOICE -> multipleChoice(at, type, response);
            case CALCULATED_MULTIPLE_CHOICE -> singleIndex(at, type, response);
            case TRUE_FALSE -> typedValue(at, type, response, JsonNode::isBoolean, "verdadero o falso");
            case NUMERIC, CALCULATED, CALCULATED_SIMPLE -> typedValue(at, type, response, JsonNode::isNumber, "un numero");
            case SHORT_ANSWER -> text(at, type, response, ANSWER);
            case OPEN_ANSWER -> openAnswer(at, type, response);
            case ORDERING -> textList(at, type, response, ORDER);
            case MATCHING, RANDOM_MATCHING -> matching(at, type, response);
            case MISSING_WORD -> missingWord(at, type, response);
            case CLOZE -> {
                requireKeys(at, type, response, Set.of(BLANKS));
                ClozeShape.require(at, criterion, response);
            }
            default -> {
                // Arrastrar y soltar: el front no los contesta todavia, asi que no hay forma que validar.
            }
        }
    }

    /**
     * Opcion multiple: {@code selected_index} un entero y {@code selected_indexes} un arreglo de enteros, de cualquier
     * valor (un {@code -1} puede ser "deseleccionado").
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     */
    private static void multipleChoice(final Where at, final ItemType type, final JsonNode response) {
        requireKeys(at, type, response, MULTIPLE_CHOICE_KEYS);
        if (response.has(SELECTED_INDEX)) {
            integer(at, response.get(SELECTED_INDEX), SELECTED_INDEX);
        }
        if (response.has(SELECTED_INDEXES)) {
            integers(at, response.get(SELECTED_INDEXES), SELECTED_INDEXES);
        }
    }

    /**
     * Opcion multiple calculada: solo {@code selected_index}, un entero cualquiera.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     */
    private static void singleIndex(final Where at, final ItemType type, final JsonNode response) {
        requireKeys(at, type, response, Set.of(SELECTED_INDEX));
        if (response.has(SELECTED_INDEX)) {
            integer(at, response.get(SELECTED_INDEX), SELECTED_INDEX);
        }
    }

    /**
     * Un tipo cuyo unico campo es {@code value} y tiene que ser de un tipo JSON concreto.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     * @param valid    la condicion del valor
     * @param expected como se describe el valor, para el mensaje
     */
    private static void typedValue(final Where at, final ItemType type, final JsonNode response,
                                   final Predicate<JsonNode> valid, final String expected) {
        requireKeys(at, type, response, Set.of(VALUE));
        ifPresent(at, response, VALUE, valid, expected);
    }

    /**
     * Un tipo cuyo unico campo es un texto.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     * @param field    el campo de texto
     */
    private static void text(final Where at, final ItemType type, final JsonNode response, final String field) {
        requireKeys(at, type, response, Set.of(field));
        ifPresent(at, response, field, JsonNode::isString, TEXT_EXPECTED);
    }

    /**
     * Respuesta abierta: el texto suelto historico se acepta; si es un objeto, su {@code answer} es texto.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     */
    private static void openAnswer(final Where at, final ItemType type, final JsonNode response) {
        if (!response.isString()) {
            text(at, type, response, ANSWER);
        }
    }

    /**
     * Un tipo cuyo unico campo es un arreglo de textos.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     * @param field    el campo del arreglo
     */
    private static void textList(final Where at, final ItemType type, final JsonNode response, final String field) {
        requireKeys(at, type, response, Set.of(field));
        if (response.has(field)) {
            texts(at, response.get(field), field);
        }
    }

    /**
     * Emparejamiento: {@code pairs} es un arreglo de pares con {@code left} y {@code right} como textos.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     */
    private static void matching(final Where at, final ItemType type, final JsonNode response) {
        requireKeys(at, type, response, Set.of(PAIRS));
        if (response.has(PAIRS)) {
            pairsOf(at, response.get(PAIRS));
        }
    }

    /**
     * Cada par del emparejamiento: solo {@code left} y {@code right}, los dos textos.
     *
     * @param at    donde esta la respuesta
     * @param array el arreglo de pares
     */
    private static void pairsOf(final Where at, final JsonNode array) {
        if (!array.isArray()) {
            throw at.fail("pairs tiene que ser un arreglo de pares");
        }
        for (final JsonNode pair : array) {
            pair(at, pair);
        }
    }

    /**
     * Un par del emparejamiento.
     *
     * @param at   donde esta la respuesta
     * @param pair el par
     */
    private static void pair(final Where at, final JsonNode pair) {
        if (!pair.isObject()) {
            throw at.fail("cada par de pairs tiene que ser un objeto");
        }
        keys(at, pair, Set.of(LEFT, RIGHT), "un par de pairs");
        ifPresent(at, pair, LEFT, JsonNode::isString, TEXT_EXPECTED);
        ifPresent(at, pair, RIGHT, JsonNode::isString, TEXT_EXPECTED);
        if (!pair.has(LEFT) || !pair.has(RIGHT)) {
            throw at.fail("cada par de pairs tiene que traer left y right");
        }
    }

    /**
     * Palabra perdida: {@code selected_indexes} un arreglo con un valor por hueco; -1 o {@code null} es hueco sin elegir.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     */
    private static void missingWord(final Where at, final ItemType type, final JsonNode response) {
        requireKeys(at, type, response, Set.of(SELECTED_INDEXES));
        if (response.has(SELECTED_INDEXES)) {
            integers(at, response.get(SELECTED_INDEXES), SELECTED_INDEXES, NOT_CHOSEN, true);
        }
    }

    /**
     * Las claves del tipo, y que la respuesta sea un objeto.
     *
     * @param at       donde esta la respuesta
     * @param type     el tipo
     * @param response la respuesta
     * @param allowed  las claves que el tipo usa
     */
    private static void requireKeys(final Where at, final ItemType type, final JsonNode response, final Set<String> allowed) {
        object(at, response);
        keys(at, response, allowed, at.subject(type));
    }
}
