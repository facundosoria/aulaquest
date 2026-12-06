package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cliente HTTP del material de Courses por lote, por el Gateway y con token
 * técnico de servicio (P-11.6). Una sola llamada para todas las secciones;
 * el material despublicado viaja como {@code NOT_AVAILABLE} sin URL.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpCoursesMaterialClient implements CoursesMaterialClient {

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final CoursesMaterialProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param materialProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCoursesMaterialClient(RestClient.Builder clientBuilder,
                                     CoursesMaterialProperties materialProperties,
                                     TechnicalTokenProvider technicalTokenProvider) {
        this.restClient = clientBuilder.build();
        this.properties = materialProperties;
        this.tokenProvider = technicalTokenProvider;
    }

    @Override
    public List<CourseMaterial> materialOf(UUID courseCohortId, Collection<UUID> sectionIds) {
        List<UUID> requested = sectionIds == null ? List.of() : new LinkedHashSet<>(sectionIds).stream()
                .filter(Objects::nonNull)
                .toList();
        if (requested.isEmpty()) {
            return List.of();
        }
        String joined = requested.stream().map(UUID::toString).collect(Collectors.joining(","));
        String accessToken = technicalToken(properties.tokenScope());
        Item[] response;
        try {
            response = restClient.get()
                    .uri(properties.baseUrl() + properties.path() + "?sectionIds=" + joined
                                    + "&organization_id={organizationId}",
                            courseCohortId, OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(Item[].class);
        } catch (HttpClientErrorException.NotFound e) {
            // La sección/cohorte no existe: no es una caída.
            throw new ApiException(HttpStatus.NOT_FOUND, e, "course.cohort-not-found", courseCohortId);
        } catch (RestClientException e) {
            log.warn("Courses no respondió el material de {} secciones: {}", joined, e.getMessage());
            throw new MaterialUnavailableException(e);
        }
        if (response == null) {
            return List.of();
        }
        // Cursos informa course_section_id por ítem (tpi-course#84); si faltara,
        // solo se conoce la sección cuando el lote fue de una sola.
        UUID onlySection = requested.size() == 1 ? requested.get(0) : null;
        return Arrays.stream(response).filter(Objects::nonNull)
                .map(item -> toMaterial(item, onlySection)).toList();
    }

    @Override
    public List<CourseMaterial> cohortMaterialOf(UUID courseCohortId) {
        Item[] response;
        try {
            response = restClient.get()
                    .uri(properties.baseUrl() + properties.cohortContentsPath()
                                    + "?organization_id={organizationId}",
                            courseCohortId, OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(technicalToken(properties.tokenScopeContents())))
                    .retrieve()
                    .body(Item[].class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, e, "course.cohort-not-found", courseCohortId);
        } catch (HttpClientErrorException.Forbidden e) {
            // El par audience/scope está bien emitido pero Courses no lo acepta:
            // falta el grant de contents o el scope no cubre el endpoint.
            log.error("Courses rechazó el token para leer los contenidos de la cohorte {}: {}",
                    courseCohortId, e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, e,
                    "courses.contents-scope-rejected", courseCohortId);
        } catch (RestClientException e) {
            log.warn("Courses no respondió los materiales propios de la cohorte {}: {}",
                    courseCohortId, e.getMessage());
            throw new MaterialUnavailableException(e);
        }
        if (response == null) {
            return List.of();
        }
        return Arrays.stream(response).filter(Objects::nonNull)
                .map(item -> new CourseMaterial(item.id(), null, item.orderIndex(), item.title(), item.type(),
                        statusFromContents(item.status() == null ? item.publicationStatus() : item.status()),
                        null, null))
                .toList();
    }

    private static MaterialPublicationStatus statusFromContents(String status) {
        if ("READY".equalsIgnoreCase(status) || "PUBLISHED".equalsIgnoreCase(status)) {
            return MaterialPublicationStatus.PUBLISHED;
        }
        if ("PENDING".equalsIgnoreCase(status) || "DRAFT".equalsIgnoreCase(status)) {
            return MaterialPublicationStatus.DRAFT;
        }
        return MaterialPublicationStatus.NOT_AVAILABLE;
    }

    /**
     * Mapea un ítem del wire al modelo interno.
     * @param item ítem devuelto por Courses
     * @param onlySection sección pedida si el lote fue de una sola; null si fueron varias
     * @return el material
     */
    private CourseMaterial toMaterial(Item item, UUID onlySection) {
        UUID sectionId = item.courseSectionId() != null ? item.courseSectionId() : onlySection;
        return new CourseMaterial(item.id(), sectionId, item.orderIndex(), item.title(), item.type(),
                MaterialPublicationStatus.fromWire(item.publicationStatus()), item.accessUrl(),
                item.accessUrlExpiresAt());
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @param scope scope pedido para la llamada
     * @return access token no vacío
     */
    private String technicalToken(String scope) {
        try {
            return tokenProvider.requireToken(properties.tokenAudience(), scope);
        } catch (TechnicalTokenUnavailableException e) {
            throw new MaterialUnavailableException(e);
        }
    }

    /**
     * Item del wire de Courses. El payload externo viaja en snake_case: se fija
     * cada nombre con {@code @JsonProperty} para que el binding no dependa de
     * ninguna estrategia global de Jackson.
     * @param id material
     * @param courseSectionId seccion informada por ítem
     * @param orderIndex posicion de la actividad dentro de su seccion
     * @param title titulo
     * @param type tipo
     * @param status estado de la publicación
     * @param publicationStatus estado
     * @param accessUrl URL firmada
     * @param accessUrlExpiresAt vencimiento
     */
    private record Item(@JsonProperty("id") UUID id,
                        @JsonProperty("course_section_id") UUID courseSectionId,
                        @JsonProperty("order_index") Integer orderIndex,
                        @JsonProperty("title") String title,
                        @JsonProperty("type") String type,
                        @JsonProperty("status") String status,
                        @JsonProperty("publication_status") String publicationStatus,
                        @JsonProperty("access_url") String accessUrl,
                        @JsonProperty("access_url_expires_at") Instant accessUrlExpiresAt) {
    }
}
