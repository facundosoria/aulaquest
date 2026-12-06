package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.backoffice.ParLevel;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Parámetros efectivos de una cohorte para las pantallas de Roadmap.
 * @param courseCohortId cohorte consultada
 * @param difficultyOptions XP por clave de PAR-01, incluidas las custom
 * @param levelCurve curva PAR-09 resuelta para la cohorte
 * @param maxRetries tope PAR-13, o null si no se pudo leer
 * @param resolutionTimeHours tiempo PAR-20 en horas, o null si no se pudo leer
 * @param difficultyCatalogAvailable false si PAR-01 no se pudo resolver; las
 *        claves custom no se pueden validar, aunque las base siguen disponibles
 */
@SuppressWarnings("PMD.CommentSize")
public record EffectiveCourseParameters(
        UUID courseCohortId,
        Map<String, Integer> difficultyOptions,
        List<ParLevel> levelCurve,
        Integer maxRetries,
        Integer resolutionTimeHours,
        boolean difficultyCatalogAvailable) {
}
