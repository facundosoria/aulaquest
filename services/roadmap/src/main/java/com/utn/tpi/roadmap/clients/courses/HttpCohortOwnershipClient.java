package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Cliente HTTP M2M de pertenencia docente en una cohorte de Courses
 * ({@code GET .../teaching-memberships/{userId}}). Usa el token técnico
 * propio (Bearer), sin headers de persona. 200 confirma pertenencia;
 * 403/404 la niegan; otra falla es indisponibilidad (HU-47, T-01.4).
 */
@Slf4j
@SuppressWarnings("PMD.GodClass")
public final class HttpCohortOwnershipClient implements CohortOwnershipClient {

    /** Cliente REST para peticiones HTTP. */
    private final RestClient restClient;

    /** Propiedades de configuración con paths y timeouts. */
    private final CoursesCatalogProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Audience y scope de la llamada a Courses. */
    private final TechnicalTokenTarget tokenTarget;

    /** Audience y scope de la consulta de cohorte por organización. */
    private final TechnicalTokenTarget cohortTokenTarget;

    /** Audience y scope del listado de secciones usado como fallback de visibilidad. */
    private final TechnicalTokenTarget visibilityFallbackTokenTarget;

    /** Caché en memoria para evitar llamadas redundantes a Courses. */
    private final Cache<CohortProfessorKey, Boolean> cache;

    /** Fallas recientes: no se reintentan hasta que vence su ventana corta. */
    private final Cache<CohortProfessorKey, Failure> failures;
    /** Fallas recientes de visibilidad: evitan repetir la espera por request. */
    private final Cache<OrganizationCohortKey, Failure> visibilityFailures;

    /** Visibilidad de la cohorte cacheada por organización. */
    private final Cache<OrganizationCohortKey, Boolean> organizationCache;

    /** Datos locales de la cohorte: confirman la visibilidad si Courses falla. */
    private final CohortLocalEvidence localEvidence;

    /**
     * Crea el cliente con el reloj del sistema.
     *
     * @param clientBuilder constructor de {@link RestClient}
     * @param catalogProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCohortOwnershipClient(RestClient.Builder clientBuilder,
                                     CoursesCatalogProperties catalogProperties,
                                     TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, catalogProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj configurable para pruebas.
     *
     * @param clientBuilder constructor de {@link RestClient}
     * @param catalogProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     */
    public HttpCohortOwnershipClient(RestClient.Builder clientBuilder,
                                     CoursesCatalogProperties catalogProperties,
                                     TechnicalTokenProvider technicalTokenProvider,
                                     Ticker ticker) {
        this(clientBuilder, catalogProperties, technicalTokenProvider, ticker, CohortLocalEvidence.NONE);
    }

