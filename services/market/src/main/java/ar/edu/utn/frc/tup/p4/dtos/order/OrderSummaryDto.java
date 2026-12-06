package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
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
 * DTO representing one entry of the student's purchase history. Internal saga
 * correlation tokens ({@code holdId}, {@code stockReservationId},
 * {@code idempotencyKey}) are deliberately absent: US-140 requires that no
 * internal technical detail reaches the student. Exposes the canonical
 * {@code order_ref} UUID to correlate with Accounting movements (Issue #246).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Resumen de orden de compra del alumno")
public class OrderSummaryDto {

    /**
     * Identifier of the purchase order.
     */
    @Schema(description = "Identificador de la orden", example = "1024")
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
     * Identifier of the purchased offer.
     */
    @Schema(description = "Identificador de la oferta", example = "42")
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Discriminator for the order kind: DIRECT or CHEST (issue #437), so a
     * reader tells a chest purchase apart without inferring it from a missing
     * {@code offer_id}.
     */
    @Schema(description = "Tipo de orden: DIRECT o CHEST", example = "DIRECT")
    @JsonProperty("order_kind")
    private OrderKind orderKind;

    /**
     * Identifier of the purchased chest, present only for chest orders.
     */
    @Schema(description = "Identificador del cofre comprado, solo en órdenes de cofre", example = "10")
    @JsonProperty("chest_id")
    private Long chestId;

    /**
     * Display name of the purchased offer.
     */
    @Schema(description = "Nombre de la oferta comprada", example = "Escudo protector")
    @JsonProperty("custom_name")
    private String customName;

    /**
     * Type of the purchased offer, used by the student storefront to show
     * its item icon.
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
     * for a chest order.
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
     * Price charged, in coins.
     */
    @Schema(description = "Precio cobrado", example = "350")
    @JsonProperty("coin_price")
    private BigDecimal coinPrice;

    /**
     * Current status of the purchase saga.
     */
    @Schema(description = "Estado actual de la saga", example = "CONFIRMED")
    private OrderStatus status;

    /**
     * Moment the order was created.
     */
    @Schema(description = "Fecha de creacion", example = "2026-10-05T13:00:00Z")
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'")
    @JsonProperty("created_at")
    private LocalDateTime createdAt;

    /**
     * Failure reason, present only when the purchase failed.
     */
    @Schema(description = "Motivo de fallo si aplica", example = "Fondos insuficientes")
    @JsonProperty("failure_reason")
    private String failureReason;

    /**
     * Stable code of the failure (US-9515), next to {@link #failureReason};
     * present only when the purchase failed.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Código estable del motivo de fallo, si aplica", example = "MARKET_INSUFFICIENT_FUNDS")
    @JsonProperty("failure_code")
    private MarketErrorCode failureCode;

    /**
     * Additional settlement mark of the order.
     */
    @Schema(description = "Marca adicional de liquidacion", example = "SETTLED_UNCREDITED")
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
     * AI credits details when the order purchases AI credits (T4).
     */
    @Schema(description = "Detalle de créditos de IA si la orden es de este tipo", nullable = true)
    @JsonProperty("ai_credits")
    private OrderAiCreditsDto aiCredits;
}
