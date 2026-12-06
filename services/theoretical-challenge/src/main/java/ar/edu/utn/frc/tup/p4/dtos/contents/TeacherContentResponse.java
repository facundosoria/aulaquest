package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * HU15: vista del profesor dueno; nunca incluye borradores de alumnos.
 * @param contentId contenido solicitado
 * @param gradeScale HU71: la escala en la que el profesor carga los puntajes, 10 o 100
 * @param quizMode HU78: si es un cuestionario comun o del mago
 * @param questions preguntas con sus claves
 * @param presentationMode HU74: como lo ve el alumno
 * @param navigation HU74: si el alumno puede volver sobre sus respuestas o solo avanzar
 * @param levelKind HU74: la forma del nivel del arcade
 * @param shuffleQuestions HU100: si cada intento sortea su orden de preguntas
 * @param showCorrection si el alumno ve la correccion de cada pregunta al terminar el intento
 * @param drawRules bolsa de preguntas: las reglas de sorteo; ausente si todas las preguntas son fijas
 */
public record TeacherContentResponse(@JsonProperty("content_id") UUID contentId,
                                     @Schema(description = "HU71: escala en la que el profesor carga y lee las notas, 10 o 100. "
                                             + "Solo de presentacion: "
                                             + "los puntajes de las preguntas siguen sobre 100",
                                             example = "10")
                                     @JsonProperty("grade_scale") int gradeScale,
                                     @Schema(description = "HU78: STANDARD para un cuestionario comun, WIZARD para el "
                                             + "cuestionario del mago", example = "STANDARD")
                                     @JsonProperty("quiz_mode") QuizMode quizMode,
                                     List<Question> questions,
                                     @Schema(description = "HU74: CLASSIC o ARCADE. Solo de presentacion")
                                     @JsonProperty("presentation_mode") PresentationMode presentationMode,
                                     @Schema(description = "HU74: FREE si el alumno puede cambiar respuestas, "
                                             + "FORWARD_ONLY si solo puede avanzar",
                                             example = "FREE")
                                     @JsonProperty("navigation") NavigationMode navigation,
                                     @Schema(description = "HU74: forma del nivel del arcade, WALKWAY o TOWER", example = "WALKWAY")
                                     @JsonProperty("level_kind") LevelKind levelKind,
                                     @Schema(description = "HU100: true si cada intento sortea su propio orden de "
                                             + "preguntas, false si el alumno ve el de questions", example = "false")
                                     @JsonProperty("shuffle_questions") boolean shuffleQuestions,
                                     @Schema(description = "Obsoleto (HU74): el valor guardado, que ya no decide "
                                             + "nada. Lo decide correction_release del desafio en el Motor",
                                             example = "true", deprecated = true)
                                     @JsonProperty("show_correction") boolean showCorrection,
                                     @Schema(description = "Bolsa de preguntas: cada regla sortea draw_count de las "
                                             + "preguntas que la nombran en draw_rule. Ausente si todas son fijas. Es "
                                             + "la misma forma que draw_rules de la composicion")
                                     @JsonProperty("draw_rules") @JsonInclude(JsonInclude.Include.NON_EMPTY)
                                     List<DrawRuleRequest> drawRules) {

    /**
     * Un contenido con los valores por defecto de HU74 y HU100: cuestionario comun, clasico, libre, pasarela y
     * con el orden del profesor.
     *
     * @param content contenido solicitado
     * @param scale   HU71: la escala del contenido
     * @param keyed   preguntas con sus claves
     */
    public TeacherContentResponse(final UUID content, final int scale, final List<Question> keyed) {
        this(content, scale, QuizMode.STANDARD, keyed, PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY,
                false, true, List.of());
    }

    /**
     * Proyeccion autorizada de una pregunta del profesor.
     * @param itemVersionId version presentada
     * @param statement enunciado
     * @param type tipo de pregunta
     * @param points puntaje
     * @param payload datos de la pregunta
     * @param criterion clave de correccion
     * @param itemId la copia a la que pertenece la version; solo la lectura para editar lo informa
     * @param drawRule bolsa de preguntas: la regla a la que pertenece, o null si es fija
     */
    @Schema(name = "TeacherContentQuestion")
    public record Question(@JsonProperty("item_version_id") Long itemVersionId, String statement, String type, BigDecimal points,
                           @Schema(implementation = Object.class, description = "Datos de la pregunta en JSON") JsonNode payload,
                           @Schema(implementation = Object.class, description = "Clave de correccion en JSON")
                           @JsonProperty("criterion") JsonNode criterion,
                           @Schema(description = "Solo en la lectura para editar: la pregunta (la copia) a la que "
                                   + "pertenece la version, para poder editarla. Ausente en el resto de las vistas",
                                   example = "42")
                           @JsonProperty("item_id") @JsonInclude(JsonInclude.Include.NON_NULL) Long itemId,
                           @Schema(description = "Bolsa de preguntas: el numero de la regla de draw_rules a la que "
                                   + "pertenece. Ausente si la pregunta es fija", example = "1")
                           @JsonProperty("draw_rule") @JsonInclude(JsonInclude.Include.NON_NULL) Integer drawRule) {

        /**
         * Una pregunta fija, con el id de su copia.
         *
         * @param version   la version de la pregunta
         * @param text      el enunciado
         * @param kind      el tipo
         * @param score     el puntaje
         * @param data      los datos de la pregunta
         * @param answerKey la clave de correccion
         * @param copy      la copia a la que pertenece la version, o null
         */
        public Question(final Long version, final String text, final String kind, final BigDecimal score,
                        final JsonNode data, final JsonNode answerKey, final Long copy) {
            this(version, text, kind, score, data, answerKey, copy, null);
        }

        /**
         * Una pregunta sin el id de su copia, como la arman las vistas que no sirven para editar.
         *
         * @param version   la version de la pregunta
         * @param text      el enunciado
         * @param kind      el tipo
         * @param score     el puntaje
         * @param data      los datos de la pregunta
         * @param answerKey la clave de correccion
         */
        public Question(final Long version, final String text, final String kind, final BigDecimal score,
                        final JsonNode data, final JsonNode answerKey) {
            this(version, text, kind, score, data, answerKey, null);
        }
    }
}
