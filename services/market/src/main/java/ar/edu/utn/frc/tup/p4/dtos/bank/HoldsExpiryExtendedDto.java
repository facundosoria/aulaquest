package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.List;

/**
 * Event wire payload Banco answers with on {@code accounting.events} when the
 * expiration of holds of a collective order is successfully extended
 * (US-9477 T01 / Task-9551).
 *
 * @param correlationId the originating command's envelope {@code eventId}
 * @param orderId the collective order UUID string
 * @param extendedHoldIds sorted list of extended hold identifiers
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.UnusedAssignment")
public record HoldsExpiryExtendedDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("extended_hold_ids") List<String> extendedHoldIds) {

    /**
     * Compact constructor ensuring {@code extendedHoldIds} is never null.
     */
    public HoldsExpiryExtendedDto {
        extendedHoldIds = extendedHoldIds == null
                ? Collections.emptyList()
                : List.copyOf(extendedHoldIds);
    }
}
