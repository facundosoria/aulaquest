package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.dtos.common.StrictIntegerDeserializer;
import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * El pedido de composicion de un contenido teorico (HU14).
 *
 * <p>No tiene campo {@code correction}, y es a proposito: el modo lo calcula el
 * servicio segun CI-73 (CA3). Si el cliente lo manda, Jackson lo descarta como
 * cualquier campo desconocido, y no hay forma de que llegue a la composicion.</p>
 *
 * @param challengeId el desafio del motor al que pertenece (HU64)
 * @param items las preguntas, al menos una
 * @param gradeScale HU71: 10 o 100; {@code null} es la escala por defecto, 100
 * @param quizMode HU78: {@code STANDARD} o {@code WIZARD}; {@code null} es un cuestionario comun
 * @param presentationMode HU74: como lo ve el alumno; {@code null} es CLASSIC
 * @param navigation HU74: si el alumno puede volver sobre sus respuestas; {@code null} es FREE
 * @param levelKind HU74: la forma del nivel del arcade; {@code null} es WALKWAY
 * @param courseCohortId HU51: la cohorte de Cursos del desafio; {@code null} si se compone sin curso
 * @param shuffleQuestions HU100: si cada intento sortea su orden de preguntas; {@code null} es false
 * @param drawRules bolsa de preguntas: las reglas de sorteo; {@code null} o vacia si todos reciben todas
 * @param showCorrection si el alumno ve la correccion al terminar; {@code null} es true
 */
