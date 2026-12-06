package ar.edu.utn.frc.tup.p4.dtos.templates;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Data transfer object representing a base template professors can
 * curate a course offer from.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Base template available to curate a course offer, with its configurable parameters")
public class BaseTemplateDto {

    /**
     * Business key of the template.
     */
    @Schema(description = "Base template identifier", example = "tpl-boost-xp")
    @JsonProperty("template_id")
    private String templateId;

    /**
     * Item category the template produces.
     */
    @Schema(description = "Item category", example = "BOOST_XP")
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Default display name.
     */
    @Schema(description = "Default template name", example = "Elixir de Sabiduría (XP)")
    private String name;

    /**
     * Plain-language description of what the item does.
     */
    @Schema(description = "Plain-language description of the item effect")
    private String description;

    /**
     * Icon identifier.
     */
    @Schema(description = "Icon identifier", example = "potion-violet")
    private String icon;

    /**
     * Suggested price in course coins.
     */
    @Schema(description = "Suggested coin price", example = "400")
    @JsonProperty("default_coin_price")
    private Integer defaultCoinPrice;

    /**
     * Parameters the professor configures, with their accepted values.
     */
    @Schema(description = "Configurable parameters and their accepted values")
    private List<TemplateParameterDto> parameters;

    /**
     * Typical configuration built from the template defaults. Its effect
     * summary is not filled for templates: the description above already
     * explains the effect in plain language.
     */
    @Schema(description = "Typical configuration built from the template defaults; effectSummary is not filled")
    @JsonProperty("default_configuration")
    private OfferConfigurationDto defaultConfiguration;
}
