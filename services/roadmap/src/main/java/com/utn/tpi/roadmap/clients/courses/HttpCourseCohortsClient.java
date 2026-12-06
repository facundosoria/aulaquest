package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Cliente HTTP M2M del listado de cohortes de un docente en Courses (F-05).
 * Recorre todas las páginas del listado, por el Gateway y con el token
 * técnico de Roadmap; la foto se cachea un lapso corto. Una caída de Courses
 * es indisponibilidad explícita, nunca una lista vacía.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public final class HttpCourseCohortsClient implements CourseCohortsClient {

    /** Cantidad máxima de docentes con la foto de cohortes en memoria. */
    private static final int MAX_CACHED_PROFESSORS = 1_000;

    /** Tope duro de páginas por consulta: pasarlo es indisponibilidad, nunca una lista truncada. */
    private static final int MAX_PAGES = 50;

    /** Cliente REST con el timeout ya configurado. */
    private final RestClient restClient;

    /** Configuración externa del listado. */
    private final CourseCohortsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Foto de cohortes por docente y organización. */
    private final Cache<CohortProfessorKey, Set<UUID>> cache;

    /**
     * Crea el cliente con el reloj del sistema.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param cohortsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseCohortsClient(RestClient.Builder clientBuilder,
                                   CourseCohortsProperties cohortsProperties,
                                   TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, cohortsProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj configurable para pruebas.
     * @param clientBuilder constructor de {@link RestClient}, con el timeout ya puesto
     * @param cohortsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     */
    public HttpCourseCohortsClient(RestClient.Builder clientBuilder,
                                   CourseCohortsProperties cohortsProperties,
                                   TechnicalTokenProvider technicalTokenProvider,
                                   Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = cohortsProperties;
        this.tokenProvider = technicalTokenProvider;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(cohortsProperties.cacheTtl())
                .maximumSize(MAX_CACHED_PROFESSORS)
                .ticker(ticker)
                .build();
    }

    @Override
    public Set<UUID> activeCohortIds(UUID professorId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        CohortProfessorKey key = new CohortProfessorKey(professorId, organizationId);
        return cache.get(key, ignored -> load(professorId, organizationId));
    }

    /**
     * El docente tiene más cohortes que el tope de páginas: no se devuelve una lista truncada.
     * @param professorId docente
     * @return el error con el que falla la lectura
     */
    private static CohortsUnavailableException pageLimitExceeded(UUID professorId) {
        log.warn("El docente {} supera el tope de {} páginas de cohortes", professorId, MAX_PAGES);
        return new CohortsUnavailableException(new IllegalStateException("Demasiadas páginas de cohortes"));
    }

    /**
     * Lee todas las páginas del listado y conserva los identificadores. Si una página falla, el
     * conjunto completo es indisponibilidad: nunca se devuelve una lista truncada.
     * @param professorId docente consultado
     * @param organizationId organización del request
     * @return las cohortes activas del docente
     */
    private Set<UUID> load(UUID professorId, UUID organizationId) {
        Set<UUID> cohortIds = new LinkedHashSet<>();
        int page = 0;
        boolean more;
        do {
            if (page >= MAX_PAGES) {
                throw pageLimitExceeded(professorId);
            }
            PageResponse response = fetchPage(professorId, organizationId, page);
            response.content().stream()
                    .filter(Objects::nonNull)
                    .map(CohortItem::id)
                    .filter(Objects::nonNull)
                    .forEach(cohortIds::add);
            page++;
            // Sin total_pages no se asume una sola página: una página llena puede tener más.
            more = response.totalPages() == null
                    ? response.content().size() >= properties.pageSize()
                    : page < response.totalPages();
        } while (more);
        return Set.copyOf(cohortIds);
    }

    /**
     * Pide una página del listado.
     * @param professorId docente consultado
     * @param organizationId organización del request
     * @param page número de página, desde 0
     * @return la página, siempre con contenido
     */
    private PageResponse fetchPage(UUID professorId, UUID organizationId, int page) {
        String uri = UriComponentsBuilder.fromUriString(properties.baseUrl() + properties.path())
                .queryParam("professor_id", professorId)
                .queryParam("status", properties.status())
                .queryParam("page", page)
                .queryParam("size", properties.pageSize())
                .queryParam("organization_id", organizationId)
                .build().toUriString();
        PageResponse response;
        try {
            response = restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(technicalToken()))
                    .retrieve()
                    .body(PageResponse.class);
        } catch (RestClientException e) {
            log.warn("Courses no respondió las cohortes del docente {}: {}", professorId, e.getMessage());
            throw new CohortsUnavailableException(e);
        }
        if (response == null || response.content() == null) {
            log.warn("Courses devolvió un listado de cohortes sin contenido para el docente {}", professorId);
            throw new CohortsUnavailableException(new IllegalStateException("Courses no informó cohortes"));
        }
        return response;
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            return tokenProvider.requireToken(properties.tokenAudience(), properties.tokenScope());
        } catch (TechnicalTokenUnavailableException e) {
            throw new CohortsUnavailableException(e);
        }
    }

    /**
     * Página del listado de cohortes de Courses.
     * @param content cohortes de la página
     * @param totalPages cantidad total de páginas
     */
    private record PageResponse(@JsonProperty("content") List<CohortItem> content,
                                @JsonProperty("total_pages") Integer totalPages) {
    }

    /**
     * Cohorte del listado; solo el identificador que Roadmap usa.
     * @param id cohorte (Courses, courseCohortId)
     */
    private record CohortItem(@JsonProperty("id") UUID id) {
    }

    /**
     * Clave de caché por docente y organización.
     * @param professorId docente consultado
     * @param organizationId organización del request
     */
    public record CohortProfessorKey(UUID professorId, UUID organizationId) {
    }
}
