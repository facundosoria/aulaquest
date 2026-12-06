package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Cliente HTTP de las restricciones de sección y de actividad de Courses, por
 * el Gateway y con token técnico de servicio (HU-44, T-44.1/T-44.3; acta
 * T-10.1 §3.4 y §3.4.1). Courses las expone por objetivo: una llamada por cada
 * uno. Una respuesta que no cumple el contrato nunca se toma como "sin
 * restricción".
 */
@Slf4j
public final class HttpCourseRestrictionsClient implements CourseRestrictionsClient {

    /** Tipo de condición que limita una sección a una comisión. */
    private static final String GROUP_CONDITION = "GROUP";

    /** Tipo de condición que limita una sección a una ventana de fechas. */
    private static final String DATE_CONDITION = "DATE";

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final CourseRestrictionsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Zona con la que se normalizan e interpretan las condiciones {@code DATE}. */
    private final ZoneId zone;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param restrictionsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseRestrictionsClient(RestClient.Builder clientBuilder,
                                        CourseRestrictionsProperties restrictionsProperties,
                                        TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.build();
        this.properties = restrictionsProperties;
        this.tokenProvider = technicalTokenProvider;
        this.zone = restrictionsProperties.zone();
    }

    @Override
    public Map<UUID, SectionGroupRestriction> restrictionsOf(Collection<UUID> courseSectionIds) {
        return restrictionsOf(courseSectionIds, properties.path());
    }

    @Override
    public Map<UUID, SectionGroupRestriction> restrictionsOfActivities(Collection<UUID> courseActivityIds) {
        return restrictionsOf(courseActivityIds, properties.activitiesPath());
    }

    /**
     * Lee las restricciones de un mismo tipo de objetivo (sección o actividad),
     * una llamada por objetivo.
     * @param courseTargetIds secciones o actividades de Courses
     * @param path path de Courses con un único place holder de objetivo
     * @return restricción por objetivo
     */
    private Map<UUID, SectionGroupRestriction> restrictionsOf(Collection<UUID> courseTargetIds, String path) {
        List<UUID> requested = courseTargetIds == null ? List.of() : new LinkedHashSet<>(courseTargetIds).stream()
                .filter(Objects::nonNull)
                .toList();
        if (requested.isEmpty()) {
            return Map.of();
        }
        String accessToken = technicalToken();
        Map<UUID, SectionGroupRestriction> restrictions = new LinkedHashMap<>();
        for (UUID courseTargetId : requested) {
            fetch(courseTargetId, path, accessToken)
                    .ifPresent(restriction -> restrictions.put(courseTargetId, restriction));
        }
        return Collections.unmodifiableMap(restrictions);
    }

