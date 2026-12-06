package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * DTO representing the detail of a single purchase order. Kept separate from
 * {@link OrderSummaryDto} so the listing and detail contracts can diverge
 * without one endpoint silently changing the other's payload. Exposes the
 * canonical {@code order_ref} UUID to correlate with Accounting ledger
 * movements (Issue #246).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OrderDetailDto {

    /**
     * Unique identifier of the purchase order.
     */
    @JsonProperty("order_id")
    private Long orderId;

    /**
     * Canonical external reference UUID of the order, matching
     * {@code source_reference_id} in Accounting (Issue #246).
     */
    @Schema(description = "Identificador canónico externo de la orden (UUID)",
            example = "598b00cf-d186-422b-b1c6-3cee1e1a41c2")
    @JsonProperty("order_ref")
    private UUID orderRef;

    /**
     * Discriminator for the order kind: DIRECT or CHEST.
     */
    @Schema(description = "Tipo de orden: DIRECT o CHEST", example = "DIRECT")
    @JsonProperty("order_kind")
    private OrderKind orderKind;

    /**
     * Identifier of the purchased chest, present only for chest orders.
     */
    @Schema(description = "Identificador del cofre comprado", example = "10")
    @JsonProperty("chest_id")
    private Long chestId;

    /**
     * Course cohort the purchase belongs to (RF-INT-04).
     */
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Identifier of the catalog offer that was purchased.
     */
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Display name of the purchased offer, omitted when the offer row is absent.
     */
    @JsonProperty("custom_name")
    private String customName;

    /**
     * Type of the purchased offer, snapshotted when the order was created.
     */
    @Schema(
            description = "Tipo del artículo comprado; puede ser nulo en órdenes históricas",
            example = "SHIELD",
            nullable = true)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonProperty("item_type")
    private ItemType itemType;

    /**
     * Icon shape copied from the offer at purchase time (DEC-046); absent
     * for a chest order, whose prize icon is in {@link #drawnPrize}.
     */
    @Schema(description = "Forma del ícono copiada de la oferta al comprar; no viene en órdenes de cofre",
            example = "1")
    @JsonProperty("icon_shape")
    private Integer iconShape;

    /**
     * Icon colour variant copied with {@link #iconShape}.
     */
    @Schema(description = "Color del ícono copiado de la oferta al comprar", example = "default",
            pattern = "^(default|azure|amethyst|amber|emerald|crimson|#[0-9a-f]{6})$")
    @JsonProperty("icon_variant")
    private String iconVariant;

    /**
     * Price actually charged, snapshotted at purchase time (RF-CFG-06).
     */
    @JsonProperty("coin_price")
    private BigDecimal coinPrice;

    /**
     * Current state of the purchase saga.
     */
    private OrderStatus status;

    /**
     * Timestamp when the purchase was started.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'")
    @JsonProperty("created_at")
    private LocalDateTime createdAt;

    /**
     * Timestamp of the last state change of the purchase.
     */
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'")
    @JsonProperty("updated_at")
    private LocalDateTime updatedAt;

    /**
     * Student-facing explanation, present only when the purchase did not succeed.
     */
    @JsonProperty("failure_reason")
    private String failureReason;

    /**
     * Cancellation reason, present only when the purchase was cancelled (US-9733).
     */
    @JsonProperty("cancellation_reason")
    private OrderCancellationReason cancellationReason;

    /**
     * Stable code of the failure (US-9515), next to {@link #failureReason};
     * present only when the purchase failed.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonProperty("failure_code")
    private MarketErrorCode failureCode;

    /**
     * Settlement follow-up mark (US-6268 T04): {@code SETTLED_UNCREDITED} when
     * the order was charged but Accounting did not credit its lives, so a
     * client can tell it apart from a normal {@code CONFIRMED} purchase.
     * Absent otherwise. The SSE frame reports the same case as
     * {@code status: "SETTLED_UNCREDITED"}.
     */
    @JsonProperty("settlement_mark")
    private OrderSettlementMark settlementMark;
    /** Administrative review cause, omitted for unmarked orders. */
    @JsonProperty("review_reason")
    private OrderReviewReason reviewReason;
    /**
     * {@code true} when Accounting failed to revoke the item (US-7697 T05),
     * even if {@code review_reason} carries another cause. Omitted otherwise.
     */
    @JsonProperty("revoke_failed")
    private Boolean revokeFailed;

    /**
     * Random prize drawn and awarded for chest purchase orders, shown only
     * once the order is {@code CONFIRMED} (US-12004 T04).
     */
    @Schema(description = "Premio sorteado si es una orden de cofre; nulo hasta que la orden está CONFIRMED y "
            + "en las órdenes directas", nullable = true)
    @JsonProperty("drawn_prize")
    private OrderChestRewardDto drawnPrize;

    /**
     * AI credits details when the order purchases AI credits (T4).
     */
    @Schema(description = "Detalle de créditos de IA si la orden es de este tipo", nullable = true)
    @JsonProperty("ai_credits")
    private OrderAiCreditsDto aiCredits;
}
