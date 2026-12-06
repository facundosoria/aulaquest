package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * Published chest of a course as the student sees it, for the listing and the
 * detail (US-12003). It leaves out what only the professor needs: weights,
 * prize values, warnings and version.
 *
 * @param chestId chest identifier
 * @param courseId course cohort that owns the chest
 * @param name chest name
 * @param description chest description
 * @param coinPrice fixed price in coins
 * @param showProbabilities whether the prizes carry their probability
 * @param purchaseLimit per-student limit and quota; empty without limit
 * @param iconShape icon shape chosen by the professor
 * @param iconVariant icon colour chosen by the professor
 * @param prizes prizes that can be drawn, in display order; a prize of a
 *               rarity with weight 0 is left out; never null
 */
@Builder
@Schema(description = "Cofre publicado del curso, tal como lo ve el alumno")
public record ChestStudentViewDto(
        @JsonProperty("chest_id")
        @Schema(description = "Identificador del cofre", example = "5")
        Long chestId,

        @JsonProperty("course_id")
        @Schema(description = "Curso al que pertenece el cofre", example = "COURSE_PROG4_2026")
        String courseId,

        @JsonProperty("name")
        @Schema(description = "Nombre del cofre", example = "Cofre de bronce")
        String name,

        @JsonProperty("description")
        @Schema(description = "Descripción del cofre")
        String description,

        @JsonProperty("coin_price")
        @Schema(description = "Precio fijo en monedas", example = "100")
        Integer coinPrice,

        @JsonProperty("show_probabilities")
        @Schema(description = "Si los premios traen su probabilidad", example = "true")
        Boolean showProbabilities,

        @JsonProperty("purchase_limit")
        @Schema(description = "Límite de cofres por alumno con lo que le queda; vacío si no hay límite")
        ChestStudentLimitDto purchaseLimit,

        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono: posición en la lista de cofres del UI kit", example = "1",
                minimum = "" + ItemIcon.DEFAULT_SHAPE, maximum = "" + ItemIcon.CHEST_MAX_SHAPE)
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono", example = ItemIcon.DEFAULT_VARIANT)
        String iconVariant,

        @JsonProperty("prizes")
        @Schema(description = "Premios que pueden salir, en el orden en que se muestran. Un premio de una rareza "
                + "con peso 0 no se incluye, así que puede haber menos premios que en la vista del profesor")
        List<ChestStudentPrizeDto> prizes
) {

    /**
     * Copies the prize list, turning an absent list into an empty one.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestStudentViewDto {
        prizes = prizes == null ? List.of() : List.copyOf(prizes);
    }
}
