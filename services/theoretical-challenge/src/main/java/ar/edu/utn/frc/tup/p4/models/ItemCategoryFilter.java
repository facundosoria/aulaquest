package ar.edu.utn.frc.tup.p4.models;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU110/HU111 - Los filtros del banco que llegan en la query de {@code GET /items}: por categoria (HU110)
 * y por curso (HU111). Van juntos en un objeto para que el listado no reciba cada filtro como un parametro
 * suelto.
 *
 * <p>Sin categoria ni "sin categoria" el listado trae todas las preguntas, como antes de HU110; los dos
 * juntos se contradicen y se rechazan con 400. Sin {@code cohortId} no se filtra por curso.</p>
 *
 * @param categoryId    solo las preguntas de esa categoria del profesor, o null
 * @param uncategorized {@code true} para solo las preguntas sin ninguna categoria
 * @param cohortId      HU111: solo las preguntas de ese curso, ya validado como del profesor, o null para todos
 */
public record ItemCategoryFilter(
        @Schema(description = "HU110: solo las preguntas de esta categoria del profesor. Una categoria ajena o "
                + "inexistente da 404. No se combina con uncategorized.", example = "1")
        Long categoryId,
        @Schema(description = "HU110: true para solo las preguntas sin ninguna categoria (\"Sin categoria\")")
        Boolean uncategorized,
        @Schema(description = "HU111: solo las preguntas de este curso")
        UUID cohortId) {

    /** Sin ningun filtro. */
    public static final ItemCategoryFilter NONE = new ItemCategoryFilter(null, null, null);

    /**
     * Si se pidieron solo las preguntas sin categoria.
     *
     * @return {@code true} con {@code uncategorized=true}
     */
    public boolean onlyUncategorized() {
        return Boolean.TRUE.equals(uncategorized);
    }
}
