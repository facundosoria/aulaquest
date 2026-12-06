package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Payload of {@code CHALLENGE_COMPLETED} (challenges.events, T03). Source:
 * {@code contratos-kafka} v8 §4.1.
 *
 * @param idAttempt attempt id (id_attempt)
 * @param challengeId challenge id (challenge_id)
 * @param idUser user/student id (id_user)
 * @param idCourse course id (id_course)
 * @param resultado outcome (e.g. "APROBADO")
 * @param tiempoResolucionSegundos time to resolve, in seconds
 * @param intentosRealizados attempts made so far
 * @param usoTutorIa whether the AI tutor was used
 * @param cantidadConsultasIa AI tutor queries made
 * @param xpGanada XP awarded
 * @param resources resources map (e.g. xp, lives)
 * @param result result map
 * @param parametrosAplicados snapshot of the parameters frozen at open time
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChallengeCompletedPayload(
        @JsonProperty("id_attempt")
        @JsonAlias({"intento_id", "attempt_id"})
        String idAttempt,

        @JsonProperty("challenge_id")
        @JsonAlias({"desafio_id"})
        String challengeId,

        @JsonProperty("id_user")
        @JsonAlias({"student_id", "user_id"})
        String idUser,

        @JsonProperty("id_course")
        @JsonAlias({"course_id"})
        String idCourse,

        @JsonProperty("resultado")
        @JsonAlias({"status"})
        String resultado,

        @JsonProperty("tiempo_resolucion_segundos")
        Integer tiempoResolucionSegundos,

        @JsonProperty("intentos_realizados")
        Integer intentosRealizados,

        @JsonProperty("uso_tutor_ia")
        Boolean usoTutorIa,

        @JsonProperty("cantidad_consultas_ia")
        Integer cantidadConsultasIa,

        @JsonProperty("xp_ganada")
        Integer xpGanada,

        @JsonProperty("resources")
        Map<String, Object> resources,

        @JsonProperty("result")
        Map<String, Object> result,

        @JsonProperty("parametros_aplicados")
        Map<String, Object> parametrosAplicados
) {
    /**
     * Resolves course identifier from id_course.
     *
     * @return course identifier
     */
    public String courseId() {
        return idCourse;
    }

    /**
     * Resolves student identifier from id_user.
     *
     * @return student identifier
     */
    public String studentId() {
        return idUser;
    }

    /**
     * Resolves challenge identifier from challenge_id.
     *
     * @return challenge identifier
     */
    public String desafioId() {
        return challengeId;
    }
}
