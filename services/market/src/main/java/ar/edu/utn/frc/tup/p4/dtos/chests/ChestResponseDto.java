package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Chest in the professor's management view, with its prizes and the warnings
 * that do not prevent saving it (US-12002 CA4).
 *
 * @param chestId chest identifier
 * @param courseId course cohort that owns the chest
 * @param name chest name
 * @param description chest description
 * @param coinPrice fixed price in coins
 * @param status lifecycle status
 * @param showProbabilities whether students see the odds
 * @param rarityWeights draw weights per rarity
 * @param purchaseLimit per-student limit; empty when there is none
 * @param iconShape icon shape chosen by the professor
 * @param iconVariant icon colour chosen by the professor
 * @param prizes prizes in display order; never null
 * @param warnings configuration warnings; never null
 * @param createdAt creation timestamp
 * @param updatedAt last update timestamp
 * @param version version to send back when editing
 */
@Builder
@Schema(description = "Cofre en la vista de gestión del profesor, con premios y avisos")
public record ChestResponseDto(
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

        @JsonProperty("status")
        @Schema(description = "Estado del cofre: DRAFT, PUBLISHED o DEACTIVATED", example = "DRAFT")
        ChestStatus status,

        @JsonProperty("show_probabilities")
        @Schema(description = "Si el alumno ve las probabilidades", example = "true")
        Boolean showProbabilities,

        @JsonProperty("rarity_weights")
        @Schema(description = "Pesos del sorteo por rareza")
        ChestRarityWeightsDto rarityWeights,

        @JsonProperty("purchase_limit")
        @Schema(description = "Límite de cofres por alumno; vacío si no hay límite")
        ChestPurchaseLimitDto purchaseLimit,

        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono: posición en la lista de cofres del UI kit", example = "1",
                minimum = "" + ItemIcon.DEFAULT_SHAPE, maximum = "" + ItemIcon.CHEST_MAX_SHAPE)
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono", example = ItemIcon.DEFAULT_VARIANT)
        String iconVariant,

        @JsonProperty("prizes")
        @Schema(description = "Premios en el orden en que se muestran")
        List<ChestPrizeResponseDto> prizes,

        @JsonProperty("warnings")
        @Schema(description = "Avisos que no impiden guardar el cofre")
        List<ChestWarningDto> warnings,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("created_at")
        @Schema(description = "Fecha de creación", example = "2026-10-21T10:00:00")
        LocalDateTime createdAt,

        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonProperty("updated_at")
        @Schema(description = "Fecha de la última modificación", example = "2026-10-21T11:00:00")
        LocalDateTime updatedAt,

        @JsonProperty("version")
        @Schema(description = "Versión del cofre; se devuelve al editar", example = "0")
        Long version
) {

    /**
     * Copies the lists, turning an absent list into an empty one.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public ChestResponseDto {
        prizes = prizes == null ? List.of() : List.copyOf(prizes);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
