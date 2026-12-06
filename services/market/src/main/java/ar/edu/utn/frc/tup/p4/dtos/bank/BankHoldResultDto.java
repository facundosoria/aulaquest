package ar.edu.utn.frc.tup.p4.dtos.bank;

import java.time.Instant;

/**
 * Banco's answer to a {@link BankHoldRequestDto}, delivered asynchronously
 * on {@code accounting.holds.events} (US-138 T07, design D3/D5). Sealed to
 * exactly the two outcomes Banco can produce: the hold is granted, or it is
 * rejected.
 */
public sealed interface BankHoldResultDto {

    /**
     * Banco created the hold ({@code HOLD_CREATED}).
     *
     * @param correlationId the originating command's envelope
     *                      {@code eventId} (D5)
     * @param holdId Banco-issued hold identifier, persisted on the order
     * @param expiresAt instant the hold expires if never confirmed
     */
    record Granted(String correlationId, String holdId, Instant expiresAt) implements BankHoldResultDto {
    }

    /**
     * Banco rejected the hold ({@code HOLD_REJECTED}). {@code currentBalance}
     * and {@code requiredAmount} are dropped entirely (D3, confirmed): no
     * wire equivalent exists, and keeping fields no producer can fill
     * invites null bugs.
     *
     * @param reason raw Banco rejection code, may be {@code null} or blank (D5)
     * @param message raw Banco rejection detail, may be {@code null} or blank
     */
    record Rejected(String reason, String message) implements BankHoldResultDto {
    }
}
