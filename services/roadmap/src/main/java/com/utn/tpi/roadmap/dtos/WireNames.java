package com.utn.tpi.roadmap.dtos;

/**
 * Nombres de wire snake_case repetidos en varios DTOs HTTP, para no repetir el
 * mismo literal en {@code @JsonProperty} (PMD {@code AvoidDuplicateLiterals}).
 */
public final class WireNames {

    /** Wire name del campo de posición, repetido en secciones y nodos. */
    public static final String SORT_ORDER = "sort_order";

    /** Wire name del inicio de la ventana, en secciones y nodos. */
    public static final String AVAILABLE_FROM = "available_from";

    /** Wire name del fin de la ventana, en secciones y nodos. */
    public static final String AVAILABLE_UNTIL = "available_until";

    /** Wire name de la unidad padre de una subsección, en el pedido y la respuesta. */
    public static final String PARENT_SECTION_ID = "parent_section_id";

    /** Wire name de la sección de Courses que espeja; null si es propia. */
    public static final String COURSE_SECTION_ID = "course_section_id";

    /** Wire name de los prerrequisitos de un nodo. */
    public static final String PREREQUISITE_NODE_IDS = "prerequisite_node_ids";

    /** Wire name de la unidad destino de un nodo. */
    public static final String SECTION_ID = "section_id";

    /** Wire name del curso-cohorte en los paths de progreso y elegibilidad. */
    public static final String COURSE_ID = "courseId";

    /** Wire name del origen de las secciones de un roadmap. */
    public static final String SECTION_SOURCE = "section_source";

    /** Clase de constantes. */
    private WireNames() {
    }
}
