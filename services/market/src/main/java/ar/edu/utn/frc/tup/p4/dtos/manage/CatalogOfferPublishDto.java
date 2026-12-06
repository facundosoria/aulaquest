package ar.edu.utn.frc.tup.p4.dtos.manage;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.validation.ValidOfferConfiguration;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Publish request for a new course catalog offer. {@code courseId} is never
 * taken from the body: it comes from the
 * {@code POST .../courses/{courseId}/catalog/manage} path variable.
 *
 * Per-item-type configuration completeness is enforced by
 * {@link ValidOfferConfiguration}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ValidOfferConfiguration
@Schema(description = "Publish request for a new course catalog offer. The retired inputs "
        + "publication_ttl_minutes and publication_expires_at are rejected with 400 validation-error "
        + "when present, even as null")
public class CatalogOfferPublishDto {

    /**
     * Rejection of the retired relative lifetime input (Task #9331).
     */
    public static final String RETIRED_TTL_MESSAGE =
            "El campo publication_ttl_minutes ya no se admite; indique publication_duration_minutes.";

    /**
     * Rejection of the retired absolute expiry input (Task #9331).
     */
    public static final String RETIRED_EXPIRES_AT_MESSAGE =
            "El campo publication_expires_at ya no se admite; la fecha de vencimiento se calcula "
                    + "a partir de publication_duration_minutes.";

    /**
     * Base template identifier used to curate this offer.
     */
    @NotBlank
    @Size(max = CourseCatalogOfferEntity.TEMPLATE_ID_LENGTH)
    @Schema(description = "Predefined base template ID", example = "tpl-shield-base")
    @JsonProperty("template_id")
    private String templateId;

    /**
     * Item category or family; drives which configuration fields are required.
     */
    @NotNull
    @Schema(description = "Item category", example = "SHIELD")
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Custom display name given by the professor, at most 50 characters as received.
     */
    @NotBlank
    @Size(max = CatalogOfferLimits.MAX_NAME_LENGTH, message = "El nombre no puede superar los 50 caracteres.")
    @Schema(description = "Custom offer title", example = "Escudo Rúnico de Laboratorio",
            maxLength = CatalogOfferLimits.MAX_NAME_LENGTH)
    @JsonProperty("custom_name")
    private String customName;

    /**
     * Custom description detailing mechanics or context.
     */
    @Size(max = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
    @Schema(description = "Custom offer description")
    @JsonProperty("custom_description")
    private String customDescription;

    /**
     * Price in course coins.
     */
    @NotNull
    @Positive
    @Schema(description = "Coin price", example = "350", minimum = "1", maximum = "999999")
    @Max(value = CourseCatalogOfferEntity.MAX_COIN_PRICE, message = "El precio no puede superar las 999.999 monedas.")
    @JsonDeserialize(using = StrictCoinPriceDeserializer.class)
    @JsonProperty("coin_price")
    private Integer coinPrice;

    /**
     * Total stock pool for the cohort. Absent/null means unlimited availability.
     */
    @Positive
    @Schema(description = "Total configured stock; omit for unlimited", example = "10", maximum = "500")
    @Max(value = CourseCatalogOfferEntity.MAX_TOTAL_STOCK, message = "El stock total no puede superar las 500 unidades.")
    @JsonDeserialize(using = StrictStockDeserializer.class)
    @JsonProperty("total_stock")
    private Integer totalStock;

    /**
     * Whether the offer starts published; omitted keeps the historical
     * default (active). An inactive offer consumes no publication time.
     */
    @Schema(description = "Start the offer published (true, default) or paused (false); a paused offer "
            + "consumes no publication time", example = "true")
    private Boolean active;

    /**
     * Publication duration in whole minutes, counted only while active; null,
     * omitted or 0 runs until the cohort ends. The maximum is the time left
     * until the cohort cutoff, checked by the service.
     */
    @PositiveOrZero(message = StrictPublicationDurationDeserializer.PublicationDurationInputException.MESSAGE)
    @Schema(description = "Publication duration in whole minutes, counted only while active; null, omitted "
            + "or 0 means until the cohort ends. Maximum: minutes left until the cohort cutoff "
            + "(00:00 America/Argentina/Buenos_Aires of the day after the cohort end_date)",
            example = "1440", minimum = "0", maximum = "2147483647")
    @JsonDeserialize(using = StrictPublicationDurationDeserializer.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_duration_minutes")
    private Integer publicationDurationMinutes;

    /**
     * Icon shape chosen by the professor; omitted stores 1. The range per
     * item type is checked by the service (DEC-046).
     */
    @Schema(description = "Icon shape: shield 1-4; life, XP boost and coin boost 1-3. Omit for 1",
            example = "1", minimum = "1", maximum = "4")
    @JsonProperty("icon_shape")
    private Integer iconShape;

    /**
     * Icon colour variant, one of the UI kit ids; omitted stores
     * {@code default}. Checked by the service (DEC-046).
     */
    @Schema(description = "Icon colour variant. Omit for default", example = "default",
            pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
    @JsonProperty("icon_variant")
    private String iconVariant;

    /**
     * Retired input: any value, null included, is rejected.
     */
    @Null(message = RETIRED_TTL_MESSAGE)
    @Schema(hidden = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_ttl_minutes")
    private JsonNode publicationTtlMinutes;

    /**
     * Retired input: the deadline is computed; any value, null included, is
     * rejected.
     */
    @Null(message = RETIRED_EXPIRES_AT_MESSAGE)
    @Schema(hidden = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_expires_at")
    private JsonNode publicationExpiresAt;

    /**
     * Type-specific effect configuration parameters.
     */
    @NotNull
    @Valid
    @Schema(description = "Specific item effect configuration")
    private OfferConfigurationRequestDto configuration;
}
