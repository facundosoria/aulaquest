package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Respuesta de los endpoints de desafío, con el estado combinado
 * BORRADOR/PUBLICADO/ARCHIVADO + INCOMPLETO (G09-HU05, CA1).
 *
 * @param id identificador del desafío
 * @param authorId autor, tomado del token
 * @param type tipo de desafío
 * @param status estado del desafío
 * @param incomplete true si la versión vigente no tiene material asociado
 * @param currentVersion número de la versión vigente
 * @param title título de la versión vigente
 * @param description consigna de la versión vigente
 * @param difficulty dificultad de la versión vigente
 * @param mandatory si es obligatorio en la versión vigente
 * @param retries reintentos permitidos en la versión vigente
 * @param approvalThreshold umbral de aprobación en la versión vigente
 * @param dueDate fecha límite de entrega de la versión vigente, o null (G09-HU33)
 * @param contentReference referencia al material, si ya se asoció
 * @param createdAt momento de alta
 * @param settings configuración de la versión vigente (G09-HU37)
 * @param opensAt instant from which attempts may be opened, or null when it opens as soon as it is published
 * @param autoPublish false when only its author publishes the draft; content confirmation and the sweep skip it
 * @param courseCohortId course cohort that owns the challenge, or null when only its author owns it
 * @param canReadContent whether the caller may read this challenge and its content; null for a service token
 * @param canEditContent whether the caller may edit this challenge; null for a service token
 */
// PMD CommentSize choca con Checkstyle, que exige un @param por campo.
// Se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeResponse(
        UUID id,
        @JsonProperty("author_id")
        UUID authorId,
        String type,
        String status,
        boolean incomplete,
        @JsonProperty("current_version")
        Integer currentVersion,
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
        @JsonProperty("created_at")
        LocalDateTime createdAt,
        ChallengeSettingsBody settings,
        @JsonProperty("opens_at")
        LocalDateTime opensAt,
        @JsonProperty("auto_publish")
        boolean autoPublish,
        @JsonProperty("course_cohort_id")
        String courseCohortId,
        @JsonProperty("can_read_content")
        Boolean canReadContent,
        @JsonProperty("can_edit_content")
        Boolean canEditContent) {
}
