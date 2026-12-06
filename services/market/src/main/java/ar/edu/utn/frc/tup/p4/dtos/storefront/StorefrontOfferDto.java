package ar.edu.utn.frc.tup.p4.dtos.storefront;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * DTO representing an active item offer displayed in the
 * student course storefront.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Active catalog offer details for student storefront")
public class StorefrontOfferDto {

    /**
     * Unique identifier of the offer.
     */
    @Schema(description = "Offer identifier", example = "1")
    private Long id;

    /**
     * Course cohort identifier.
     */
    @Schema(description = "Course cohort identifier", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Base template identifier.
     */
    @Schema(description = "Predefined base template ID", example = "tpl-shield-base")
    @JsonProperty("template_id")
    private String templateId;

    /**
     * Item category or family.
     */
    @Schema(description = "Item category", example = "SHIELD")
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Title / name of the item.
     */
    @Schema(description = "Custom offer title", example = "Escudo Rúnico de Laboratorio")
    private String name;

    /**
     * Item description.
     */
    @Schema(description = "Custom offer description")
    private String description;

    /**
     * Price in course coins.
     */
    @Schema(description = "Coin price", example = "350")
    @JsonProperty("coin_price")
    private Integer coinPrice;

    /**
     * Total stock defined for the course (null if unlimited).
     */
    @Schema(description = "Total configured stock or null if unlimited", example = "10")
    @JsonProperty("total_stock")
    private Integer totalStock;

    /**
     * Remaining available stock (null if unlimited).
     */
    @Schema(description = "Currently available stock or null if unlimited", example = "8")
    @JsonProperty("available_stock")
    private Integer availableStock;

    /**
     * Indicates whether this item has a limited stock pool.
     */
    @Schema(description = "Indicates if offer is subject to stock limitation", example = "true")
    @JsonProperty("limited_stock")
    private Boolean limitedStock;

    /**
     * Publication status in course market (true for active).
     */
    private Boolean active;

    /**
     * Textual status representation ('ACTIVE' or 'INACTIVE').
     */
    private String status;

    /**
     * Fixed icon identifier per item type.
     *
     * @deprecated kept unchanged for existing readers; the icon chosen by
     *     the professor is {@link #iconShape} plus {@link #iconVariant}
     *     (DEC-046).
     */
    @Deprecated
    @Schema(description = "Deprecated: fixed icon identifier per item type. Use icon_shape and "
            + "icon_variant", example = "shield-rune", deprecated = true)
    private String icon;

    /**
     * Icon shape chosen by the professor (DEC-046).
     */
    @Schema(description = "Icon shape: shield 1-4; life, XP boost and coin boost 1-3", example = "1")
    @JsonProperty("icon_shape")
    private Integer iconShape;

    /**
     * Icon colour variant chosen by the professor, a UI kit id (DEC-046).
     */
    @Schema(description = "Icon colour variant", example = "default",
            pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
    @JsonProperty("icon_variant")
    private String iconVariant;

    /**
     * Display label for category badge.
     */
    @Schema(description = "Display label for category badge", example = "Escudo")
    @JsonProperty("badge_label")
    private String badgeLabel;

    /**
     * Canonical skin identifier (ROBOT_SKIN only).
     */
    @Schema(description = "Robot skin identifier, only for ROBOT_SKIN offers (null otherwise)",
            example = "ROBOT_SKIN_RED", nullable = true)
    @JsonProperty("robot_skin_id")
    private String robotSkinId;

    /**
     * AI credits granted per package (AI_CREDITS).
     */
    @Schema(description = "AI credits quantity granted", example = "50")
    @JsonProperty("credits_quantity")
    private Integer creditsQuantity;

    /**
     * AI credit packages available from LLM capacity pool (AI_CREDITS).
     */
    @Schema(description = "Packages available in LLM capacity pool", example = "20")
    @JsonProperty("packages_available")
    private Integer packagesAvailable;

    /**
     * Whether a life pack grants more lives than the course maximum (LIFE).
     */
    @Schema(description = "LIFE offers only: true when the pack grants more lives than the course maximum (PAR-12), "
            + "so it can never be bought; false when it fits; null for other item types or when the maximum "
            + "cannot be read", example = "false", nullable = true)
    @JsonProperty("exceeds_life_cap")
    private Boolean exceedsLifeCap;

    /**
     * Specific mechanical configuration and effect details.
     */
    @Schema(description = "Specific item effect configuration")
    private OfferConfigurationDto configuration;

    /**
     * Effective publication deadline (Task #9331): the earliest of the own
     * deadline and the stored and current cohort cutoffs while active.
     */
    @Schema(description = "Effective publication deadline: the earliest of the offer's own deadline and the stored "
            + "and current cohort cutoffs while the offer is active; null means no automatic expiry",
            example = "2026-10-01T12:00:00")
    @JsonProperty("publication_expires_at")
    private LocalDateTime publicationExpiresAt;

    /**
     * Last update timestamp.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @Schema(description = "Last update timestamp")
    @JsonProperty("updated_at")
    private LocalDateTime updatedAt;
}
