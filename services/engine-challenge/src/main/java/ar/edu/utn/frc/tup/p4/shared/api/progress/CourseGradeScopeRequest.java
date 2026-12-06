package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Scope of a course grade read sent in the request body instead of the query string.
 *
 * <p>A commission with a few dozen challenges already builds a URL longer than the Gateway accepts
 * (414 URI Too Long), so the course grade views also accept their scope as JSON. Every field is
 * optional and means exactly what the query parameter of the same name means.
 *
 * @param studentIds students to answer for, empty for the students with attempts
 * @param challengeIds challenges to consider, empty for the challenges attempted
 * @param mandatoryChallengeIds mandatory challenges, empty when the caller cannot report them
 * @param rule aggregation rule, null for the configured default
 * @param approvalThreshold course threshold from 0 to 100, null for the configured default
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Alcance de una consulta de notas enviado en el cuerpo")
public record CourseGradeScopeRequest(
        @JsonProperty("student_ids")
        @Size(max = CourseGradeScopeRequest.MAX_SCOPE_IDS)
        @Schema(description = "Alumnos a incluir; vacio para los alumnos con intentos")
        List<UUID> studentIds,

        @JsonProperty("challenge_ids")
        @Size(max = CourseGradeScopeRequest.MAX_SCOPE_IDS)
        @Schema(description = "Desafios a incluir; vacio para los desafios intentados")
        List<UUID> challengeIds,

        @JsonProperty("mandatory_challenge_ids")
        @Size(max = CourseGradeScopeRequest.MAX_SCOPE_IDS)
        @Schema(description = "Desafios obligatorios de la comision")
        List<UUID> mandatoryChallengeIds,

        @Schema(description = "Regla de agregacion; por defecto la configurada")
        CourseGradeRule rule,

        @JsonProperty("approval_threshold")
        @Min(CourseGradeScopeRequest.MIN_THRESHOLD)
        @Max(CourseGradeScopeRequest.MAX_THRESHOLD)
        @Schema(description = "Nota minima de aprobacion del curso, de 0 a 100")
        Integer approvalThreshold) {

    /** Longest student, challenge or mandatory-challenge list a request may carry, as in the query form. */
    public static final int MAX_SCOPE_IDS = 200;
    /** Lowest course threshold a caller may request. */
    public static final int MIN_THRESHOLD = 0;
    /** Highest course threshold a caller may request. */
    public static final int MAX_THRESHOLD = 100;
}
