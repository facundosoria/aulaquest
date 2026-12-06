package ar.edu.utn.frc.tup.p4.services;

import java.util.UUID;

/**
 * HU74 - Pregunta al Motor ({@code engine-challenge-service}, Tema 03) si el alumno ya puede ver la correccion de un
 * intento teorico, segun la liberacion que eligio el profesor para el desafio.
 *
 * <p>Contrato: {@code GET /api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}/student-review-verdict}
 * por el gateway, con un token de servicio {@code engine-challenge.attempt.student-review.read} y la organizacion del
 * intento. El Motor responde la liberacion del desafio ({@code ON_PASS}, {@code AFTER_NODE_CLOSE}, {@code NEVER}) y si
 * la correccion de ese intento ya es visible.</p>
 *
 * <p>Nunca falla: cualquier problema (tiempo limite, 403, 404, cuerpo invalido) devuelve {@link Decision#WITHHELD},
 * para que la revision del alumno siga cargando sin la correccion.</p>
 */
public interface StudentCorrectionReleasePort {

    /** Cuando ve el alumno la correccion de un intento, segun el profesor. */
    enum CorrectionRelease {
        /** Solo en el intento aprobado. */
        ON_PASS,
        /** En todo intento, cuando cierra el nodo del roadmap. */
        AFTER_NODE_CLOSE,
        /** Nunca: el alumno ve solo la nota. */
        NEVER
    }

    /**
     * La decision del Motor para un intento.
     *
     * @param release           la liberacion del desafio, o null si el Motor no respondio algo usable
     * @param correctionVisible si la correccion de este intento ya se puede mostrar
     */
    record Decision(CorrectionRelease release, boolean correctionVisible) {
        /** Sin decision del Motor: la correccion queda oculta y la liberacion es desconocida. */
        public static final Decision WITHHELD = new Decision(null, false);
    }

    /**
     * La decision del Motor, leida en el momento: no se guarda, asi un cambio del profesor o una rectificacion se
     * respetan.
     *
     * @param organizationId la organizacion del intento, la del contenido persistido
     * @param challengeId    el desafio del Motor, el del contenido persistido
     * @param attemptId      el intento
     * @return la decision, o {@link Decision#WITHHELD} si el Motor no la pudo confirmar
     */
    Decision decision(UUID organizationId, UUID challengeId, UUID attemptId);
}
