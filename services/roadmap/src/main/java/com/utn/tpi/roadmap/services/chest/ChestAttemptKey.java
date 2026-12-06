package com.utn.tpi.roadmap.services.chest;

import java.util.UUID;

/**
 * Identifica un intento junto a su dueño: nadie llega al de otro alumno.
 * @param courseCohortId cohorte
 * @param studentId alumno autenticado
 * @param attemptId intento
 */
@SuppressWarnings("PMD.CommentSize")
public record ChestAttemptKey(UUID courseCohortId, UUID studentId, UUID attemptId) {
}
