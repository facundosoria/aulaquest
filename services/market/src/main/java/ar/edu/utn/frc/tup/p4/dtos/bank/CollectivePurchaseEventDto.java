package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * Wire event Accounting answers with on {@code accounting.events} for
 * collective purchase confirmations and rejections (DEC-029, US-9475 T03).
 *
 * @param correlationId the originating command's envelope eventId
 * @param orderId collective goal reference UUID string
 * @param courseId course identifier of the collective goal
 * @param reason rejection reason code if rejected
 * @param message human readable detail
 * @param totalAmount total debited amount
 * @param holdIds list of processed hold identifiers
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CollectivePurchaseEventDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("reason") String reason,
        @JsonProperty("message") String message,
        @JsonProperty("total_amount") BigDecimal totalAmount,
        @JsonProperty("hold_ids") List<String> holdIds) {
}
