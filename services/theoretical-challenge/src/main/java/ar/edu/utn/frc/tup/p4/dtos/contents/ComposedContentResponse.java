package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Lo que devuelve una composicion exitosa (HU14, CA1).
 *
 * <p>Es la ficha que despues le llega al G09: con el {@code content_id} arma el
 * desafio y con la {@code correction} sabe que mostrarle al alumno al entregar
 * (CI-73). Los nombres del JSON son los del contrato.</p>
 *
 * @param contentId        el contenido creado
 * @param totalPoints      la suma de los puntajes de sus preguntas
 * @param correction       el modo que exigen sus preguntas, calculado por el servicio
 * @param gradeScale       HU71: la escala que eligio el profesor, 10 o 100
 * @param quizMode         HU78: si es un cuestionario comun o del mago
 * @param presentationMode HU74: como lo ve el alumno, CLASSIC o ARCADE
 * @param navigation       HU74: si el alumno puede volver sobre sus respuestas o solo avanzar
 * @param levelKind        HU74: la forma del nivel del arcade
 */
@Schema(description = "El contenido compuesto")
public record ComposedContentResponse(

        @Schema(description = "Identificador del contenido", example = "c2d47e1a-5b3f-4a8e-b1c9-0e2f3a4b5c6d")
        @JsonProperty("content_id")
        UUID contentId,

        @Schema(description = "Suma de los puntajes de las preguntas: siempre 100,00 (CI-69)",
                example = "100.00")
        @JsonProperty("total_points")
        BigDecimal totalPoints,

        @Schema(description = "CI-73: DEFERRED si alguna pregunta la corrige un profesor, IMMEDIATE si no")
        @JsonProperty("correction")
        CorrectionMode correction,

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
        LevelKind levelKind) {
}
