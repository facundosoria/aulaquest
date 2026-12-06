package com.utn.tpi.roadmap.clients.courses;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Cliente HTTP M2M de la política de IA de una cohorte en Courses (#332):
 * {@code GET /api/course/course-cohorts/{courseCohortId}} con el token
 * técnico propio. Usa una caché corta para no consultar Courses en cada
 * elegibilidad y para acotar la ventana de aplicación de un cambio.
 */
@Slf4j
public final class HttpCourseAiPolicyClient implements CourseAiPolicyClient {

    /** Cliente REST para peticiones HTTP. */
    private final RestClient restClient;

    /** Configuración externa del cliente. */
    private final CoursesCatalogProperties properties;

    /** Proveedor desacoplado del token técnico de Roadmap. */
    private final TechnicalTokenProvider tokenProvider;

    /** Audience y scope de la lectura de la cohorte. */
    private final TechnicalTokenTarget tokenTarget;

    /** Caché del permiso por cohorte. */
    private final Cache<OrganizationCourseKey, Boolean> cache;

    /** Fallas recientes: no se reintentan hasta que vence su ventana corta. */
    private final Cache<OrganizationCourseKey, Failure> failures;

    /**
     * Crea el cliente con el reloj del sistema.
     * @param clientBuilder constructor de {@link RestClient}
     * @param catalogProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     */
    public HttpCourseAiPolicyClient(RestClient.Builder clientBuilder,
                                    CoursesCatalogProperties catalogProperties,
                                    TechnicalTokenProvider technicalTokenProvider) {
        this(clientBuilder, catalogProperties, technicalTokenProvider, Ticker.systemTicker());
    }

    /**
     * Crea el cliente con reloj configurable para pruebas.
     * @param clientBuilder constructor de {@link RestClient}
     * @param catalogProperties configuración externa
     * @param technicalTokenProvider proveedor del token técnico
     * @param ticker reloj de la caché
     */
    public HttpCourseAiPolicyClient(RestClient.Builder clientBuilder,
                                    CoursesCatalogProperties catalogProperties,
                                    TechnicalTokenProvider technicalTokenProvider,
                                    Ticker ticker) {
        this.restClient = clientBuilder.build();
        this.properties = catalogProperties;
        this.tokenProvider = technicalTokenProvider;
        this.tokenTarget = new TechnicalTokenTarget(
                catalogProperties.ownershipTokenAudience(), catalogProperties.cohortTokenScope());
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.aiPolicyCacheTtl())
                .maximumSize(catalogProperties.aiPolicyMaxCacheSize())
                .ticker(ticker)
                .build();
        this.failures = Caffeine.newBuilder()
                .expireAfterWrite(catalogProperties.aiPolicyFailureTtl())
                .maximumSize(catalogProperties.aiPolicyMaxCacheSize())
                .ticker(ticker)
                .build();
    }

    @Override
    public boolean isAiEnabled(UUID courseCohortId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        OrganizationCourseKey key = new OrganizationCourseKey(courseCohortId, organizationId);
        Failure recentFailure = failures.getIfPresent(key);
        if (recentFailure != null) {
            throw recentFailure.toException();
        }
        return cache.get(key, ignored -> load(courseCohortId, organizationId));
    }

    /**
     * Carga la política una sola vez por cohorte y recuerda la falla, sin
     * convertirla en un {@code false} cacheable.
     * @param courseCohortId cohorte consultada
     * @param organizationId organización de la request
     * @return true si Courses habilita IA
     */
    private boolean load(UUID courseCohortId, UUID organizationId) {
        try {
            return requestAiEnabled(courseCohortId);
        } catch (CourseAiPolicyUnavailableException e) {
            failures.put(new OrganizationCourseKey(courseCohortId, organizationId), new Failure(e.getMessage()));
            throw e;
        }
    }

    private boolean requestAiEnabled(UUID courseCohortId) {
        String uri = properties.baseUrl()
                + properties.aiPolicyPath().replace("{courseCohortId}", courseCohortId.toString())
                + "?organization_id=" + OrganizationContext.requireCurrent();
        String accessToken = technicalToken();
        try {
            CohortAiState state = restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .retrieve()
                    .body(CohortAiState.class);
            return state != null && Boolean.TRUE.equals(state.aiEnabled());
        } catch (HttpClientErrorException.NotFound ex) {
            // Cohorte inexistente o dada de baja: política ausente, nunca permiso.
            log.info("Courses no encontró la cohorte {} al consultar su política de IA", courseCohortId);
            return false;
        } catch (HttpClientErrorException ex) {
            log.warn("Courses rechazó la política de IA de la cohorte {}: {}", courseCohortId, ex.getMessage());
            throw new CourseAiPolicyUnavailableException(ex);
        } catch (RestClientException ex) {
            log.warn("Courses no respondió la política de IA de la cohorte {}: {}", courseCohortId, ex.getMessage());
            throw new CourseAiPolicyUnavailableException(ex);
        }
    }

    /**
     * Obtiene el token técnico sin conocer el mecanismo de emisión.
     * @return access token no vacío
     */
    private String technicalToken() {
        try {
            return tokenProvider.requireToken(tokenTarget.audience(), tokenTarget.scope());
        } catch (TechnicalTokenUnavailableException e) {
            log.warn("No se pudo obtener el token técnico para leer la política de IA de Courses: {}",
                    e.getMessage());
            throw new CourseAiPolicyUnavailableException(e);
        }
    }

    /**
     * Respuesta mínima de {@code GET /course-cohorts/{id}}.
     * @param aiEnabled si la cohorte usa funciones de IA; null = política ausente
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CohortAiState(@JsonProperty("ai_enabled") Boolean aiEnabled) {
    }

    /**
     * Clave de caché por cohorte y organización.
     * @param courseCohortId cohorte consultada
     * @param organizationId organización de la request
     */
    private record OrganizationCourseKey(UUID courseCohortId, UUID organizationId) {
    }

    /**
     * Falla recordada durante su ventana.
     * @param message detalle de la falla
     */
    private record Failure(String message) {

        /**
         * @return la falla, con el mismo tipo que tuvo la primera vez
         */
        CourseAiPolicyUnavailableException toException() {
            return new CourseAiPolicyUnavailableException(new IllegalStateException(message));
        }
    }
}
