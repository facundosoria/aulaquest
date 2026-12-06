package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.dtos.contents.DrawRuleRequest;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * HU89 - El contenido vigente de un desafio, como lo publica el motor en su marketplace: la
 * revision que congela al publicar y la vista previa que muestra a otros profesores.
 *
 * <p>Nunca trae la clave de correccion: ni el criterio ni nada que lo deje deducir (los ids de
 * opcion, o el orden cargado de ordenar y emparejar).</p>
 *
 * @param challengeId      el desafio del motor
 * @param contentId        el contenido vigente
 * @param sourceRevision   la revision de la definicion efectiva
 * @param totalPoints      la suma de los puntajes, siempre 100,00 (CI-69)
 * @param correction       como se corrige (CI-73)
 * @param gradeScale       la escala en la que el profesor lee las notas (HU71)
 * @param quizMode         cuestionario comun o del mago (HU78)
 * @param presentationMode como lo ve el alumno (HU74)
 * @param navigation       si el alumno puede volver sobre sus respuestas (HU74)
 * @param levelKind        la forma del nivel del arcade (HU74)
 * @param questions        las preguntas, en su orden
 * @param shuffleQuestions si cada intento mezcla las preguntas
 * @param drawRules        reglas de sorteo, iguales a las de la vista docente
 */
@Schema(description = "Contenido vigente de un desafio, sin la clave de correccion")
public record ContentDescriptorResponse(
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("content_id") UUID contentId,
        @Schema(description = "Revision que el motor congela al publicar y exige al copiar")
        @JsonProperty("source_revision") String sourceRevision,
        @JsonProperty("total_points") BigDecimal totalPoints,
        CorrectionMode correction,
        @JsonProperty("grade_scale") int gradeScale,
        @JsonProperty("quiz_mode") QuizMode quizMode,
        @JsonProperty("presentation_mode") PresentationMode presentationMode,
        NavigationMode navigation,
        @JsonProperty("level_kind") LevelKind levelKind,
        List<Question> questions,
        @JsonProperty("shuffle_questions") boolean shuffleQuestions,
        @JsonProperty("draw_rules") @JsonInclude(JsonInclude.Include.NON_EMPTY) List<DrawRuleRequest> drawRules) {

    /**
     * Una pregunta del contenido, como la veria un alumno.
     *
     * @param order     su posicion, desde 1
     * @param points    cuanto vale
     * @param type      su tipo
     * @param statement su enunciado
     * @param payload   lo visible, sin clave
     * @param drawRule  numero de regla, ausente para las preguntas fijas
     */
    @Schema(name = "ContentDescriptorQuestion")
    public record Question(Integer order, BigDecimal points, String type, String statement,
                           @Schema(implementation = Object.class, description = "JSON visible sin criterio")
                           JsonNode payload,
                           @JsonProperty("draw_rule") @JsonInclude(JsonInclude.Include.NON_NULL) Integer drawRule) {
    }
}
