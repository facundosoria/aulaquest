package ar.edu.utn.frc.tup.p4.dtos.chests;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.dtos.common.StrictLongDeserializer;
import ar.edu.utn.frc.tup.p4.dtos.manage.StrictCoinPriceDeserializer;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.validation.RejectUnknownProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Request to create a chest or replace it entirely (US-12002, DEC-031, DEC-032).
 *
 * <p>Only structural checks live here; cross-field and business rules belong
 * to Task #12007. The name and price limits are those of the store offers
 * (DEC-026, DEC-028), since a chest is an offer of the store. Integers are
 * exact, unknown properties are rejected and the prize list is capped by
 * {@link ChestLimits}, as technical anti-abuse limits. An edit that omits the
 * icon keeps the stored one, the only field not replaced.</p>
 *
 * @param name name shown to students (up to 50 characters)
 * @param description optional description (up to 500 characters)
 * @param coinPrice fixed price in coins (1 to 999 999)
 * @param showProbabilities whether students see the odds; true when omitted
 * @param rarityWeights draw weights; 60 / 25 / 12 / 3 when omitted
 * @param purchaseLimit optional per-student limit; empty means no limit
 * @param iconShape icon shape, up to {@link ItemIcon#CHEST_MAX_SHAPE}
 * @param iconVariant icon colour, a {@link ItemIcon#VARIANTS} id or a tint
 * @param prizes complete prize list, in display order (up to 100)
 * @param version version read before editing; empty when creating
 */
@Builder
@RejectUnknownProperties
@Schema(description = "Solicitud para crear un cofre o reemplazarlo completo al editarlo")
public record ChestRequestDto(
        @NotBlank
        @Size(max = CatalogOfferLimits.MAX_NAME_LENGTH, message = "El nombre no puede superar los 50 caracteres.")
        @JsonProperty("name")
        @Schema(description = "Nombre del cofre", example = "Cofre de bronce",
                maxLength = CatalogOfferLimits.MAX_NAME_LENGTH)
        String name,

        @Size(max = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
        @JsonProperty("description")
        @Schema(description = "Descripción del cofre", example = "Premios para el parcial",
                maxLength = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
        String description,

        @NotNull
        @Positive
        @Max(value = CourseCatalogOfferEntity.MAX_COIN_PRICE, message = "El precio no puede superar las 999.999 monedas.")
        @JsonDeserialize(using = StrictCoinPriceDeserializer.class)
        @JsonProperty("coin_price")
        @Schema(description = "Precio fijo del cofre en monedas", example = "100", minimum = "1", maximum = "999999")
        Integer coinPrice,

        @JsonProperty("show_probabilities")
        @Schema(description = "Si el alumno ve las probabilidades antes de comprar", example = "true",
                defaultValue = "true")
        Boolean showProbabilities,

        @Valid
        @JsonProperty("rarity_weights")
        @Schema(description = "Pesos del sorteo por rareza; si se omiten valen 60 / 25 / 12 / 3")
        ChestRarityWeightsDto rarityWeights,

        @Valid
        @JsonProperty("purchase_limit")
        @Schema(description = "Límite de cofres por alumno; si se omite no hay límite")
        ChestPurchaseLimitDto purchaseLimit,

        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @JsonProperty("icon_shape")
        @Schema(description = "Forma del ícono: posición en la lista de cofres del UI kit (chest, chest-cheap, "
                + "chest-iron, chest-emerald, chest-coins, chest-hearts). Si se omite vale "
                + ItemIcon.DEFAULT_SHAPE + " al crear y se conserva al editar", example = "1",
                minimum = "" + ItemIcon.DEFAULT_SHAPE, maximum = "" + ItemIcon.CHEST_MAX_SHAPE)
        Integer iconShape,

        @JsonProperty("icon_variant")
        @Schema(description = "Color del ícono: una variante del UI kit o un tono libre #rrggbb en minúsculas. "
                + "Si se omite vale " + ItemIcon.DEFAULT_VARIANT + " al crear y se conserva al editar",
                example = ItemIcon.DEFAULT_VARIANT,
                pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
        String iconVariant,

        @NotNull
        @Size(max = ChestLimits.MAX_PRIZES)
        @JsonProperty("prizes")
        @Schema(description = "Lista completa de premios, en el orden en que se muestran (hasta 100)")
        List<@NotNull @Valid ChestPrizeRequestDto> prizes,

        @PositiveOrZero
        @JsonDeserialize(using = StrictLongDeserializer.class)
        @JsonProperty("version")
        @Schema(description = "Versión leída antes de editar; se omite al crear", example = "0")
        Long version
) {

    /**
     * Applies the defaults and copies the prize list, keeping {@code null}
     * elements so validation can report them.
     */
    public ChestRequestDto {
        if (showProbabilities == null) {
            showProbabilities = Boolean.TRUE;
        }
        if (rarityWeights == null) {
            rarityWeights = ChestRarityWeightsDto.defaults();
        }
        if (prizes != null) {
            prizes = Collections.unmodifiableList(new ArrayList<>(prizes));
        }
    }
}
