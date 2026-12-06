package ar.edu.utn.frc.tup.p4.dtos.audience;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Etapa 1 de la audiencia: si el alumno puede abrir el desafio.
 *
 * @param eligible si el alumno esta en la audiencia (o el desafio es para todos)
 * @param reason   {@code NOT_IN_AUDIENCE} si no puede abrirlo; nulo si puede
 */
@Schema(description = "Si el alumno puede abrir el desafio, y por que no")
public record ChallengeEligibilityResponse(
        @Schema(description = "Si el alumno puede abrir el desafio")
        boolean eligible,
        @Schema(description = "NOT_IN_AUDIENCE si no puede; nulo si puede", nullable = true)
        String reason) {

    /** El motivo cuando el alumno esta fuera de la audiencia. */
    public static final String NOT_IN_AUDIENCE = "NOT_IN_AUDIENCE";

    /**
     * El alumno puede abrir el desafio.
     *
     * @return la respuesta sin motivo
     */
    public static ChallengeEligibilityResponse allowed() {
        return new ChallengeEligibilityResponse(true, null);
    }

    /**
     * El alumno esta fuera de la audiencia.
     *
     * @return la respuesta con el motivo {@link #NOT_IN_AUDIENCE}
     */
    public static ChallengeEligibilityResponse notInAudience() {
        return new ChallengeEligibilityResponse(false, NOT_IN_AUDIENCE);
    }

    /**
     * El desafio no existe o es de otra organizacion: no puede abrirlo, y no se dice por que, para no revelar si el
     * desafio existe. Solo lo usa la elegibilidad en lote.
     *
     * @return la respuesta sin motivo
     */
    public static ChallengeEligibilityResponse unknown() {
        return new ChallengeEligibilityResponse(false, null);
    }
}
