package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.models.enums.BankHoldConfirmSettlement;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Command Mercado sends to Banco to confirm the coin debit on a previously
 * granted hold (US-138 T07, design D1/D3; {@code accounting.holds.commands}).
 * Carries what Accounting needs to look up its own persisted hold:
 * {@code correlationId} (the envelope's {@code eventId}, filled by the port)
 * and {@code holdId}, plus the optional {@code settlement} that picks the
 * debit type of an auction bid (tpi-accounting#453). Accounting reads
 * {@code orderId}, {@code studentId}, {@code courseId}, and {@code amount}
 * from its own persisted hold instead.
 *
 * @param correlationId identifier correlating this command to its eventual
 *                       answer, equal to the enclosing envelope's
 *                       {@code eventId} (D5), filled by the port; services
 *                       build this record with {@code null}
 * @param holdId Banco-issued identifier of the hold to confirm
 * @param settlement debit type of an auction bid charge, or {@code null}
 *                   (omitted on the wire) for the default debit
 */
public record BankHoldConfirmRequestDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("settlement") @JsonInclude(JsonInclude.Include.NON_NULL)
        BankHoldConfirmSettlement settlement) {

    /**
     * Builds a confirm with the default debit type (no {@code settlement}).
     *
     * @param commandCorrelationId identifier correlating this command to its answer
     * @param confirmedHoldId Banco-issued identifier of the hold to confirm
     */
    public BankHoldConfirmRequestDto(String commandCorrelationId, String confirmedHoldId) {
        this(commandCorrelationId, confirmedHoldId, null);
    }
}
