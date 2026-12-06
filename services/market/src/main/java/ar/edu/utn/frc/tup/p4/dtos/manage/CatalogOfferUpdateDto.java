package ar.edu.utn.frc.tup.p4.dtos.manage;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.CatalogOfferLimits;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import lombok.Builder;
import lombok.Data;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Edit request for an already-published catalog offer. Declares only the
 * mutable fields — {@code templateId}, {@code itemType} and every
 * configuration column stay structurally immutable by simply not being
 * declared here. Any field omitted from the request body retains its
 * current persisted value.
 */
@Data
@Builder
@AllArgsConstructor
@Schema(description = "Edit request for a published catalog offer; omitted fields are left unchanged. "
        + "The retired inputs publication_ttl_minutes and publication_expires_at are rejected with 400 "
        + "validation-error when present, even as null")
public class CatalogOfferUpdateDto {

    /**
     * New nonblank display name, at most 50 characters as received, or
     * {@code null} to leave unchanged even when the stored name exceeds that limit.
     */
    @Size(max = CatalogOfferLimits.MAX_NAME_LENGTH, message = "El nombre no puede superar los 50 caracteres.")
    @Pattern(regexp = "(?s).*[^\\p{javaWhitespace}].*", message = "El nombre no puede estar vacío.")
    @Schema(description = "New nonblank custom offer title, or omit to keep the current one",
            maxLength = CatalogOfferLimits.MAX_NAME_LENGTH)
    @JsonProperty("custom_name")
    private String customName;

    /**
     * New description, or {@code null} to leave unchanged.
     */
    @Size(max = CourseCatalogOfferEntity.DESCRIPTION_LENGTH)
    @Schema(description = "New custom offer description, or omit to keep the current one")
    @JsonProperty("custom_description")
    private String customDescription;

    /**
     * New coin price, or {@code null} to leave unchanged.
     */
    @Positive
    @Schema(description = "New coin price, or omit to keep the current one", example = "400",
            minimum = "1", maximum = "999999")
    @Max(value = CourseCatalogOfferEntity.MAX_COIN_PRICE, message = "El precio no puede superar las 999.999 monedas.")
    @JsonDeserialize(using = StrictCoinPriceDeserializer.class)
    @JsonProperty("coin_price")
    private Integer coinPrice;

    /**
     * New finite stock value, or {@code null} to leave unchanged (unless
     * {@link #unlimitedStock} is set).
     */
    @Positive
    @Schema(description = "New total stock; ignored when unlimitedStock=true", example = "20", maximum = "500")
    @Max(value = CourseCatalogOfferEntity.MAX_TOTAL_STOCK, message = "El stock total no puede superar las 500 unidades.")
    @JsonDeserialize(using = StrictStockDeserializer.class)
    @JsonProperty("total_stock")
    private Integer totalStock;

    /**
     * Explicit switch to unlimited stock. Mutually exclusive with a
     * non-null {@link #totalStock}.
     */
    @Schema(description = "Set true to switch to unlimited stock; mutually exclusive with totalStock")
    @JsonProperty("unlimited_stock")
    private Boolean unlimitedStock;

    /**
     * New publication status, or {@code null} to leave unchanged.
     */
    @Schema(description = "New active status, or omit to keep the current one")
    private Boolean active;

    /**
     * New publication duration in whole minutes; null or 0 runs until the
     * cohort ends. The presence of the key, even as null, marks an explicit
     * professor edit save, which re-snapshots the cohort cutoff (decision 17).
     */
    @PositiveOrZero(message = StrictPublicationDurationDeserializer.PublicationDurationInputException.MESSAGE)
    @Schema(description = "Publication duration in whole minutes; null or 0 means until the cohort ends. "
            + "Sending the key marks an edit save: the cohort cutoff is refreshed, and a value different "
            + "from the configured one restarts the publication. Omit it to keep the balance (quick "
            + "pause/activate). Maximum: minutes left until the cohort cutoff",
            example = "1440", minimum = "0", maximum = "2147483647")
    @JsonDeserialize(using = StrictPublicationDurationDeserializer.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_duration_minutes")
    private Integer publicationDurationMinutes;

    /**
     * Whether the {@code publication_duration_minutes} key was received.
     */
    @JsonIgnore
    @Schema(hidden = true)
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean publicationDurationSent;

    /**
     * Restores the full configured duration when true.
     */
    @Schema(description = "Set true to restart the publication with its full configured duration; "
            + "rejected for an offer without its own duration", example = "false")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("restart_publication")
    private Boolean restartPublication;

    /**
     * New icon shape, or {@code null} to leave unchanged; editable even
     * after sales. The range per stored item type is checked by the service.
     */
    @Schema(description = "New icon shape (shield 1-4; life, XP boost and coin boost 1-3), or omit "
            + "to keep the current one", example = "2", minimum = "1", maximum = "4")
    @JsonProperty("icon_shape")
    private Integer iconShape;

    /**
     * New icon colour variant, or {@code null} to leave unchanged.
     */
    @Schema(description = "New icon colour variant, or omit to keep the current one", example = "azure",
            pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
    @JsonProperty("icon_variant")
    private String iconVariant;

    /**
     * Retired input: any value, null included, is rejected.
     */
    @Null(message = CatalogOfferPublishDto.RETIRED_TTL_MESSAGE)
    @Schema(hidden = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_ttl_minutes")
    private JsonNode publicationTtlMinutes;

    /**
     * Retired input: the deadline is computed; any value, null included, is
     * rejected.
     */
    @Null(message = CatalogOfferPublishDto.RETIRED_EXPIRES_AT_MESSAGE)
    @Schema(hidden = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("publication_expires_at")
    private JsonNode publicationExpiresAt;

    /**
     * Stores the requested duration and records that its key was sent.
     *
     * @param minutes requested duration, null for until the cohort ends
     */
    @JsonProperty("publication_duration_minutes")
    public void setPublicationDurationMinutes(Integer minutes) {
        this.publicationDurationMinutes = minutes;
        this.publicationDurationSent = true;
    }

    /**
     * Tells whether the request is an explicit edit save of the duration:
     * the key was received, or a value was set programmatically.
     *
     * @return true when the duration key is present
     */
    public boolean hasPublicationDuration() {
        return publicationDurationSent || publicationDurationMinutes != null;
    }

    /**
     * Default creator for Jackson: binding through setters lets
     * {@link #setPublicationDurationMinutes} record that the key was sent,
     * which an implicit all-args creator would hide.
     */
    @JsonCreator
    public CatalogOfferUpdateDto() {
        // Only Jackson setters mark the duration key as sent.
        this.publicationDurationSent = false;
    }

    /**
     * Validates that {@link #unlimitedStock} and a finite
     * {@link #totalStock} are not both set.
     *
     * @return true when the stock selection is unambiguous
     */
    @JsonIgnore
    @AssertTrue(message = "unlimitedStock y totalStock son mutuamente excluyentes")
    @Schema(hidden = true)
    public boolean isStockSelectionValid() {
        return !(Boolean.TRUE.equals(unlimitedStock) && totalStock != null);
    }
}
