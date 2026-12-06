package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * SSE frame DTO for the {@code order-status} progress stream (HD8, US-138
 * T03 Slice 2). Stream-only: MUST NOT be merged into or reused as the POST
 * {@code 202} response payload ({@link PurchaseOrderResponseDto}), which
 * stays byte-identical (D4).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Evento SSE con el estado actual de la orden")
public class OrderStatusEventDto {

    /**
     * Unique identifier for the streamed order.
     */
    @Schema(description = "Identificador único de la orden", example = "42")
    @JsonProperty("order_id")
    private String orderId;

    /**
     * Current wire-response status label of the order.
     */
    @Schema(description = "Estado actual de la orden", example = "PROCESSING")
    private String status;

    /**
     * Discriminator for the order kind: DIRECT or CHEST.
     */
    @Schema(description = "Tipo de orden: DIRECT o CHEST", example = "DIRECT")
    @JsonProperty("order_kind")
    private OrderKind orderKind;

    /**
     * Identifier of the purchased chest, present only for chest orders.
     */
    @Schema(description = "Identificador numérico del cofre", example = "10")
    @JsonProperty("chest_id")
    private Long chestId;

    /**
     * Course cohort identifier.
     */
    @Schema(description = "Identificador del curso-cohorte", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Catalog offer identifier.
     */
    @Schema(description = "Identificador numérico de la oferta", example = "1")
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Timestamp when the order was initiated.
     */
    @Schema(description = "Fecha y hora de creación de la orden")
    @JsonProperty("created_at")
    private LocalDateTime createdAt;

    /**
     * Typed rejection or cancellation reason (HD8, US-9733). Present when the
     * order's status is {@code REJECTED_INSUFFICIENT_FUNDS}, {@code REJECTED},
     * or {@code CANCELLED} with cause {@code CANCELLED_BY_STUDENT}; omitted
     * from the JSON payload for other statuses.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Razón de rechazo o cancelación tipada, presente si fue rechazada o cancelada por el alumno",
            example = "CANCELLED_BY_STUDENT")
    private String reason;

    /**
     * Student-facing message (HD8, D6). Present only when the order's
     * status is {@code REJECTED_INSUFFICIENT_FUNDS} or {@code EXPIRED};
     * omitted from the JSON payload for every other status.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Mensaje informativo para el alumno, presente solo si la orden fue rechazada o expiró",
            example = "No tenés monedas suficientes para esta compra.")
    private String message;

    /**
     * Stable outcome code (US-9515), present in every terminal frame that
     * ended without delivering the item; {@link #reason} and
     * {@link #message} keep their values.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Código estable del resultado, presente en los estados terminales sin entrega",
            example = "MARKET_INSUFFICIENT_FUNDS")
    @JsonProperty("code")
    private MarketErrorCode code;

    /**
     * Variable data of the outcome ({@code maxLives}, {@code holdReason}),
     * present together with {@link #code}.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Datos variables del resultado (claves en camelCase), junto a code")
    @JsonProperty("params")
    private Map<String, Object> params;

    /**
     * Random prize drawn and awarded for chest purchase orders. The student
     * sees it only once the order is {@code CONFIRMED} (US-12004 T04).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(description = "Premio sorteado si es una orden de cofre. El alumno lo ve recién con la orden CONFIRMED; "
            + "ADMIN, GESTOR y MS lo ven en cualquier estado. Ausente en las demás órdenes")
    @JsonProperty("drawn_prize")
    private OrderChestRewardDto drawnPrize;
}
