package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.clients.ReadDeadline;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Cliente HTTP del listado de secciones de Courses, por el Gateway.
 * Lee y valida el catálogo completo; una respuesta parcial nunca se interpreta
 * como una baja de secciones. El cliente mantiene juntas las reglas del protocolo
 * de lectura paginada de Courses.
 * <p>El listado con principal de servicio devuelve todas las secciones activas,
 * ocultas incluidas (Courses ya no filtra por visibilidad). Roadmap lee
 * {@code is_visible} para espejar esa visibilidad: una sección oculta conserva
 * su unidad y sus nodos, y solo se oculta al alumno. Sin este dato, ocultar una
 * sección se confundiría con darla de baja.
 * <p>El listado mezcla secciones raíz y subsecciones. Una subsección es
 * contenido de Courses, no una unidad del roadmap, y su {@code order_index} es
 * relativo a sus hermanas, así que se repite con el de las raíces
 * ({@code tpi-course/FRONTEND_SUBSECTIONS.md}). Por eso acá se conservan solo
 * las secciones raíz: evita unidades fantasma y posiciones duplicadas, y deja
 * afuera también a las subsecciones huérfanas (cuyo padre no está activo).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Slf4j
public final class HttpCourseSectionsClient implements CourseSectionsClient {

    /** Cliente REST ya configurado. */
    private final RestClient restClient;

    /** Configuración del cliente. */
    private final CourseSectionsProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Observa rechazos consecutivos del token por parte de Courses. */
    private final CourseTokenRejectionMonitor rejectionMonitor;

    /** Audience y scope de la llamada a Courses. */
    private final TechnicalTokenTarget tokenTarget;

    /**
     * Crea el cliente.
     * @param clientBuilder constructor de {@link RestClient}, con los timeouts ya puestos
     * @param sectionsProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param courseTokenRejectionMonitor monitor de rechazos de token
     */
    public HttpCourseSectionsClient(RestClient.Builder clientBuilder,
                                    CourseSectionsProperties sectionsProperties,
                                    TechnicalTokenProvider technicalTokenProvider,
                                    CourseTokenRejectionMonitor courseTokenRejectionMonitor) {
        this.restClient = clientBuilder.build();
        this.properties = sectionsProperties;
        this.tokenProvider = technicalTokenProvider;
        this.rejectionMonitor = courseTokenRejectionMonitor;
        this.tokenTarget = new TechnicalTokenTarget(sectionsProperties.tokenAudience(), sectionsProperties.tokenScope());
    }

    @Override
    public List<CourseSection> sectionsOf(UUID courseCohortId) {
        String accessToken = technicalToken();
        List<SectionItem> items = allSectionItems(courseCohortId, accessToken);
        rejectionMonitor.recordSuccessfulRead();
        // Las subsecciones vienen también (HU-58): son zonas del roadmap. Su
        // order_index es relativo a su padre, así que la reconciliación las separa
        // de las raíces antes de mirar las posiciones.
        return items.stream()
                .filter(item -> !Boolean.FALSE.equals(item.isActive()))
                .filter(item -> item.title() != null && !item.title().isBlank())
                .map(item -> new CourseSection(item.id(), item.title().trim(),
                        item.orderIndex() == null ? Integer.MAX_VALUE : item.orderIndex(),
                        !Boolean.FALSE.equals(item.isVisible()), item.parentSectionId()))
                .sorted(Comparator.comparingInt(CourseSection::orderIndex))
                .toList();
    }

    private List<SectionItem> allSectionItems(UUID courseCohortId, String accessToken) {
        ReadDeadline deadline = ReadDeadline.after(properties.totalTimeout());
        List<SectionItem> items = new ArrayList<>();
        Set<UUID> sectionIds = new HashSet<>();
        Integer totalPages = null;
        Long totalElements = null;
        int pageNumber = 0;
        while (totalPages == null || pageNumber < totalPages) {
            if (pageNumber >= properties.maxPages()) {
                throw invalidCatalog("Courses excedió el máximo de páginas configurado");
            }
            if (pageNumber > 0 && deadline.expired()) {
                throw invalidCatalog("Courses superó el tiempo total de lectura de secciones");
            }
            PageResponse response = fetchPage(courseCohortId, accessToken, pageNumber);
            validatePage(response, pageNumber);
            if (totalPages == null) {
                totalPages = response.totalPages();
                totalElements = response.totalElements();
                if (totalPages > properties.maxPages()) {
                    throw invalidCatalog("Courses excedió el máximo de páginas configurado");
                }
            } else {
                validateStablePagination(response, totalPages, totalElements);
            }
            appendPageItems(response, items, sectionIds);
            pageNumber++;
        }
        if (items.size() != totalElements) {
            throw invalidCatalog("Courses devolvió un catálogo incompleto");
        }
        return items;
    }

    private void validateStablePagination(PageResponse response, int totalPages, long totalElements) {
        if (totalPages != response.totalPages() || totalElements != response.totalElements()) {
            throw invalidCatalog("Courses cambió la paginación mientras se leía la cohorte");
        }
    }

