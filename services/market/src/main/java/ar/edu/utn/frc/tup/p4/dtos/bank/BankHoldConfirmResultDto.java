package ar.edu.utn.frc.tup.p4.dtos.bank;

/**
 * Banco's answer to a {@link BankHoldConfirmRequestDto}, delivered
 * asynchronously on {@code accounting.holds.events} (US-138 T07, design D3).
 * Sealed to exactly the two outcomes Banco can produce for a confirm
 * command: the debit is confirmed, or it is rejected as a recognized
 * business failure — aligned to the shared {@code HOLD_REJECTED} shape
 * ({@code reason}, {@code message}).
 */
public sealed interface BankHoldConfirmResultDto {

    /**
     * Banco confirmed the debit ({@code HOLD_CONFIRMED}). Banco never
     * includes a ledger entry identifier on this event: it identifies a row
     * in {@code transaction_ledgers}, actionable only within Accounting, and
     * Mercado has no operation that receives it. If tracing is ever needed,
     * {@code orderId} is sufficient.
     *
     * @param amountDebited the amount actually debited from the student's balance
     */
    record Confirmed(java.math.BigDecimal amountDebited) implements BankHoldConfirmResultDto {
    }

    /**
     * Banco rejected the confirm command as a recognized business failure,
     * aligned to the shared {@code HOLD_REJECTED} shape (D3).
     *
     * @param reason raw Banco failure code
     * @param message raw Banco failure detail, may be {@code null} or blank
     */
    record Failed(String reason, String message) implements BankHoldConfirmResultDto {
    }
}
