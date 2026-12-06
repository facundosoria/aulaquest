package ar.edu.utn.frc.tup.p4.clients;

import java.time.OffsetDateTime;

/**
 * Foto de las evaluaciones pendientes de una cohorte en llm-service.
 *
 * @param pendingCount intentos cerrados sin nota publicada; nunca negativo
 * @param oldestPendingAt pendiente mas antiguo; null si no se informa
 */
public record PendingEvaluations(long pendingCount, OffsetDateTime oldestPendingAt) {
}
