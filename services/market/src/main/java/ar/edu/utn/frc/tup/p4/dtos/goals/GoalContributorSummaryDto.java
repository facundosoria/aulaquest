package ar.edu.utn.frc.tup.p4.dtos.goals;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A contributor of a goal as the students of the course see it (DEC-048): the
 * name and the amount, never the student id or the contribution status.
 *
 * @param displayName name from Cursos, {@code null} when Cursos did not answer
 * @param amount confirmed coins of the contribution, in FREE and FIXED goals
 * @param isMe whether the row belongs to the caller
 * @param contributedAt when the contribution was made
 */
@Builder
@Schema(description = "Aportante de una meta colectiva, tal como lo ven los alumnos del curso")
public record GoalContributorSummaryDto(
        @JsonProperty("display_name")
        @Schema(description = "Nombre del alumno según Cursos; null si Cursos no respondió",
                example = "Ana Pérez", nullable = true)
        String displayName,

        @JsonProperty("amount")
        @Schema(description = "Monedas confirmadas del aporte, en metas FREE y FIXED", example = "100.00")
        BigDecimal amount,

        @JsonProperty("is_me")
        @Schema(description = "true si el aporte es de quien consulta", example = "false")
        boolean isMe,

        @JsonProperty("contributed_at")
        @Schema(description = "Momento del aporte", example = "2026-11-10T10:00:00")
        LocalDateTime contributedAt
) {
}
