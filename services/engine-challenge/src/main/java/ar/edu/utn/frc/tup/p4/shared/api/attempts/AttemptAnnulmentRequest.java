package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import jakarta.validation.constraints.NotBlank;

/** Body of an attempt annulment.
 * @param reason why the attempt is annulled; it is kept in the audit log
 */
public record AttemptAnnulmentRequest(@NotBlank String reason) {
}
