package com.utn.tpi.roadmap.dtos;

/**
 * Límites de validación del editor del grafo (HU-01, T-01.1).
 * Viven acá para que las anotaciones de {@link GraphDtos} no usen
 * números mágicos.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GraphValidation {

    /** Largo mínimo del nombre visible de una sección. */
    public static final int NAME_MIN_LENGTH = 3;

    /** Largo mínimo del nombre visible de un nodo. */
    public static final int NODE_NAME_MIN_LENGTH = 2;

    /** Largo máximo del nombre visible. */
    public static final int NAME_MAX_LENGTH = 80;

    /** Clave del nombre obligatorio. */
    public static final String NAME_REQUIRED_MESSAGE = "{graph.name.required}";

    /** Clave del largo del nombre. */
    public static final String NAME_SIZE_MESSAGE = "{graph.name.size}";

    /** Clave de la posición mínima. */
    public static final String POSITION_MIN_MESSAGE = "{graph.position.min}";

    /** Largo máximo de la descripción visible. */
    public static final int DESCRIPTION_MAX_LENGTH = 2000;

    /** Clave del largo de la descripción. */
    public static final String DESCRIPTION_SIZE_MESSAGE = "{graph.description.size}";

    /** Largo máximo de la URL de material externo. */
    public static final int RESOURCE_URL_MAX_LENGTH = 2000;

    /** Clave del largo de la URL de material externo. */
    public static final String RESOURCE_URL_SIZE_MESSAGE = "{graph.resource-url.size}";

    /** Esquema exigido a la URL de material externo (vacía = borrar, T-41.2). */
    public static final String RESOURCE_URL_SCHEME_PATTERN = "^(https?://.+)?$";

    /** Clave del esquema de la URL de material externo. */
    public static final String RESOURCE_URL_SCHEME_MESSAGE = "{graph.resource-url.scheme}";

    /** Largo máximo de la clave de bioma del front. */
    public static final int BIOME_MAX_LENGTH = 32;

    /** Largo máximo de una clave de dificultad de PAR-01. */
    public static final int DIFFICULTY_MAX_LENGTH = 32;

    /** Forma de una clave de dificultad: letra inicial y luego letras, dígitos o guion bajo. */
    public static final String DIFFICULTY_PATTERN = "^[\\p{L}][\\p{L}0-9_]{0,31}$";

    /** Clave del largo o la forma de la dificultad. */
    public static final String DIFFICULTY_INVALID_MESSAGE = "{graph.difficulty.invalid}";

    /** Clase de constantes. */
    private GraphValidation() {
    }
}
