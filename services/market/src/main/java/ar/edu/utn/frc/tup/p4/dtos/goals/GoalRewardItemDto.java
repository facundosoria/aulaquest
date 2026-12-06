package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Builder;

/**
 * Reward item specification or snapshot for a collective goal (D27, D28).
 *
 * <p>Either {@code sourceOfferId} is specified to copy an existing course
 * offer, or template fields and {@code configuration} are provided.</p>
 *
 * @param sourceOfferId optional identifier of an existing offer to copy
 * @param templateId optional base template identifier for a new item
 * @param itemType category of reward item (SHIELD or PER_EXAM BOOST)
 * @param customName display title for the reward item
 * @param customDescription detailed description of reward item mechanics
 * @param configuration mechanical parameters of the reward item
 * @param iconShape icon shape (DEC-046): picked for a template item,
 *     ignored in a request with an offer
 * @param iconVariant icon colour variant: picked for a template item,
 *     ignored in a request with an offer
 */
@Builder
@Schema(description = "Especificación o copia del ítem de recompensa para la meta colectiva")
public record GoalRewardItemDto(
        @Positive
        @JsonProperty("source_offer_id")
        @Schema(description = "Identificador de la oferta de catálogo origen", example = "10")
        Long sourceOfferId,

        @Size(max = GoalEntity.TEMPLATE_ID_LENGTH)
        @JsonProperty("template_id")
        @Schema(description = "Identificador de la plantilla base", example = "tpl-shield-base")
        String templateId,

        @JsonProperty("item_type")
        @Schema(description = "Tipo de ítem (solo SHIELD o BOOST)", example = "SHIELD")
        ItemType itemType,

        @Size(max = GoalEntity.TITLE_LENGTH)
        @JsonProperty("custom_name")
        @Schema(description = "Nombre personalizado del ítem", example = "Escudo Rúnico de Examen")
        String customName,

        @Size(max = GoalEntity.DESCRIPTION_LENGTH)
        @JsonProperty("custom_description")
        @Schema(description = "Descripción detallada del ítem", example = "Protege contra un aplazo en evaluaciones")
        String customDescription,

        @Valid
        @JsonProperty("configuration")
        @Schema(description = "Configuración mecánica específica del efecto del ítem")
        OfferConfigurationRequestDto configuration,

        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono del ítem. En el pedido solo se usa con una plantilla (si falta, se "
                + "calcula de la configuración); con una oferta se copia la de la oferta. En la respuesta es la "
                + "guardada", example = "1")
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono del ítem. En el pedido solo se usa con una plantilla (si falta, "
                + "default); con una oferta se copia el de la oferta, que puede ser un #rrggbb. En la respuesta "
                + "es el guardado", example = "default",
                pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
        String iconVariant
) {

    /**
     * Ensures the reward uses exactly one complete source representation.
     *
     * @return true when either an offer id alone or all template fields are set
     */
    @JsonIgnore
    @AssertTrue(message = "Debe indicarse source_offer_id o todos los campos de plantilla, pero no ambos")
    @Schema(hidden = true)
    public boolean isSpecificationValid() {
        boolean hasSourceOffer = sourceOfferId != null;
        boolean hasAnyTemplateField = templateId != null || itemType != null || customName != null
                || customDescription != null || configuration != null;
        boolean hasCompleteTemplate = templateId != null && itemType != null && customName != null
                && customDescription != null && configuration != null;

        return hasSourceOffer ? !hasAnyTemplateField : hasCompleteTemplate;
    }
}