    private void appendPageItems(PageResponse response, List<SectionItem> items, Set<UUID> sectionIds) {
        if (response.content().size() > properties.pageSize()) {
            throw invalidCatalog("Courses devolvió más secciones que el tamaño de página solicitado");
        }
        for (SectionItem item : response.content()) {
            if (item == null || item.id() == null) {
                throw invalidCatalog("Courses devolvió una sección incompleta");
            }
            if (!sectionIds.add(item.id())) {
                throw invalidCatalog("Courses repitió una sección entre páginas");
            }
            items.add(item);
        }
    }

    private PageResponse fetchPage(UUID courseCohortId, String accessToken, int pageNumber) {
        try {
            return restClient.get()
                    .uri(properties.baseUrl() + properties.path()
                                    + "?page={page}&size={size}&organization_id={organizationId}",
                            courseCohortId, pageNumber, properties.pageSize(), OrganizationContext.requireCurrent())
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(PageResponse.class);
        } catch (HttpClientErrorException.NotFound e) {
            // La cohorte no existe: no es una caída, no se arma un roadmap por defecto.
            throw new ApiException(HttpStatus.NOT_FOUND, e, "course.cohort-not-found", courseCohortId);
        } catch (HttpClientErrorException.Unauthorized e) {
            rejectionMonitor.recordRejection();
            log.warn("Courses rechazó la lectura de secciones de la cohorte {}: {}",
                    courseCohortId, e.getStatusCode());
            throw new CatalogUnavailableException(e);
        } catch (HttpClientErrorException e) {
            // Otros 4xx (por ejemplo 403 por falta de scope) no se reintentan.
            log.warn("Courses rechazó la lectura de secciones de la cohorte {}: {}",
                    courseCohortId, e.getStatusCode());
            throw new CatalogUnavailableException(e);
        } catch (RestClientException e) {
            log.warn("Courses no respondió la página {} de secciones de la cohorte {}: {}",
                    pageNumber, courseCohortId, e.getMessage());
            throw new CatalogUnavailableException(e);
        }
    }

    private void validatePage(PageResponse response, int requestedPage) {
        if (response == null || response.content() == null || response.page() == null
                || response.size() == null || response.totalElements() == null || response.totalPages() == null) {
            throw invalidCatalog("Courses devolvió una página sin metadatos requeridos");
        }
        if (response.page() != requestedPage || response.size() != properties.pageSize()
                || response.totalElements() < 0 || response.totalPages() < 0) {
            throw invalidCatalog("Courses devolvió metadatos de paginación inválidos");
        }
        long expectedPages = response.totalElements() == 0
                ? 0 : 1 + (response.totalElements() - 1) / properties.pageSize();
        if (response.totalPages() != expectedPages) {
            throw invalidCatalog("Courses devolvió metadatos de paginación inconsistentes");
        }
    }

    private CatalogUnavailableException invalidCatalog(String message) {
        log.warn("{} para la cohorte de Courses", message);
        return new CatalogUnavailableException(new IllegalStateException(message));
    }

    /**
     * Obtiene el token sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            String token = tokenProvider.accessToken(tokenTarget);
            if (token == null || token.isBlank()) {
                throw new TechnicalTokenUnavailableException("El proveedor devolvió un token vacío");
            }
            return token;
        } catch (TechnicalTokenUnavailableException e) {
            throw new CatalogUnavailableException(e);
        }
    }

    /**
     * Página de Courses ({@code SectionPageResponse}). El payload externo viaja en
     * snake_case: se fija cada nombre con {@code @JsonProperty} para que el binding
     * no dependa de ninguna estrategia global de Jackson.
     * @param content secciones de la página
     * @param page índice de página
     * @param size tamaño de página
     * @param totalElements cantidad total de secciones
     * @param totalPages cantidad total de páginas
     */
    private record PageResponse(@JsonProperty("content") List<SectionItem> content,
                                @JsonProperty("page") Integer page,
                                @JsonProperty("size") Integer size,
                                @JsonProperty("total_elements") Long totalElements,
                                @JsonProperty("total_pages") Integer totalPages) {
    }

    /**
     * Sección de Courses; solo los campos que Roadmap usa. Los nombres de wire
     * son los de Courses (snake_case), fijados explícitamente.
     * @param id identificador
     * @param title título
     * @param orderIndex posición
     * @param isActive false si está dada de baja
     * @param parentSectionId sección padre; null si es una sección raíz
     * @param isVisible false si está oculta al alumno; ausente cuenta como visible
     */
    private record SectionItem(@JsonProperty("id") UUID id,
                               @JsonProperty("title") String title,
                               @JsonProperty("order_index") Integer orderIndex,
                               @JsonProperty("is_active") Boolean isActive,
                               @JsonProperty("parent_section_id") UUID parentSectionId,
                               @JsonProperty("is_visible") Boolean isVisible) {
    }
}