    /**
     * Lee la restricción de una sección o actividad.
     * @param courseTargetId sección o actividad de Courses
     * @param path path de Courses con el place holder del objetivo
     * @param accessToken token técnico ya emitido
     * @return la restricción; vacío si Courses no encontró el objetivo (404)
     */
    private Optional<SectionGroupRestriction> fetch(UUID courseTargetId, String path, String accessToken) {
        Configuration response;
        try {
            response = restClient.get()
                    .uri(properties.baseUrl() + path + "?organization_id={organizationId}",
                            courseTargetId, OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(Configuration.class);
        } catch (HttpClientErrorException.NotFound e) {
            // Inexistente o inactiva en Courses: no se sabe si estaba
            // restringida, así que no se inventa una.
            log.warn("Courses no encontró el objetivo {}: queda sin resolver", courseTargetId);
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("Courses no respondió las restricciones del objetivo {}: {}",
                    courseTargetId, e.getMessage());
            throw new RestrictionsUnavailableException(e);
        }
        return Optional.of(toRestriction(response, courseTargetId));
    }

    /**
     * Reduce la configuración de Courses al operador, sus comisiones y sus
     * ventanas {@code DATE}. {@code SECTION_COMPLETED} se ignora: el gate no lo
     * evalúa.
     * @param response configuración devuelta por Courses
     * @param courseTargetId sección o actividad consultada
     * @return la restricción evaluable por el gate
     */
    private SectionGroupRestriction toRestriction(Configuration response, UUID courseTargetId) {
        if (response == null || response.conditions() == null) {
            throw invalidResponse("Courses devolvió las restricciones sin condiciones", courseTargetId);
        }
        List<UUID> groupIds = new ArrayList<>();
        List<SectionGroupRestriction.DateWindow> dateWindows = new ArrayList<>();
        for (Condition condition : response.conditions()) {
            if (condition == null) {
                continue;
            }
            if (GROUP_CONDITION.equalsIgnoreCase(condition.type())) {
                if (condition.cohortGroupId() == null) {
                    throw invalidResponse("Courses devolvió una condición GROUP sin comisión", courseTargetId);
                }
                groupIds.add(condition.cohortGroupId());
            } else if (DATE_CONDITION.equalsIgnoreCase(condition.type())) {
                dateWindows.add(dateWindow(condition, courseTargetId));
            }
        }
        SectionGroupRestriction.Operator operator = "ANY".equalsIgnoreCase(response.operator())
                ? SectionGroupRestriction.Operator.ANY : SectionGroupRestriction.Operator.ALL;
        return new SectionGroupRestriction(operator, groupIds, dateWindows);
    }

    /**
     * Arma la ventana de una condición {@code DATE}. Un cierre con fecha sola
     * abarca ese día completo: el fin exclusivo se corre al día siguiente.
     * @param condition condición devuelta por Courses
     * @param courseTargetId objetivo consultado
     * @return la ventana, con los extremos presentes
     */
    private SectionGroupRestriction.DateWindow dateWindow(Condition condition, UUID courseTargetId) {
        LocalDateTime from = parseBound(condition.from(), courseTargetId, false);
        LocalDateTime until = parseBound(condition.until(), courseTargetId, true);
        if (from == null && until == null) {
            throw invalidResponse("Courses devolvió una condición DATE sin extremos", courseTargetId);
        }
        if (from != null && until != null && !from.isBefore(until)) {
            throw invalidResponse("Courses devolvió una condición DATE con una ventana vacía o invertida",
                    courseTargetId);
        }
        return new SectionGroupRestriction.DateWindow(from, until);
    }

    /**
     * Interpreta un extremo {@code DATE} (fecha-hora con o sin offset, o fecha sola).
     * @param raw valor de Courses; nulo o vacío = extremo abierto
     * @param courseTargetId objetivo consultado
     * @param closing true si el extremo es el cierre de la ventana
     * @return el extremo en {@link #zone}; null si está ausente
     */
    private LocalDateTime parseBound(String raw, UUID courseTargetId, boolean closing) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(raw);
        } catch (DateTimeParseException ignored) {
            // No es fecha-hora local; se prueba con offset y luego fecha sola.
        }
        try {
            return OffsetDateTime.parse(raw).atZoneSameInstant(zone).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // No es fecha-hora con offset; se prueba con fecha sola.
        }
        try {
            LocalDate date = LocalDate.parse(raw);
            return (closing ? date.plusDays(1) : date).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw invalidResponse("Courses devolvió una condición DATE con una fecha inválida", courseTargetId, e);
        }
    }

    /**
     * Informa una respuesta que no cumple el contrato como indisponibilidad.
     * @param message qué falló
     * @param courseTargetId sección o actividad consultada
     * @return el error a lanzar
     */
    private RestrictionsUnavailableException invalidResponse(String message, UUID courseTargetId) {
        log.warn("{} para el objetivo {}", message, courseTargetId);
        return new RestrictionsUnavailableException(new IllegalStateException(message));
    }

    /**
     * Informa una respuesta que no cumple el contrato como indisponibilidad,
     * conservando la causa.
     * @param message qué falló
     * @param courseTargetId sección o actividad consultada
     * @param cause causa original
     * @return el error a lanzar
     */
    private RestrictionsUnavailableException invalidResponse(String message, UUID courseTargetId, Throwable cause) {
        log.warn("{} para el objetivo {}", message, courseTargetId);
        return new RestrictionsUnavailableException(new IllegalStateException(message, cause));
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.tokenAudience(), properties.tokenScope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new RestrictionsUnavailableException(e);
        }
    }

    /**
     * Configuración de Courses ({@code SectionRestrictionConfiguration}); solo
     * lo que Roadmap usa. El wire (snake_case) se fija con {@code @JsonProperty}.
     * @param operator {@code ALL} o {@code ANY}
     * @param conditions condiciones de la sección
     */
    private record Configuration(@JsonProperty("operator") String operator,
                                 @JsonProperty("conditions") List<Condition> conditions) {
    }

    /**
     * Condición de Courses ({@code RestrictionCondition}).
     * @param type {@code DATE}, {@code GROUP} o {@code SECTION_COMPLETED}
     * @param cohortGroupId comisión; solo en condiciones {@code GROUP}
     * @param from apertura; solo en condiciones {@code DATE}
     * @param until cierre; solo en condiciones {@code DATE}
     */
    private record Condition(@JsonProperty("type") String type,
                             @JsonProperty("cohort_group_id") UUID cohortGroupId,
                             @JsonProperty("from") String from,
                             @JsonProperty("until") String until) {
    }
}
