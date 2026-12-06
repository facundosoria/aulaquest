package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * HU65 - Confirmacion de la apertura para el motor, espejo del {@code provisioning-status}
 * del G05: si se le corto la respuesta del {@code POST /attempts}, compara estos datos con
 * los que mando. Va solo al motor, que ya conoce al alumno; nunca a un evento (CI-75).
 *
 * @param attemptId              el intento abierto
 * @param theoreticalChallengeId el desafio del intento
 * @param studentId              el alumno dueno
 * @param closesAt               el plazo, si el motor mando uno
 * @param finalized              si ya se entrego o vencio: el motor no tiene que darlo por abierto
 */
@Schema(description = "Intento abierto, para que el motor confirme la apertura")
public record AttemptProvisioningStatusResponse(@JsonProperty("attempt_id") UUID attemptId,
                                                @JsonProperty("theoretical_challenge_id") UUID theoreticalChallengeId,
                                                @JsonProperty("student_id") String studentId,
                                                @JsonProperty("closes_at") Instant closesAt, boolean finalized) {
}
