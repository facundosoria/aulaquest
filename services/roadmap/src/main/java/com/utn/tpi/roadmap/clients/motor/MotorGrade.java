package com.utn.tpi.roadmap.clients.motor;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Nota final de un alumno en una cohorte según el Motor
 * ({@code POST /courses/{courseId}/grades}).
 * @param studentId alumno (mismo id que {@code id_user} del evento de cierre)
 * @param finalScore nota final de 0 a 100; null si nada cuenta todavía
 * @param pendingCorrection intentos esperando corrección
 */
@SuppressWarnings("PMD.CommentSize")
public record MotorGrade(UUID studentId, BigDecimal finalScore, int pendingCorrection) {
}
