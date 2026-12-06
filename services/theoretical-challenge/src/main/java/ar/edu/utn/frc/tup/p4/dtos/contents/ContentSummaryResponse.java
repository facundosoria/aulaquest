package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU60 CA1 - Una fila del listado "Mis cuestionarios" del profesor.
 *
 * <p>No lleva las preguntas: para verlas con su clave esta la vista propia de
 * {@code vista-profesor} (HU15). Los nombres del JSON siguen los ya publicados
 * por {@link ComposedContentResponse} para el mismo contenido.</p>
 *
 * @param contentId        el {@code content_id}, igual que en la composicion (HU14)
 * @param totalPoints      la suma de los puntajes de sus preguntas, siempre 100,00
 * @param correction       el modo de correccion calculado al componer (CI-73)
 * @param itemCount        cuantas preguntas tiene el contenido
 * @param createdAt        cuando se compuso, en UTC
 * @param gradeScale       HU71: la escala que eligio el profesor, 10 o 100
 * @param quizMode         HU78: si es un cuestionario comun o del mago
 * @param presentationMode HU74: como lo ve el alumno, CLASSIC o ARCADE
 * @param navigation       HU74: si el alumno puede volver sobre sus respuestas o solo avanzar
 * @param levelKind        HU74: la forma del nivel del arcade
 * @param shuffleQuestions HU100: si cada intento sortea su orden de preguntas
 */
@Schema(description = "Un contenido compuesto por el profesor, sin sus preguntas")
public record ContentSummaryResponse(

        @Schema(description = "Identificador del contenido", example = "c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d")
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "Suma de los puntajes de las preguntas: siempre 100,00 (CI-69)", example = "100.00")
        @JsonProperty("total_points")
        BigDecimal totalPoints,

        @Schema(description = "CI-73: DEFERRED si alguna pregunta la corrige un profesor, IMMEDIATE si no")
        @JsonProperty("correction")
        CorrectionMode correction,

        @Schema(description = "Cantidad de preguntas del contenido", example = "5")
        @JsonProperty("item_count")
        long itemCount,

        @Schema(description = "Instante en el que se compuso, en UTC")
        @JsonProperty("created_at")
        Instant createdAt,

        @Schema(description = "HU71: escala en la que el profesor carga y lee las notas, 10 o 100. Solo de presentacion: "
                + "el puntaje total sigue siendo 100,00",
                example = "10")
        @JsonProperty("grade_scale")
        int gradeScale,

        @Schema(description = "HU78: STANDARD para un cuestionario comun, WIZARD para el cuestionario del mago",
                example = "STANDARD")
        @JsonProperty("quiz_mode")
        QuizMode quizMode,

        @Schema(description = "HU74: CLASSIC o ARCADE. Solo de presentacion", example = "CLASSIC")
        @JsonProperty("presentation_mode")
        PresentationMode presentationMode,

        @Schema(description = "HU74: FREE si el alumno puede cambiar respuestas, FORWARD_ONLY si solo puede avanzar",
                example = "FREE")
        NavigationMode navigation,

        @Schema(description = "HU74: forma del nivel del arcade, WALKWAY o TOWER", example = "WALKWAY")
        @JsonProperty("level_kind")
        LevelKind levelKind,

        @Schema(description = "HU100: true si cada intento sortea su propio orden de preguntas, false si el alumno ve "
                + "el orden del profesor", example = "false")
        @JsonProperty("shuffle_questions")
        boolean shuffleQuestions) {
}
