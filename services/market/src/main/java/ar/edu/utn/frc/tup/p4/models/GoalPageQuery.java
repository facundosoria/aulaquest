package ar.edu.utn.frc.tup.p4.models;

import io.swagger.v3.oas.annotations.Parameter;

/**
 * Pagination parameters for a goal list.
 *
 * @param page zero-based page index, defaults to zero
 * @param size requested page size, defaults to twenty
 */
public record GoalPageQuery(
        @Parameter(description = "Índice de página, base cero", example = "0") Integer page,
        @Parameter(description = "Cantidad de metas por página (máximo 100)", example = "20") Integer size) {

    /** Page index used when the query parameter is absent. */
    private static final int DEFAULT_PAGE = 0;
    /** Page size used when the query parameter is absent. */
    private static final int DEFAULT_SIZE = 20;

    /** Supplies the established endpoint defaults when a query parameter is absent. */
    @SuppressWarnings("PMD.UnusedAssignment")
    public GoalPageQuery {
        page = page == null ? DEFAULT_PAGE : page;
        size = size == null ? DEFAULT_SIZE : size;
    }
}
