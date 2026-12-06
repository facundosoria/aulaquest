package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Lectura defensiva de arrays de texto dentro de un {@code payload} o
 * {@code criterion} (HU12).
 *
 * <p>Compartida por los {@code PayloadValidator} de opcion multiple, emparejar
 * y ordenar, los tres tipos cuyo payload es una lista de elementos: sin esto,
 * los tres repetirian el mismo recorrido y el mismo chequeo de nulidad, y
 * {@code mvn pmd:cpd} lo marcaria como codigo duplicado.</p>
 */
final class JsonArrays {

    private JsonArrays() {
    }

    /**
     * El texto de cada elemento de un array, o vacio si el nodo no es un array.
     *
     * @param node el nodo a leer, nunca {@code null} (usar {@link JsonNode#path(String)})
     * @return el texto de cada elemento, en el mismo orden
     */
    static List<String> textValuesOf(final JsonNode node) {
        if (!node.isArray()) {
            return List.of();
        }
        final List<String> values = new ArrayList<>();
        for (final JsonNode element : node) {
            values.add(element.asText(""));
        }
        return values;
    }

    /**
     * Si el nodo es un array cuyos elementos son todos strings (TIP-03).
     *
     * <p>Sirve para dar un error claro cuando un profesor manda, por ejemplo,
     * {@code left: [{id, text}]}: sin esto cada objeto se leeria como texto vacio
     * y el mensaje de error no explicaria el problema real.</p>
     *
     * @param node el nodo a revisar, nunca {@code null} (usar {@link JsonNode#path(String)})
     * @return true si es un array de strings
     */
    static boolean isTextArray(final JsonNode node) {
        if (!node.isArray()) {
            return false;
        }
        for (final JsonNode element : node) {
            if (!element.isString()) {
                return false;
            }
        }
        return true;
    }
}
