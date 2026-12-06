package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cuerpo de {@code POST /api/challenge}. {@code type} y {@code difficulty}
 * viajan como texto: se validan contra el enum en el servicio para poder
 * indicar el campo exacto que falló (G09-HU05, CA2).
 *
 * <p>El desafío no define fechas: la apertura y el cierre de los intentos viven
 * en el nodo de Roadmap que lo contiene (#269) y el motor los consulta en cada
 * apertura.
 *
 * @param title             título del desafío
 * @param description       consigna del desafío
 * @param type              THEORETICAL o PRACTICAL
 * @param difficulty        BASIC, MEDIUM o ADVANCED
 * @param retries           reintentos permitidos (0 a PAR-13)
 * @param approvalThreshold umbral de aprobación (0 a {@code settings.max_score}, 100 si no se configura)
 * @param settings          configuración opcional del desafío; lo que no venga toma su valor por defecto (G09-HU37)
 * @param courseCohortId    optional course cohort that owns the challenge; the author must be its PROFESSOR or GESTOR
 * @param autoPublish       optional; false keeps the draft until its author publishes it by hand, absent means true
 * @param ideTutorial       optional; true marks the practical IDE tutorial, which never grants rewards (absent means false)
 */
// PMD CommentSize choca con Checkstyle, que exige un @param por campo.
// Se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCreateRequest(
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "title must not exceed {max} characters")
        String title,
        @Size(max = ChallengeTextLimits.DESCRIPTION_MAX_LENGTH,
                message = "description must not exceed {max} characters")
        String description,
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "type must not exceed {max} characters")
        String type,
        @NotBlank
        @Size(max = ChallengeTextLimits.MAX_LENGTH, message = "difficulty must not exceed {max} characters")
        String difficulty,
        @NotNull
        Integer retries,
        @NotNull
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        ChallengeSettingsBody settings,
        @JsonProperty("course_cohort_id")
        String courseCohortId,
        @JsonProperty("auto_publish")
        Boolean autoPublish,
        @JsonProperty("ide_tutorial")
        Boolean ideTutorial) {

    /** Resolves the optional choice; an absent value keeps the automatic publication.
     * @return false only when the client explicitly asked to keep the draft
     */
    public boolean autoPublishOrDefault() {
        return !Boolean.FALSE.equals(autoPublish);
    }

    /** Resolves the optional tutorial mark.
     * @return true only when the client explicitly marked the challenge as the IDE tutorial
     */
    public boolean ideTutorialOrDefault() {
        return Boolean.TRUE.equals(ideTutorial);
    }
}
