package ar.edu.utn.frc.tup.p4.dtos.courses;

import ar.edu.utn.frc.tup.p4.models.CohortSummaryStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Issue #169 (T04 del Backoffice): lo que solo sabe Teoricos de una cohorte, para un bloque del Resumen de cohorte.
 *
 * <p>Va suelta, sin sobre, como el resto de las respuestas del servicio. Solo lleva agregados, nunca identidades.
 * Con {@code NO_DATA} los conteos van en null; con {@code OK} valen aunque sean cero.</p>
 *
 * @param status         {@code OK} o {@code NO_DATA}
 * @param generatedAt    el momento de la respuesta
 * @param courseCohortId la cohorte consultada
 * @param pendingAnswers las respuestas que esperan nota, o null con {@code NO_DATA}
 * @param openAppeals    las apelaciones sin resolver, o null con {@code NO_DATA}
 */
@Schema(description = "Resumen de Teoricos de una cohorte (issue #169, T04)")
public record CohortSummaryResponse(

        @Schema(description = "NO_DATA si la cohorte no tiene contenidos ni entregas teoricas; si no, OK", example = "OK")
        CohortSummaryStatus status,

        @Schema(description = "Momento de la respuesta, en UTC", example = "2026-10-29T15:00:00Z")
        @JsonProperty("generated_at")
        Instant generatedAt,

        @Schema(description = "La cohorte consultada, con el id de Cursos", example = "7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e10")
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,

        @Schema(description = "Respuestas abiertas que esperan nota. Los campos internos van en null con NO_DATA")
        @JsonProperty("pending_answers")
        PendingAnswers pendingAnswers,

        @Schema(description = "Apelaciones sin resolver de la cohorte. Nulo con NO_DATA", nullable = true, example = "2")
        @JsonProperty("open_appeals")
        Long openAppeals) {

    /**
     * Las respuestas abiertas que esperan nota en la cohorte.
     *
     * <p>No es el {@code pending_correction} de Engine, que es un booleano por alumno y desafio: aca se cuentan
     * respuestas.</p>
     *
     * @param total             respuestas abiertas sin nota y no vencidas, con el criterio de la cola de correccion
     * @param dueSoon           de esas, las que vencen dentro de la ventana; null si ninguna tiene plazo
     * @param oldestSubmittedAt la entrega de la pendiente mas antigua; null si no hay pendientes
     */
    @Schema(description = "Respuestas abiertas que esperan nota en la cohorte")
    public record PendingAnswers(

            @Schema(description = "Respuestas abiertas sin nota y no vencidas, con el mismo criterio que la cola de "
                    + "correccion. Nulo con NO_DATA", nullable = true, example = "14")
            Long total,

            @Schema(description = "De las pendientes, las que salen de la cola dentro de las proximas 48 h "
                    + "(configurable): finalize_at si el profesor tiene plazo propio (HU96), si no correction_due_at "
                    + "(HU82). 0 si no hay pendientes; nulo si hay pendientes y ninguna tiene plazo, o con "
                    + "NO_DATA", nullable = true, example = "3")
            @JsonProperty("due_soon")
            Long dueSoon,

            @Schema(description = "Fecha de entrega de la pendiente mas antigua, en UTC, la que informa el motor "
                    + "(HU102). Nulo si no hay pendientes o "
                    + "con NO_DATA", nullable = true, example = "2026-10-20T13:10:00Z")
            @JsonProperty("oldest_submitted_at")
            Instant oldestSubmittedAt) {

        /** Lo que se publica con {@code NO_DATA}: todo en null. */
        public static final PendingAnswers NO_DATA = new PendingAnswers(null, null, null);
    }
}
