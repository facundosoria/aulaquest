package com.utn.tpi.roadmap.clients.motor;

import java.util.List;
import java.util.UUID;

/**
 * Si el próximo intento de un alumno arriesga una vida, según el Motor
 * (tpi-engine-challenge#538). Responde lo mismo que decide el Motor al abrir el
 * intento: los primeros {@code 1 + reintentos} intentos no arriesgan una vida, y un
 * desafío aprobado tampoco. Se lee con el token de servicio de Roadmap y el scope
 * {@code engine-challenge.attempt.stakes.read}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface MotorAttemptStakesClient {

    /** Desafíos que acepta el Motor en una consulta. */
    int MAX_CHALLENGES = 100;

    /**
     * Consulta, para cada desafío, si el próximo intento arriesga una vida.
     * @param courseCohortId cohorte del alumno
     * @param studentId alumno
     * @param challenges desafíos y el {@code allowed_retries} que el gate manda al Motor
     * @return una respuesta por desafío, en el orden del pedido: {@code TRUE} si arriesga
     *         una vida, {@code FALSE} si no, {@code null} si el Motor no lo sabe
     * @throws MotorAttemptStakesUnavailableException si el Motor no responde
     */
    List<Boolean> lifeAtStake(UUID courseCohortId, UUID studentId, List<StakeQuery> challenges);

    /**
     * La misma consulta para el lote del mapa, con su propio breaker: un lote lento
     * no abre el circuito del gate.
     * @param courseCohortId cohorte del alumno
     * @param studentId alumno
     * @param challenges hasta {@link #MAX_CHALLENGES} desafíos
     * @return una respuesta por desafío, en el orden del pedido
     * @throws MotorAttemptStakesUnavailableException si el Motor no responde
     */
    List<Boolean> lifeAtStakeInBatch(UUID courseCohortId, UUID studentId, List<StakeQuery> challenges);

    /**
     * Un desafío a consultar.
     * @param challengeId desafío del Motor
     * @param allowedRetries override de reintentos del nodo ya acotado por PAR-13, o
     *        {@code null} si decide la versión del desafío
     */
    record StakeQuery(UUID challengeId, Integer allowedRetries) {
    }
}
