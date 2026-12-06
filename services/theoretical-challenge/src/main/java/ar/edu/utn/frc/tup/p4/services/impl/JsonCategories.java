package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileReader.CategoryPath;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Las categorias de una pregunta del respaldo JSON: {@code categories}, una lista de {@code {category, subcategory}}.
 * JSON es el respaldo completo, asi que trae todas las de la pregunta y no solo la primera.
 */
final class JsonCategories {

    /** El campo con las categorias de la pregunta. */
    static final String FIELD = "categories";

    private JsonCategories() {
    }

    /**
     * Las categorias de una pregunta.
     *
     * @param item la pregunta del archivo
     * @return las categorias, en el orden del archivo; vacio si no trae o si estan mal formadas
     */
    static List<CategoryPath> of(final JsonNode item) {
        if (!wellFormed(item)) {
            // La fila ya se rechaza por categories: leerlas convertiria un 5 en "5" y sumaria otro error.
            return List.of();
        }
        final List<CategoryPath> paths = new ArrayList<>();
        for (final JsonNode path : item.path(FIELD)) {
            paths.add(CategoryPath.of(path.path(ItemRowMapper.CATEGORY).asText(""),
                    path.path(ItemRowMapper.SUBCATEGORY).asText("")));
        }
        return paths;
    }

    /**
     * Si las categorias, cuando vienen, son un arreglo de objetos con {@code category} y {@code subcategory} de texto.
     * Un numero no se toma como nombre: seria una coercion silenciosa.
     *
     * @param item la pregunta del archivo
     * @return {@code true} si estan ausentes o bien formadas
     */
    static boolean wellFormed(final JsonNode item) {
        final JsonNode categories = item.path(FIELD);
        if (categories.isMissingNode() || categories.isNull()) {
            return true;
        }
        if (!categories.isArray()) {
            return false;
        }
        for (final JsonNode path : categories) {
            if (!path.isObject() || !textOrAbsent(path.path(ItemRowMapper.CATEGORY))
                    || !textOrAbsent(path.path(ItemRowMapper.SUBCATEGORY))) {
                return false;
            }
        }
        return true;
    }

    private static boolean textOrAbsent(final JsonNode node) {
        return node.isString() || node.isMissingNode() || node.isNull();
    }
}
