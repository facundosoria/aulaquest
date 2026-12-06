package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HU15: vista exclusiva del alumno, sin campo para la clave de correccion.
 * @param contentId contenido autorizado
 * @param gradeScale HU71: la escala en la que el alumno lee los puntajes, 10 o 100
 * @param quizMode HU78: si es un cuestionario comun o del mago
 * @param questions preguntas en el orden del alumno
 * @param draft borrador propio, o null cuando no existe
 * @param presentationMode HU74: como lo ve el alumno; no cambia la respuesta ni la nota
 * @param navigation HU74: si el alumno puede volver sobre sus respuestas o solo avanzar
 * @param levelKind HU74: la forma del nivel del arcade
 * @param closesAt HU102: el plazo del intento, o null sin limite de tiempo
 * @param serverTime HU102: la hora del servicio al armar la vista
 * @param onTimeLimit HU102: que hace el motor al vencer, o null
 * @param challengeId HU74: el desafio del motor del contenido; el front lo usa para pedir el mundo a Roadmap. Puede ser null
 */
public record StudentContentResponse(@JsonProperty("content_id") UUID contentId,
                                     @Schema(description = "HU71: escala en la que el profesor carga y lee las notas, 10 o 100. "
                                             + "Solo de presentacion: "
                                             + "los puntajes de las preguntas siguen sobre 100",
                                             example = "10")
                                     @JsonProperty("grade_scale") int gradeScale,
                                     @Schema(description = "HU78: STANDARD para un cuestionario comun, WIZARD para el "
                                             + "cuestionario del mago", example = "STANDARD")
                                     @JsonProperty("quiz_mode") QuizMode quizMode,
                                     List<Question> questions, Draft draft,
                                     @Schema(description = "HU74: CLASSIC o ARCADE. Solo de presentacion")
                                     @JsonProperty("presentation_mode") PresentationMode presentationMode,
                                     @Schema(description = "HU74: FREE si el alumno puede cambiar respuestas, "
                                             + "FORWARD_ONLY si solo puede avanzar",
                                             example = "FREE")
                                     @JsonProperty("navigation") NavigationMode navigation,
                                     @Schema(description = "HU74: forma del nivel del arcade, WALKWAY o TOWER", example = "WALKWAY")
                                     @JsonProperty("level_kind") LevelKind levelKind,
                                     @Schema(description = "HU102: plazo del intento que mando el motor, en UTC; null si no "
                                             + "tiene limite de tiempo. Despues de el no se guarda y la vista queda de solo "
                                             + "lectura", example = "2026-10-16T18:30:00.123456Z")
                                     @JsonProperty("closes_at") Instant closesAt,
                                     @Schema(description = "HU102: la hora de este servicio al armar la vista, para que el "
                                             + "timer del front cuente con ella y no con el reloj del equipo",
                                             example = "2026-10-16T18:00:00.000001Z")
                                     @JsonProperty("server_time") Instant serverTime,
                                     @Schema(description = "HU102: que hace el motor al vencer el plazo (SUBMIT, MARK_LATE o "
                                             + "CLOSE); null si no lo mando", example = "SUBMIT")
                                     @JsonProperty("on_time_limit") OnTimeLimit onTimeLimit,
                                     @Schema(description = "HU74: id del desafio del motor al que pertenece el contenido, "
                                             + "para pedir el mundo del arcade a Roadmap. Puede ser null si el contenido no tiene desafio",
                                             example = "3f2b8c4e-6a1d-4e7f-9b2a-1c5d8e9f0a12", nullable = true)
                                     @JsonProperty("challenge_id") UUID challengeId) {

    /**
     * Un contenido con los valores por defecto de HU74: cuestionario comun, clasico, libre y pasarela, sin desafio.
     *
     * @param content    contenido autorizado
     * @param scale      HU71: la escala del contenido
     * @param ordered    preguntas en el orden del alumno
     * @param savedDraft borrador propio, o null
     */
    public StudentContentResponse(final UUID content, final int scale, final List<Question> ordered,
                                  final Draft savedDraft) {
        this(content, scale, QuizMode.STANDARD, ordered, savedDraft,
                PresentationMode.CLASSIC, NavigationMode.FREE, LevelKind.WALKWAY, null, null, null, null);
    }

    /**
     * CI-53: estampa de la version que el alumno debe devolver al guardar.
     * @param itemVersionId version mostrada
     * @param statement enunciado
     * @param type tipo de pregunta
     * @param points puntaje
     * @param payload datos visibles sin claves de correccion anidadas
     */
    @Schema(name = "StudentContentQuestion")
    public record Question(@JsonProperty("item_version_id") Long itemVersionId, String statement, String type, BigDecimal points,
                           @Schema(implementation = Object.class, description = "JSON visible sin criterio") JsonNode payload) {
    }

    /**
     * HU47 y CI-76: respuestas parciales con la marca temporal del ultimo guardado.
     * @param answers respuestas propias
     * @param savedAt instante del guardado
     */
    public record Draft(List<Answer> answers, @JsonProperty("saved_at") Instant savedAt) {
    }

    /**
     * CI-53: conserva la version vista, no la ultima version del banco. Al guardar
     * se acepta tambien {@code item_version_id}, que es lo que manda el front.
     * @param itemVersionId version contestada
     * @param response respuesta parcial
     */
    @Schema(name = "StudentDraftAnswer")
    public record Answer(@JsonProperty("item_version_id")
                         @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long itemVersionId,
                         @Schema(implementation = Object.class, description = "Respuesta parcial en JSON") JsonNode response) {
    }
}
