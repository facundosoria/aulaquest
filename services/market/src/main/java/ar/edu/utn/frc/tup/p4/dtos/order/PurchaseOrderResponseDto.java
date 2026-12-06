package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response payload returned when an order initiation is accepted.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Respuesta de orden de compra aceptada e iniciada")
public class PurchaseOrderResponseDto {

    /**
     * Unique identifier for the created order.
     */
    @Schema(description = "Identificador unico de la orden", example = "ord-9f8a84a3")
    @JsonProperty("order_id")
    private String orderId;

    /**
     * Canonical external reference UUID of the order, matching
     * {@code source_reference_id} in Accounting.
     */
    @Schema(description = "Identificador canónico externo de la orden (UUID)",
            example = "598b00cf-d186-422b-b1c6-3cee1e1a41c2")
    @JsonProperty("order_ref")
    private UUID orderRef;

    /**
     * Current status of the order.
     */
    @Schema(description = "Estado actual de la orden", example = "PROCESSING")
    private String status;

    /**
     * Course cohort identifier.
     */
    @Schema(description = "Identificador del curso-cohorte", example = "COURSE_PROG4_2026")
    @JsonProperty("course_id")
    private String courseId;

    /**
     * Catalog offer identifier.
     */
    @Schema(description = "Identificador numerico de la oferta", example = "1")
    @JsonProperty("offer_id")
    private Long offerId;

    /**
     * Kind of order: a direct purchase or a chest (US-12004 T04).
     */
    @Schema(description = "Tipo de orden: compra directa de una oferta o compra de un cofre", example = "CHEST")
    @JsonProperty("order_kind")
    private OrderKind orderKind;

    /**
     * Chest bought; {@code null} in a direct purchase.
     */
    @Schema(description = "Identificador del cofre comprado; nulo en una compra directa", example = "7",
            nullable = true)
    @JsonProperty("chest_id")
    private Long chestId;

    /**
     * Informational message regarding the order status.
     */
    @Schema(description = "Mensaje informativo", example = "Orden iniciada correctamente.")
    private String message;

    /**
     * Stable code of the result ({@code MARKET_ORDER_CREATED}), next to
     * {@link #message} (US-9515).
     */
    @Schema(description = "Código estable del resultado", example = "MARKET_ORDER_CREATED")
    @JsonProperty("code")
    private MarketErrorCode code;

    /**
     * SSE stream endpoint URL to follow real-time order progression.
     */
    @Schema(description = "URL para conexion SSE en tiempo real", example = "/api/market/orders/stream/ord-9f8a84a3")
    @JsonProperty("sse_stream_url")
    private String sseStreamUrl;

    /**
     * Timestamp when the order was initiated.
     */
    @Schema(description = "Fecha y hora de creacion de la orden", example = "2026-10-05T13:00:00Z")
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'")
    @JsonProperty("created_at")
    private LocalDateTime createdAt;
}
