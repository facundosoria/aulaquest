package com.utn.tpi.roadmap.clients.motor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Notas de una cohorte según el Motor, la fuente oficial de la nota para el
 * ranking por notas (T-45.11). Se lee con el token de servicio de Roadmap y el
 * scope {@code grades.roster.read}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface MotorGradesClient {

    /** Desafíos que acepta el Motor en una consulta; partirla cambiaría el promedio. */
    int MAX_CHALLENGES = 200;

    /**
     * Nota final de cada alumno con intentos en la cohorte, sobre los desafíos dados.
     * Un alumno sin entrada no tiene intentos en esos desafíos.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param challengeIds desafíos del ámbito del ranking; no vacío, como mucho {@link #MAX_CHALLENGES}
     * @param mandatoryChallengeIds los obligatorios entre ellos
     * @return nota por alumno
     * @throws MotorGradesUnavailableException si el Motor no responde o rechaza el pedido
     */
    Map<UUID, MotorGrade> gradesOf(UUID courseCohortId, List<UUID> challengeIds, List<UUID> mandatoryChallengeIds);
}
