package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParLevelCurve;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cliente HTTP de la configuración efectiva de una cohorte en Courses.
 * <p>Courses ya resolvió los overrides sobre los defaults globales. Roadmap solo
 * lee las claves que consume: PAR-01 (todas sus dificultades, incluidas las
 * custom), PAR-09, PAR-13 y PAR-20.</p>
 */
@Slf4j
public final class HttpCourseParametersClient implements CourseParametersClient {

    /** Clave de dificultades. */
    private static final String PAR_01 = "PAR-01";

    /** Clave de la curva de niveles. */
    private static final String PAR_09 = "PAR-09";

    /** Clave del tope de reintentos. */
    private static final String PAR_13 = "PAR-13";

    /** Clave del tiempo de resolución. */
    private static final String PAR_20 = "PAR-20";

    /** Dificultades base que PAR-01 siempre debe traer. */
    private static final List<String> BASE_DIFFICULTIES = List.of("easy", "medium", "hard");

    /** Tope de horas de PAR-20. */
    private static final int MAX_RESOLUTION_HOURS = 168;

    /** Parser Jackson 2 de la respuesta de Courses. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Cliente REST configurado. */
    private final RestClient restClient;

    /** Configuración externa. */
    private final CourseParametersProperties properties;

    /** Proveedor del token técnico. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient} con timeouts
     * @param parametersProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseParametersClient(RestClient.Builder clientBuilder,
                                      CourseParametersProperties parametersProperties,
                                      TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.build();
        this.properties = parametersProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public EffectiveCourseParameters forCourse(UUID courseCohortId) {
        String token;
        try {
            token = tokenProvider.requireToken(properties.tokenAudience(), properties.tokenScope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new CourseParametersUnavailableException(e);
        }
        JsonNode response;
        try {
            String body = restClient.get()
                    .uri(properties.baseUrl() + properties.path().replace("{courseCohortId}",
                            courseCohortId.toString())
                            + "?organization_id=" + OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                throw new CourseParametersUnavailableException("Courses devolvió una respuesta vacía");
            }
            response = MAPPER.readTree(body);
        } catch (RestClientException | JsonProcessingException e) {
            log.warn("Courses no respondió los parámetros efectivos de la cohorte {}: {}",
                    courseCohortId, e.getMessage());
            throw new CourseParametersUnavailableException(e);
        }
        if (response == null || !courseCohortId.toString().equals(response.path("course_cohort_id").asText())) {
            throw new CourseParametersUnavailableException("Courses devolvió otra cohorte o una respuesta vacía");
        }
        JsonNode parameters = response.path("parameters");
        if (!parameters.isObject()) {
            throw new CourseParametersUnavailableException("Courses no devolvió parameters");
        }
        return new EffectiveCourseParameters(
                courseCohortId,
                difficultyOptions(valueOf(parameters, PAR_01)),
                levelCurve(valueOf(parameters, PAR_09)),
                positiveInteger(valueOf(parameters, PAR_13), PAR_13),
                resolutionHours(valueOf(parameters, PAR_20)),
                true);
    }

    private static JsonNode valueOf(JsonNode parameters, String key) {
        JsonNode value = parameters.path(key).path("value");
        if (value.isMissingNode() || value.isNull()) {
            throw new CourseParametersUnavailableException("Courses no devolvió " + key);
        }
        return value;
    }

    private static Map<String, Integer> difficultyOptions(JsonNode value) {
        if (!value.isObject()) {
            throw new CourseParametersUnavailableException(PAR_01 + " no es un objeto");
        }
        Map<String, Integer> options = new LinkedHashMap<>();
        value.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isInt() || entry.getValue().asInt() < 0) {
                throw new CourseParametersUnavailableException(PAR_01 + "." + entry.getKey() + " inválido");
            }
            options.put(entry.getKey(), entry.getValue().asInt());
        });
        if (!options.keySet().containsAll(BASE_DIFFICULTIES)) {
            throw new CourseParametersUnavailableException(PAR_01 + " no trae las dificultades base");
        }
        return Map.copyOf(options);
    }

    private static List<ParLevel> levelCurve(JsonNode value) {
        return ParLevelCurve.parse(value);
    }

    private static Integer positiveInteger(JsonNode value, String key) {
        if (!value.isInt() || value.asInt() <= 0) {
            throw new CourseParametersUnavailableException(key + " debe ser positivo");
        }
        return value.asInt();
    }

    private static Integer resolutionHours(JsonNode value) {
        if (!value.isInt() || value.asInt() <= 0 || value.asInt() > MAX_RESOLUTION_HOURS) {
            throw new CourseParametersUnavailableException(PAR_20 + " debe estar entre 1 y 168 horas");
        }
        return value.asInt();
    }
}
