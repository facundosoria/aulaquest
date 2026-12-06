package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Command Mercado sends to Accounting to release a previously granted hold
 * (US-138 T07, US-5193 T08; {@code accounting.holds.commands}). Carries a typed
 * {@link BankHoldReleaseReason}: the purchase and auction reasons, or the
 * late contribution of a collective goal (US-9473 T04).
 *
 * @param correlationId identifier correlating this command to its eventual
 *                       answer, equal to the enclosing envelope's
 *                       {@code eventId}, filled by the port; services
 *                       build this record with {@code null}
 * @param holdId Banco-issued identifier of the hold to release
 * @param releaseReason typed release reason agreed with Accounting
 */
public record BankHoldReleaseRequestDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("release_reason") BankHoldReleaseReason releaseReason) {

    /**
     * Compact constructor validating that {@code releaseReason} is not null.
     */
    public BankHoldReleaseRequestDto {
        Objects.requireNonNull(releaseReason, "releaseReason must not be null");
    }
}
