package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Una versión del desafío, completa, para el historial y la trazabilidad de
 * intentos (G09-HU06).
 *
 * @param id identificador de la versión (el que guarda cada intento)
 * @param versionNumber número de versión
 * @param title título
 * @param description consigna
 * @param difficulty dificultad
 * @param mandatory si es obligatorio
 * @param retries reintentos permitidos
 * @param approvalThreshold umbral de aprobación
 * @param dueDate fecha límite de entrega, o null cuando no hay (G09-HU33)
 * @param contentReference referencia al material
 * @param changedFields campos que cambiaron respecto de la versión anterior
 * @param createdBy autor en la versión 1, quien editó en las siguientes
 * @param createdAt momento de creación de la versión
 * @param settings configuración vigente en esta versión (G09-HU37)
 */
// PMD CommentSize choca con Checkstyle, que exige un @param por campo.
// Se documenta igual y se silencia solo esa regla.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeVersionResponse(
        UUID id,
        @JsonProperty("version_number")
        Integer versionNumber,
        String title,
        String description,
        String difficulty,
        Boolean mandatory,
        Integer retries,
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        @JsonProperty("due_date")
        LocalDateTime dueDate,
        @JsonProperty("content_reference")
        String contentReference,
        @JsonProperty("changed_fields")
        List<String> changedFields,
        @JsonProperty("created_by")
        UUID createdBy,
        @JsonProperty("created_at")
        LocalDateTime createdAt,
        ChallengeSettingsBody settings) {
}
