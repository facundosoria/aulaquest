package ar.edu.utn.frc.tup.p4.dtos.courses;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Resumen de entregas de un curso, para la pagina Entregas del front: por desafio, las apelaciones pendientes y las
 * entregas con alertas abiertas. Los pendientes de correccion no van: el front los toma de la matriz de Engine, la
 * misma fuente que su lista de pendientes. Solo agregados, nunca identidades.
 *
 * <p>Los totales van aparte de la pagina porque los botones necesitan el total del curso, no el de la pagina.</p>
 *
 * @param courseCohortId la cohorte consultada
 * @param generatedAt    el momento de la respuesta
 * @param totals         los totales del curso
 * @param challenges     la pagina de desafios con algo que contar
 */
@Schema(description = "Resumen de entregas de un curso, por desafio")
public record SubmissionsSummaryResponse(

        @Schema(description = "La cohorte consultada, con el id de Cursos", example = "7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10")
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,

        @Schema(description = "Momento de la respuesta, en UTC", example = "2026-11-22T15:00:00Z")
        @JsonProperty("generated_at")
        Instant generatedAt,

        @Schema(description = "Totales del curso, de todas las paginas")
        Counts totals,

        @Schema(description = "Desafios con algo que contar, ordenados por challenge_id; los contenidos sin desafio "
                + "van al final, en una fila con challenge_id nulo")
        PageResponseDto<ChallengeCounts> challenges) {

    /**
     * Los conteos del curso.
     *
     * @param openAppeals apelaciones pendientes
     * @param openAlerts  entregas con alguna alerta de integridad abierta; null sin permiso de integridad
     */
    @Schema(description = "Conteos de entregas")
    public record Counts(

            @Schema(description = "Apelaciones pendientes", example = "2")
            @JsonProperty("open_appeals")
            long openAppeals,

            @Schema(description = "Entregas con alguna alerta de integridad abierta. Nulo si quien llama no tiene "
                    + "theoretical-challenge.integrity.read", nullable = true, example = "1")
            @JsonProperty("open_alerts")
            Long openAlerts) {
    }

    /**
     * Los conteos de un desafio.
     *
     * @param challengeId el desafio; null para los contenidos sin desafio
     * @param openAppeals apelaciones pendientes
     * @param openAlerts  entregas con alertas abiertas; null sin permiso de integridad
     */
    @Schema(description = "Conteos de un desafio")
    public record ChallengeCounts(

            @Schema(description = "El desafio. Nulo para los contenidos que no estan asociados a un desafio",
                    nullable = true, example = "3c1f0e7f-8a52-4d0b-9a6e-2f1c5b7d9e10")
            @JsonProperty("challenge_id")
            UUID challengeId,

            @Schema(description = "Apelaciones pendientes", example = "2")
            @JsonProperty("open_appeals")
            long openAppeals,

            @Schema(description = "Entregas con alertas abiertas. Nulo sin theoretical-challenge.integrity.read",
                    nullable = true, example = "1")
            @JsonProperty("open_alerts")
            Long openAlerts) {
    }
}
