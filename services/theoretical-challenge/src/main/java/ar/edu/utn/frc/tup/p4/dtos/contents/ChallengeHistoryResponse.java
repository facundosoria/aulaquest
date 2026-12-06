package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Evento del cuestionario sin informacion de entregas individuales.
 * @param id evento
 * @param contentId version
 * @param versionNumber numero de version
 * @param operation operacion
 * @param actorId identidad responsable
 * @param actorRole rol conocido del actor
 * @param actorName nombre publico del actor, o null si Usuarios no lo responde
 * @param restoredFromContentId version restaurada
 * @param detail resumen del cambio
 * @param occurredAt instante UTC
 */
public record ChallengeHistoryResponse(Long id, @JsonProperty("content_id") UUID contentId,
        @JsonProperty("version_number") long versionNumber, ChallengeOperation operation,
        @JsonProperty("actor_id") String actorId, @JsonProperty("actor_role") String actorRole,
        @JsonProperty("actor_name") String actorName,
        @JsonProperty("restored_from_content_id") UUID restoredFromContentId, Map<String, Object> detail,
        @JsonProperty("occurred_at") Instant occurredAt) {
}
