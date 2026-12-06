package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de {@code PATCH /api/challenge/{id}/estado}.
 *
 * @param status PUBLISHED (publicar) o ARCHIVED (baja lógica)
 * @param opening only for PUBLISHED with a future opening date: NOW (default) opens it right away,
 *     SCHEDULED keeps it closed until its opening date
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeStatusChangeRequest(
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "status must not exceed {max} characters")
        String status,
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "opening must not exceed {max} characters")
        String opening) {
}
