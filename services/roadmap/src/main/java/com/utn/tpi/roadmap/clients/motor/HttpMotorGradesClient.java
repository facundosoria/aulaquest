package com.utn.tpi.roadmap.clients.motor;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cliente HTTP de las notas de una cohorte en el Motor:
 * {@code POST /api/engine-challenge/courses/{courseId}/grades} con el alcance en
 * el body (tpi-engine-challenge#525). Va por el Gateway con el token técnico de
 * Roadmap, audience {@code engine-challenge-service} y scope
 * {@code grades.roster.read}. La organización de la request se envía además
 * como query {@code organization_id}, requerido para llamadas de servicio.
 * Cualquier falla HTTP se informa como
 * {@link MotorGradesUnavailableException}: el ranking decide qué hacer.
 */
@SuppressWarnings("PMD.CommentSize")
public final class HttpMotorGradesClient implements MotorGradesClient {

    /** Cliente REST ya configurado con base, timeout y resiliencia. */
    private final RestClient restClient;

    /** Audience del token del Motor. */
    private final String audience;

    /** Ruta y scope de las notas. */
    private final MotorGradesProperties grades;

    /** Proveedor del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente. El builder llega con el timeout y la resiliencia del Motor.
     * @param clientBuilder constructor de {@link RestClient} ya configurado
     * @param motor base y audience del Motor
     * @param gradesProperties ruta y scope de las notas
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpMotorGradesClient(RestClient.Builder clientBuilder, MotorCatalogProperties motor,
                                 MotorGradesProperties gradesProperties,
                                 TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.baseUrl(motor.baseUrl()).build();
        this.audience = motor.tokenAudience();
        this.grades = gradesProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public Map<UUID, MotorGrade> gradesOf(UUID courseCohortId, List<UUID> challengeIds,
                                          List<UUID> mandatoryChallengeIds) {
        if (challengeIds.size() > MAX_CHALLENGES) {
            throw new MotorGradesUnavailableException("El ámbito tiene " + challengeIds.size()
                    + " desafíos y el Motor acepta " + MAX_CHALLENGES + " por consulta");
        }
        String accessToken = technicalToken();
        GradesResponse response;
        try {
            response = restClient.post()
                    .uri(grades.path() + "?organization_id={organizationId}",
                            courseCohortId, OrganizationContext.requireCurrent())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(new GradesRequest(challengeIds, mandatoryChallengeIds))
                    .retrieve()
                    .body(GradesResponse.class);
        } catch (RestClientException exception) {
            throw new MotorGradesUnavailableException(
                    "El Motor no respondió las notas de la cohorte " + courseCohortId, exception);
        }
        if (response == null || response.content() == null) {
            return Map.of();
        }
        return response.content().stream()
                .filter(item -> item != null && item.studentId() != null)
                .map(GradeItem::toGrade)
                .collect(Collectors.toMap(MotorGrade::studentId, Function.identity(), (first, second) -> first));
    }

    private String technicalToken() {
        try {
            String token = tokenProvider.accessToken(new TechnicalTokenTarget(audience, grades.scope()));
            if (token == null || token.isBlank()) {
                throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
            }
            return token;
        } catch (TechnicalTokenUnavailableException | IllegalArgumentException exception) {
            throw new MotorGradesUnavailableException("No hay token para leer las notas del Motor", exception);
        }
    }

    /**
     * Alcance de la consulta: los desafíos del ámbito del ranking. Sin
     * {@code student_ids}: el Motor responde por todos los que tienen intentos.
     * @param challengeIds desafíos del ámbito
     * @param mandatoryChallengeIds obligatorios entre ellos
     */
    private record GradesRequest(@JsonProperty("challenge_ids") List<UUID> challengeIds,
                                 @JsonProperty("mandatory_challenge_ids") List<UUID> mandatoryChallengeIds) {
    }

    /**
     * Respuesta del Motor ({@code CourseGradesResponse}); solo lo que usa el ranking.
     * @param content una fila por alumno
     */
    private record GradesResponse(@JsonProperty("content") List<GradeItem> content) {
    }

    /**
     * Fila de un alumno ({@code CourseGradeResponse}).
     * @param studentId alumno
     * @param finalScore nota final, null si nada cuenta
     * @param pendingCorrection intentos esperando corrección
     */
    private record GradeItem(@JsonProperty("student_id") UUID studentId,
                             @JsonProperty("final_score") BigDecimal finalScore,
                             @JsonProperty("pending_correction") Integer pendingCorrection) {

        private MotorGrade toGrade() {
            return new MotorGrade(studentId, finalScore, pendingCorrection == null ? 0 : pendingCorrection);
        }
    }
}