    /**
     * Crea el cliente con el rastro local que lo respalda si Courses falla.
     * @param clientBuilder constructor de {@link RestClient}
     * @param catalogProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     * @param cohortEvidence datos locales que confirman una cohorte
     */
    public HttpCohortOwnershipClient(RestClient.Builder clientBuilder,
                                     CoursesCatalogProperties catalogProperties,
                                     TechnicalTokenProvider technicalTokenProvider,
                                     Ticker ticker,
                                     CohortLocalEvidence cohortEvidence) {
        this.localEvidence = cohortEvidence;
        this.restClient = clientBuilder.build();
        this.properties = catalogProperties;
        this.tokenProvider = technicalTokenProvider;
        this.tokenTarget = new TechnicalTokenTarget(
                catalogProperties.ownershipTokenAudience(), catalogProperties.ownershipTokenScope());
        this.cohortTokenTarget = new TechnicalTokenTarget(
                catalogProperties.ownershipTokenAudience(), catalogProperties.cohortTokenScope());
        this.visibilityFallbackTokenTarget = new TechnicalTokenTarget(
                catalogProperties.ownershipTokenAudience(), catalogProperties.visibilityFallbackTokenScope());
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.cacheTtl())
                .maximumSize(catalogProperties.maxCacheSize())
                .ticker(ticker)
                .build();
        this.failures = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.failureTtl())
                .maximumSize(catalogProperties.maxCacheSize())
                .ticker(ticker)
                .build();
        this.visibilityFailures = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.failureTtl())
                .maximumSize(catalogProperties.maxCacheSize())
                .ticker(ticker)
                .build();
        this.organizationCache = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.cacheTtl())
                .maximumSize(catalogProperties.maxCacheSize())
                .ticker(ticker)
                .build();
    }

    @Override
    public boolean isOwner(UUID professorId, UUID courseCohortId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        CohortProfessorKey key = new CohortProfessorKey(professorId, courseCohortId, organizationId);
        Failure recentFailure = failures.getIfPresent(key);
        if (recentFailure != null) {
            throw recentFailure.toException();
        }
        return cache.get(key, ignored -> load(professorId, courseCohortId, organizationId, key));
    }

    @Override
    public boolean isInOrganization(UUID courseCohortId, UUID organizationId) {
        OrganizationCohortKey key = new OrganizationCohortKey(courseCohortId, organizationId);
        try {
            Failure recentFailure = visibilityFailures.getIfPresent(key);
            if (recentFailure != null) {
                throw recentFailure.toException();
            }
            // The token is issued for the organization asked about, not the bound one.
            return organizationCache.get(key, ignored -> loadVisibility(courseCohortId, organizationId, key));
        } catch (OwnershipUnavailableException e) {
            // #474: si Courses no responde, la confirman los datos locales.
            if (OrganizationContext.withOrganization(organizationId, () -> localEvidence.knows(courseCohortId))) {
                log.debug("Cohorte {} confirmada por datos locales; Courses no respondió: {}",
                        courseCohortId, e.getMessage());
                return true;
            }
            throw e;
        }
    }

    @Override
    public boolean isArchived(UUID courseCohortId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        try {
            CohortState cohort = cohortRequest(courseCohortId, organizationId).body(CohortState.class);
            if (cohort == null || cohort.status() == null) {
                throw new OwnershipUnavailableException(new IllegalStateException("Courses no informó el estado"));
            }
            return cohort.status() == CohortStatus.ARCHIVED;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Forbidden ex) {
            // DRAFT: el detalle M2M puede faltar; se confirma por secciones.
            OrganizationCohortKey key = new OrganizationCohortKey(courseCohortId, organizationId);
            Boolean visible = organizationCache.getIfPresent(key);
            if (visible == null) {
                visible = visibleThroughSections(courseCohortId, organizationId);
                organizationCache.put(key, visible);
            }
            if (visible) {
                return false;
            }
            throw new ApiException(HttpStatus.NOT_FOUND, ex, "roadmap.not-found", courseCohortId);
        } catch (RestClientException ex) {
            log.warn("Courses no respondió al consultar el estado de la cohorte {}: {}",
                    courseCohortId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        }
    }

    /**
     * Consulta la visibilidad y recuerda la falla durante su ventana.
     * @param courseCohortId identificador del curso-cohorte
     * @param organizationId organización consultada
     * @param key clave de las cachés
     * @return si Courses expone la cohorte a la organización
     */
    private boolean loadVisibility(UUID courseCohortId, UUID organizationId, OrganizationCohortKey key) {
        try {
            return OrganizationContext.withOrganization(organizationId,
                    () -> requestCohortVisibility(courseCohortId, organizationId));
        } catch (OwnershipTokenUnavailableException e) {
            visibilityFailures.put(key, new Failure(e.getMessage(), true));
            throw e;
        } catch (OwnershipUnavailableException e) {
            visibilityFailures.put(key, new Failure(e.getMessage(), false));
            throw e;
        }
    }

    /**
     * Loads membership once per cache key and retains failures.
     * @param professorId identificador del profesor
     * @param courseCohortId identificador del curso-cohorte
     * @param organizationId organization owning the cohort
     * @param key clave de las cachés
     * @return pertenencia confirmada o negada por Courses
     */
    private boolean load(UUID professorId, UUID courseCohortId, UUID organizationId, CohortProfessorKey key) {
        try {
            return requestMembership(professorId, courseCohortId, organizationId);
        } catch (OwnershipTokenUnavailableException e) {
            failures.put(key, new Failure(e.getMessage(), true));
            throw e;
        } catch (OwnershipUnavailableException e) {
            failures.put(key, new Failure(e.getMessage(), false));
            throw e;
        }
    }

    private boolean requestMembership(UUID professorId, UUID courseCohortId, UUID organizationId) {
        String uri = properties.baseUrl()
                + properties.ownershipPath()
                        .replace("{courseCohortId}", courseCohortId.toString())
                        .replace("{userId}", professorId.toString());
        uri = UriComponentsBuilder.fromUriString(uri).queryParam("organization_id", organizationId)
                .build().toUriString();
        String accessToken = technicalToken(tokenTarget);

        try {
            TeachingMembership membership = restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(TeachingMembership.class);
            return membership != null && Boolean.TRUE.equals(membership.canWrite());
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Forbidden ex) {
            return false;
        } catch (HttpClientErrorException ex) {
            log.warn("Error HTTP al validar pertenencia de {} en cohorte {}: {}",
                    professorId, courseCohortId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        } catch (RestClientException ex) {
            log.warn("Courses no respondió al validar pertenencia de {} en cohorte {}: {}",
                    professorId, courseCohortId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        }
    }

    private record TeachingMembership(@JsonProperty("can_write") Boolean canWrite) {
    }

    private boolean requestCohortVisibility(UUID courseCohortId, UUID organizationId) {
        try {
            cohortRequest(courseCohortId, organizationId).toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Forbidden ex) {
            // DRAFT: el detalle M2M puede faltar; el listado de secciones confirma la cohorte.
            return visibleThroughSections(courseCohortId, organizationId);
        } catch (HttpClientErrorException ex) {
            log.warn("Courses rechazó la consulta de cohorte {} para la organización {}: {}",
                    courseCohortId, organizationId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        } catch (RestClientException ex) {
            log.warn("Courses no respondió al consultar la cohorte {} para la organización {}: {}",
                    courseCohortId, organizationId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        }
    }

    /**
     * Confirma la cohorte por el listado de secciones, que también expone DRAFT.
     * @param courseCohortId cohorte
     * @param organizationId organización consultada
     * @return true si el listado confirma la cohorte
     */
    private boolean visibleThroughSections(UUID courseCohortId, UUID organizationId) {
        String path = properties.baseUrl()
                + properties.visibilityFallbackPath().replace("{courseCohortId}", courseCohortId.toString());
        String uri = UriComponentsBuilder.fromUriString(path)
                .queryParam("page", 0)
                .queryParam("size", 1)
                .queryParam("organization_id", organizationId)
                .build().toUriString();
        String accessToken = technicalToken(visibilityFallbackTokenTarget);
        try {
            restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound ex) {
            return false;
        } catch (HttpClientErrorException ex) {
            log.warn("Courses rechazó el listado de secciones de la cohorte {} para la organización {}: {}",
                    courseCohortId, organizationId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        } catch (RestClientException ex) {
            log.warn("Courses no respondió al listar secciones de la cohorte {} para la organización {}: {}",
                    courseCohortId, organizationId, ex.getMessage());
            throw new OwnershipUnavailableException(ex);
        }
    }

    private RestClient.ResponseSpec cohortRequest(UUID courseCohortId, UUID organizationId) {
        String path = properties.baseUrl()
                + properties.cohortPath().replace("{courseCohortId}", courseCohortId.toString());
        String uri = UriComponentsBuilder.fromUriString(path).queryParam("organization_id", organizationId)
                .build().toUriString();
        String accessToken = technicalToken(cohortTokenTarget);
        return restClient.get().uri(uri).accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(accessToken)).retrieve();
    }

    private record CohortState(@JsonProperty("status") CohortStatus status) {
    }

    /** Estados publicados por Courses en el detalle de una cohorte. */
    private enum CohortStatus {
        /** Cohorte en preparación. */
        DRAFT,
        /** Cohorte activa. */
        ACTIVE,
        /** Cohorte de solo lectura. */
        ARCHIVED
    }

    /**
     * Obtiene el token técnico sin conocer el mecanismo de emisión.
     * @param target destino del token
     * @return access token no vacío
     */
    private String technicalToken(TechnicalTokenTarget target) {
        try {
            return tokenProvider.requireToken(target.audience(), target.scope());
        } catch (TechnicalTokenUnavailableException e) {
            log.warn("No se pudo obtener el token técnico para consultar Courses: {}",
                    e.getMessage());
            throw new OwnershipTokenUnavailableException(e);
        }
    }

    /**
     * Clave de caché para la pertenencia del profesor en una cohorte.
     *
     * @param professorId identificador del profesor
     * @param courseCohortId identificador del curso-cohorte
     * @param organizationId organización consultada
     */
    public record CohortProfessorKey(UUID professorId, UUID courseCohortId, UUID organizationId) {
    }

    /**
     * Clave de caché de visibilidad del curso-cohorte.
     * @param courseCohortId identificador del curso-cohorte
     * @param organizationId organización consultada
     */
    public record OrganizationCohortKey(UUID courseCohortId, UUID organizationId) {
    }

    /**
     * Falla recordada durante su ventana, conservando si fue del token técnico.
     * @param message detalle de la falla
     * @param tokenUnavailable true si falló la emisión del token
     */
    private record Failure(String message, boolean tokenUnavailable) {

        /**
         * @return la falla, con el mismo tipo que tuvo la primera vez
         */
        OwnershipUnavailableException toException() {
            IllegalStateException cause = new IllegalStateException(message);
            return tokenUnavailable
                    ? new OwnershipTokenUnavailableException(cause)
                    : new OwnershipUnavailableException(cause);
        }
    }
}
