package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

/**
 * Cuerpo de {@code PUT /api/challenge/{id}} (G09-HU06). Lleva todos los campos
 * editables de la definición; el material llega por la confirmación de contenido.
 * No incluye {@code type}: el tipo es inmutable porque decide qué módulo corrige
 * el intento. La fecha límite del desafío es opcional; la obligatoriedad la
 * aporta Roadmap al abrir el intento.
 *
 * @param title título
 * @param description consigna
 * @param difficulty BASIC, MEDIUM o ADVANCED
 * @param retries reintentos permitidos (0 a PAR-13)
 * @param approvalThreshold umbral de aprobación (0 a {@code settings.max_score}, 100 si no se configura)
 * @param dueDate optional submission deadline for every attempt; null clears it
 * @param opensAt opening date; null clears it, so the challenge opens as soon as it is published
 * @param settings configuración del desafío (G09-HU37): si no viene se conserva la vigente; si viene,
 *     la reemplaza completa y lo que falte toma su valor por defecto
 * @param baseVersion versión sobre la que se editó; si ya no es la vigente, 409
 */
// PMD CommentSize choca con Checkstyle, que exige un @param por campo.
// Se documenta igual y se silencia solo esa regla.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeUpdateRequest(
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "title must not exceed {max} characters")
        String title,
        @Size(max = ChallengeTextLimits.DESCRIPTION_MAX_LENGTH,
                message = "description must not exceed {max} characters")
        String description,
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "difficulty must not exceed {max} characters")
        String difficulty,
        @NotNull Integer retries,
        @NotNull
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        @JsonProperty("due_date")
        LocalDateTime dueDate,
        @JsonProperty("opens_at")
        LocalDateTime opensAt,
        ChallengeSettingsBody settings,
        @NotNull
        @JsonProperty("base_version")
        Integer baseVersion) {
}
