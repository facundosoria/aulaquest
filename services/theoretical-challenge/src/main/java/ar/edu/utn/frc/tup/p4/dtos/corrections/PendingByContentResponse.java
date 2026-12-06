package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Cuantas respuestas esperan nota en un contenido del profesor (HU36, extra): para priorizar
 * por donde empezar.
 *
 * @param contentId el contenido
 * @param challengeId HU123: el desafio del motor al que pertenece el contenido (HU64), o null
 * @param pending   cuantas respuestas abiertas esperan correccion
 * @param nextDueAt HU82: cuando vence la correccion mas proxima del contenido, o {@code null} si
 *                  ninguna tiene vencimiento
 * @param nextTeacherDueAt  HU96: el plazo del profesor mas proximo del contenido, o {@code null}
 * @param nextEditableUntil HU96: hasta cuando, como mas pronto, el profesor puede poner o cambiar notas en el
 *                          contenido, o {@code null}
 */
@Schema(description = "Pendientes de correccion de un contenido")
public record PendingByContentResponse(

        @Schema(description = "Contenido", example = "c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d")
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "HU123: desafio del motor al que pertenece el contenido (HU64). Nulo si el contenido "
                + "no tiene desafio", nullable = true, example = "7a1c3e5f-2b4d-4f6a-8c0e-1d3f5b7a9c2e")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Respuestas abiertas que esperan nota", example = "12")
        long pending,

        @Schema(description = "HU82: cuando vence la correccion mas proxima de este contenido, en UTC; despues "
                + "ya no se aceptan notas. Nulo si ninguna tiene vencimiento", nullable = true,
                example = "2026-10-12T17:00:00Z")
        @JsonProperty("next_due_at")
        Instant nextDueAt,

        @Schema(description = "HU96: el plazo del profesor mas proximo de este contenido, en UTC. Despues, las "
                + "respuestas con una sugerencia usable pasan a manos de la IA. Nulo si ninguna lo tiene",
                nullable = true, example = "2026-10-11T18:00:00Z")
        @JsonProperty("next_teacher_due_at")
        Instant nextTeacherDueAt,

        @Schema(description = "HU96: hasta cuando, como mas pronto, se pueden poner o cambiar notas en este "
                + "contenido, en UTC; despues el sistema asienta las sugerencias de la IA. Nulo si ninguna lo tiene",
                nullable = true, example = "2026-10-12T16:50:00Z")
        @JsonProperty("next_editable_until")
        Instant nextEditableUntil) {
}
