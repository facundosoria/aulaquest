package ar.edu.utn.frc.tup.p4.dtos.manage;

import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Data transfer object representing a catalog offer
 * in the professor management view.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Full catalog offer details for course instructor management")
public class CourseCatalogManageDto {

    /**
     * Unique offer identifier.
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
     * Category / type of the catalog item.
     */
    @Schema(description = "Item category", example = "SHIELD")
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Customized commercial name given by instructor.
     */
    @Schema(description = "Custom offer title", example = "Escudo Runico de Laboratorio")
    private String name;

    /**
     * Customized commercial description.
     */
    @Schema(description = "Custom offer description", example = "Escudo que te protege del próximo aplazo")
    private String description;

    /**
     * Price in course coins.
     */
    @Schema(description = "Coin price", example = "350")
    @JsonProperty("coin_price")
    private Integer coinPrice;

    /**
     * Initial total stock (null if unlimited).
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
     * Units already sold for this offer, used by the instructor as the
     * stock-edit floor.
     */
    @Schema(description = "Units already sold; the floor for editing totalStock", example = "3")
    @JsonProperty("units_sold")
    private Integer unitsSold;

    /**
     * True if offer has limited stock.
     */
    @Schema(description = "Indicates if offer is subject to stock limitation", example = "true")
    @JsonProperty("limited_stock")
    private boolean limitedStock;

    /**
     * Publication status in course market (active or deactivated).
     */
    @Schema(description = "Active publication status", example = "true")
    private boolean active;

    /**
     * Textual status representation ('ACTIVE' or 'INACTIVE').
     */
    @Schema(description = "Textual status representation", example = "ACTIVE")
    private String status;

    /**
     * Effective deadline of an active offer: the earliest of its own
     * deadline and the cohort cutoff; null while paused or unlimited.
     */
    @Schema(description = "Effective publication deadline of an active offer: the earliest of its own "
            + "duration deadline and the cohort cutoff; null while paused or when nothing limits it",
            example = "2026-10-01T12:00:00")
    @JsonProperty("publication_expires_at")
    private LocalDateTime publicationExpiresAt;

    /**
     * Configured publication duration in whole minutes, or null when the
     * offer runs until the cohort ends (or is a legacy fixed-date offer).
     */
    @Schema(description = "Configured publication duration in whole minutes; null means until the cohort "
            + "ends", example = "1440")
    @JsonProperty("publication_duration_minutes")
    private Integer publicationDurationMinutes;

    /**
     * Own remaining balance in whole minutes rounded down: frozen while
     * paused, running while active; null without own duration.
     */
    @Schema(description = "Remaining own publication time in whole minutes (rounded down): frozen while "
            + "paused, running while active, 0 once expired; null without own duration", example = "720")
    @JsonProperty("publication_remaining_minutes")
    private Long publicationRemainingMinutes;

    /**
     * Instant the publication expired for good, or null while alive.
     */
    @Schema(description = "Instant the publication expired for good (own duration or cohort end); an "
            + "expired offer cannot be reactivated or restarted. Null while alive",
            example = "2026-10-01T12:00:00")
    @JsonProperty("publication_expired_at")
    private LocalDateTime publicationExpiredAt;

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
     * Specific effect configuration parameters.
     */
    @Schema(description = "Specific item effect configuration")
    private OfferConfigurationDto configuration;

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
     * Timestamp when the offer was last modified.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @Schema(description = "Last update timestamp", example = "2026-10-05T13:00:00")
    @JsonProperty("updated_at")
    private LocalDateTime updatedAt;
}