@Schema(description = "Las preguntas del contenido. El modo de correccion no se envia: lo calcula el servicio")
public record ComposeContentRequest(

        @Schema(description = "HU64: el desafio del motor, tomado de la ruta de autoria",
                example = "8f14e45f-ceea-467a-9a36-dedd4b3b7e11")
        @NotNull(message = "falta el challenge_id del desafio")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @NotEmpty(message = "un contenido necesita al menos una pregunta")
        List<@NotNull(message = "hay una pregunta vacia") @Valid ContentItemRequest> items,

        @Schema(description = "HU71: escala en la que el profesor carga y lee las notas, 10 o 100 "
                + "(100 si no se envia). Es solo de presentacion: los puntajes se envian y se guardan "
                + "siempre sobre 100,00, y la nota al motor sigue saliendo de 0 a 100",
                example = "10", defaultValue = "100")
        @JsonProperty("grade_scale")
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        Integer gradeScale,

        @Schema(description = "HU78: STANDARD para un cuestionario comun o WIZARD para el cuestionario del mago "
                + "(STANDARD si no se envia). El modo mago solo admite opcion multiple con 4 opciones o mas, "
                + "una sola correcta y sin penalizacion",
                example = "WIZARD", defaultValue = "STANDARD", allowableValues = {"STANDARD", "WIZARD"})
        @JsonProperty("quiz_mode")
        String quizMode,

        @Schema(description = "HU74: como lo ve el alumno: CLASSIC o ARCADE (CLASSIC si no se envia). "
                + "Es solo de presentacion y no cambia la correccion ni la nota. Con quiz_mode WIZARD no se admite "
                + "ARCADE: responde 422 con presentation_mode: content.wizard.arcade_not_allowed", example = "ARCADE",
                defaultValue = "CLASSIC")
        @JsonProperty("presentation_mode")
        PresentationMode presentationMode,

        @Schema(description = "HU74: FREE si el alumno puede cambiar sus respuestas, FORWARD_ONLY si solo puede "
                + "avanzar (FREE si no se envia). Vale en cualquier modo de presentacion", example = "FORWARD_ONLY",
                defaultValue = "FREE")
        @JsonProperty("navigation")
        NavigationMode navigation,

        @Schema(description = "HU74: forma del nivel del arcade, WALKWAY (pasarela) o TOWER (torre). El servicio "
                + "solo lo guarda; WALKWAY si no se envia", example = "TOWER", defaultValue = "WALKWAY")
        @JsonProperty("level_kind")
        LevelKind levelKind,

        @Schema(description = "HU51: la cohorte de Cursos (Tema 02) donde se publica el desafio, tomada del contexto "
                + "de la autoria. Opcional. Si viene, el profesor tiene que ser docente con escritura de esa cohorte "
                + "(403 course_cohort_id: content.course_cohort.not_member); recomponer el mismo desafio con otra "
                + "cohorte responde 409 course_cohort_id: content.course_cohort.mismatch. Sirve para que no se editen "
                + "las preguntas de un curso archivado (CI-54)", example = "786b5411-3abe-42a7-a49d-f42f64d6d001")
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,

        @Schema(description = "HU100: true si cada intento sortea su propio orden de preguntas, que queda guardado "
                + "con el intento; false si el alumno ve el orden de items (false si no se envia). No cambia la "
                + "correccion ni la nota", example = "true", defaultValue = "false")
        @JsonProperty("shuffle_questions")
        Boolean shuffleQuestions,

        @Schema(description = "Bolsa de preguntas: las reglas de sorteo. Cada intento recibe las preguntas fijas (sin "
                + "draw_rule) y, de cada regla, draw_count preguntas distintas al azar. Las preguntas de una regla "
                + "valen lo mismo, y fijas + draw_count x puntaje de cada regla suman 100. Vacia o ausente: todos "
                + "reciben todas las preguntas, como siempre. No se admite con quiz_mode WIZARD")
        @JsonProperty("draw_rules")
        List<@NotNull(message = "hay una regla vacia") @Valid DrawRuleRequest> drawRules,

        @Schema(description = "Obsoleto (HU74): se acepta y se guarda, pero ya no decide nada. Cuando el alumno ve "
                + "la correccion lo decide correction_release del desafio en el Motor (ON_PASS, AFTER_NODE_CLOSE o "
                + "NEVER)", example = "true", defaultValue = "true", deprecated = true)
        @JsonProperty("show_correction")
        Boolean showCorrection) {

    /**
     * Un pedido sin la cohorte de HU51 ni la opcion de HU100: todos los campos de antes, el contenido queda sin
     * curso y el alumno ve el orden con el que se compuso.
     *
     * @param challenge          el desafio del motor al que pertenece (HU64)
     * @param questions          las preguntas, al menos una
     * @param scale              HU71: 10 o 100; {@code null} es la escala por defecto
     * @param quiz               HU78: {@code STANDARD} o {@code WIZARD}; {@code null} es un cuestionario comun
     * @param presentationChoice HU74: como lo ve el alumno; {@code null} es CLASSIC
     * @param navigationChoice   HU74: si el alumno puede volver sobre sus respuestas; {@code null} es FREE
     * @param levelChoice        HU74: la forma del nivel del arcade; {@code null} es WALKWAY
     */
    public ComposeContentRequest(final UUID challenge, final List<ContentItemRequest> questions,
                                 final Integer scale, final String quiz, final PresentationMode presentationChoice,
                                 final NavigationMode navigationChoice, final LevelKind levelChoice) {
        this(challenge, questions, scale, quiz, presentationChoice, navigationChoice, levelChoice, null, null, null, null);
    }

    /**
     * Un pedido sin escala de nota: el contenido queda con la escala por defecto (HU71).
     *
     * @param challenge el desafio del motor al que pertenece (HU64)
     * @param questions las preguntas, al menos una
     */
    public ComposeContentRequest(final UUID challenge, final List<ContentItemRequest> questions) {
        this(challenge, questions, null, null, null, null, null);
    }

    /**
     * Un pedido sin modo: el contenido queda como cuestionario comun (HU78).
     *
     * @param challenge el desafio del motor al que pertenece (HU64)
     * @param questions las preguntas, al menos una
     * @param scale     HU71: 10 o 100; {@code null} es la escala por defecto, 100
     */
    public ComposeContentRequest(final UUID challenge, final List<ContentItemRequest> questions,
                                 final Integer scale) {
        this(challenge, questions, scale, null, null, null, null);
    }

    /**
     * Un pedido con el cuestionario comun y los modos de HU74 elegidos.
     *
     * @param challenge    el desafio del motor al que pertenece (HU64)
     * @param questions    las preguntas, al menos una
     * @param scale        HU71: 10 o 100; {@code null} es la escala por defecto
     * @param presentationChoice HU74: como lo ve el alumno; {@code null} es CLASSIC
     * @param navigationChoice   HU74: si el alumno puede volver sobre sus respuestas; {@code null} es FREE
     * @param levelChoice        HU74: la forma del nivel del arcade; {@code null} es WALKWAY
     */
    public ComposeContentRequest(final UUID challenge, final List<ContentItemRequest> questions,
                                 final Integer scale, final PresentationMode presentationChoice,
                                 final NavigationMode navigationChoice, final LevelKind levelChoice) {
        this(challenge, questions, scale, null, presentationChoice, navigationChoice, levelChoice);
    }

    /**
     * Un pedido con el modo de HU78 y sin los modos de HU74: el contenido queda clasico, libre y en pasarela.
     *
     * @param challenge el desafio del motor al que pertenece (HU64)
     * @param questions las preguntas, al menos una
     * @param scale     HU71: 10 o 100; {@code null} es la escala por defecto
     * @param quiz      HU78: {@code STANDARD} o {@code WIZARD}; {@code null} es un cuestionario comun
     */
    public ComposeContentRequest(final UUID challenge, final List<ContentItemRequest> questions,
                                 final Integer scale, final String quiz) {
        this(challenge, questions, scale, quiz, null, null, null);
    }

    /**
     * HU74: el modo pedido, o {@link PresentationMode#CLASSIC} si no vino.
     *
     * @return el modo con el que se guarda el contenido
     */
    @JsonIgnore
    public PresentationMode presentationModeOrDefault() {
        return presentationMode == null ? PresentationMode.CLASSIC : presentationMode;
    }

    /**
     * HU74: la navegacion pedida, o {@link NavigationMode#FREE} si no vino.
     *
     * @return la navegacion con la que se guarda el contenido
     */
    @JsonIgnore
    public NavigationMode navigationOrDefault() {
        return navigation == null ? NavigationMode.FREE : navigation;
    }

    /**
     * HU74: la forma del nivel pedida, o {@link LevelKind#WALKWAY} si no vino.
     *
     * @return la forma del nivel con la que se guarda el contenido
     */
    @JsonIgnore
    public LevelKind levelKindOrDefault() {
        return levelKind == null ? LevelKind.WALKWAY : levelKind;
    }

    /**
     * HU100: si se pidio el orden aleatorio; {@code false} si no vino.
     *
     * @return si cada intento sortea su orden de preguntas
     */
    @JsonIgnore
    public boolean shuffleQuestionsOrDefault() {
        return Boolean.TRUE.equals(shuffleQuestions);
    }

    /**
     * El valor obsoleto de {@code show_correction}: el pedido, o {@code true} si no vino. HU74: se guarda para no
     * romper a los clientes que lo mandan, pero ninguna decision del alumno lo lee; manda {@code correction_release}
     * del desafio en el Motor.
     *
     * @return el valor a guardar en la columna
     */
    @JsonIgnore
    public boolean showCorrectionOrDefault() {
        return showCorrection == null || showCorrection;
    }

    /**
     * Bolsa de preguntas: las reglas pedidas, o ninguna.
     *
     * @return las reglas de sorteo; vacia si todos reciben todas las preguntas
     */
    @JsonIgnore
    public List<DrawRuleRequest> drawRulesOrEmpty() {
        return drawRules == null ? List.of() : drawRules;
    }

    /**
     * Dos preguntas en la misma posicion dejan el orden sin definir.
     *
     * @return {@code true} si ninguna posicion se repite
     */
    @JsonIgnore
    @AssertTrue(message = "hay dos preguntas con el mismo orden")
    public boolean isOrderUnique() {
        return distinct(ContentItemRequest::order);
    }

    /**
     * La misma version dos veces en un contenido se contaria dos veces en el puntaje.
     *
     * @return {@code true} si ninguna version se repite
     */
    @JsonIgnore
    @AssertTrue(message = "hay una pregunta incluida dos veces")
    public boolean isEachItemOnce() {
        return distinct(ContentItemRequest::itemVersionId);
    }

    // Lo que falte o sea nulo ya lo reportan las otras validaciones: aca solo se
    // mira que lo que vino no se repita.
    private boolean distinct(final Function<ContentItemRequest, ?> field) {
        if (items == null) {
            return true;
        }
        final List<?> values = items.stream()
                .filter(Objects::nonNull)
                .map(field)
                .filter(Objects::nonNull)
                .toList();
        return values.stream().distinct().count() == values.size();
    }
}
