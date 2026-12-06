package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of an attempt reversal.
 * @param reason why the settled attempt is reversed; Accounting requires it
 *     and it is kept in the audit log
 */
public record AttemptReversalRequest(
        @NotBlank
        @Size(max = REASON_MAX_LENGTH,
                message = "reason must not exceed {max} characters")
        String reason) {

    /** Longest reason Accounting keeps in its ledger; longer ones are
     * rejected there with REASON_TOO_LONG after the professor already
     * waited, so the HTTP contract rejects them up front instead.
     */
    public static final int REASON_MAX_LENGTH = 100;
}
