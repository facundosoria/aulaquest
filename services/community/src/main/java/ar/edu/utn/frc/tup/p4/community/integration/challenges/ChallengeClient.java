package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente micro-a-micro hacia tpi-engine-challenge.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public class ChallengeClient implements ChallengeClientPort {

    /** Logger de la clase. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengeClient.class);

    /** Audiencia requerida por tpi-engine-challenge. */
    static final String AUDIENCE = "engine-challenge-service";

    /** Scope de catálogo requerido para consultar desafíos. */
    static final String CATALOG_SCOPE = "challenges.catalog.read";

    /** Scope de catálogo requerido para contar los intentos abiertos de una cohorte (D18). */
    static final String OPEN_ATTEMPTS_SCOPE = "attempts.open.read";

    /** Segundos recomendados para la cabecera Retry-After. */
    private static final int RETRY_AFTER_SECONDS = 30;

    /** Name the 503 and 502 problems give to this dependency. */
    private static final String DEPENDENCY = "challenges";

    /** TTL por defecto de la caché Caffeine (10 minutos). */
    private static final Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(10);

    /** Capacidad máxima de la caché Caffeine. */
    private static final long DEFAULT_CACHE_MAX_SIZE = 1000L;

    /** Cliente HTTP configurado hacia el gateway. */
    private final RestClient restClient;

    /** Shared provider for organization-scoped Engine service tokens. */
    private final ServiceTokenProvider serviceTokenProvider;

    /** Caché en memoria para evitar consultas repetidas. */
    private final Cache<ChallengeKey, ChallengeSummary> cache;

    /** Organization context used to isolate cached catalog data. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Construye el cliente con configuración por defecto de caché.
     *
     * @param gatewayRestClient cliente HTTP hacia el gateway
     * @param pServiceTokenProvider shared token provider
     * @param pOrganizationPolicy policy used to scope catalog results
     */
    @Autowired
    public ChallengeClient(final RestClient gatewayRestClient, final ServiceTokenProvider pServiceTokenProvider,
            final OrganizationPolicy pOrganizationPolicy) {
        this(gatewayRestClient, pServiceTokenProvider, DEFAULT_CACHE_TTL, DEFAULT_CACHE_MAX_SIZE,
                pOrganizationPolicy);
    }

    /**
     * Creates a client with the default organization policy for direct callers.
     * @param gatewayRestClient client whose base URL is the gateway
     * @param pServiceTokenProvider shared token provider
     */
    public ChallengeClient(final RestClient gatewayRestClient, final ServiceTokenProvider pServiceTokenProvider) {
        this(gatewayRestClient, pServiceTokenProvider, DEFAULT_CACHE_TTL, DEFAULT_CACHE_MAX_SIZE,
                new OrganizationPolicy());
    }

    /**
     * Construye el cliente con parámetros de caché configurables.
     *
     * @param gatewayRestClient cliente HTTP hacia el gateway
     * @param pServiceTokenProvider shared token provider
     * @param cacheTtl tiempo de vida de entradas exitosas
     * @param maxCacheSize capacidad máxima de elementos
     */
    public ChallengeClient(final RestClient gatewayRestClient,
                           final ServiceTokenProvider pServiceTokenProvider,
                           final Duration cacheTtl,
                           final long maxCacheSize) {
        this(gatewayRestClient, pServiceTokenProvider, cacheTtl, maxCacheSize, new OrganizationPolicy());
    }

    /**
     * Creates the client with a scoped cache and explicit organization policy.
     * @param gatewayRestClient client whose base URL is the gateway
     * @param pServiceTokenProvider shared token provider
     * @param cacheTtl lifetime of successful catalog lookups
     * @param maxCacheSize maximum number of entries
     * @param pOrganizationPolicy organization context provider
     */
    public ChallengeClient(final RestClient gatewayRestClient,
                           final ServiceTokenProvider pServiceTokenProvider,
                           final Duration cacheTtl,
                           final long maxCacheSize,
                           final OrganizationPolicy pOrganizationPolicy) {
        this.restClient = Objects.requireNonNull(gatewayRestClient, "gatewayRestClient no puede ser nulo");
        this.serviceTokenProvider = Objects.requireNonNull(
                pServiceTokenProvider, "serviceTokenProvider no puede ser nulo");
        this.organizationPolicy = pOrganizationPolicy;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(cacheTtl)
                .maximumSize(maxCacheSize)
                .build();
    }

    /**
     * Consulta el catálogo de desafíos en el motor.
     *
     * @param challengeId identificador del desafío
     * @return Optional con el desafío o vacío si responde 404
     */
    @Override
    public Optional<ChallengeSummary> findChallengeById(final UUID challengeId) {
        Objects.requireNonNull(challengeId, "challengeId no puede ser nulo");

        final UUID organizationId = organizationPolicy.forCurrentRequest();
        final ChallengeKey key = new ChallengeKey(organizationId, challengeId);
        final ChallengeSummary cached = cache.getIfPresent(key);
        if (cached != null) {
            LOG.debug("Acierto de caché para el desafío con id {}", challengeId);
            return Optional.of(cached);
        }

        final String token = acquireServiceToken(CATALOG_SCOPE, organizationId,
                "No fue posible autenticar con el catálogo de desafíos");

        try {
            final ChallengeSummary summary = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/engine-challenge/challenges/{challengeId}")
                            .queryParam("organization_id", organizationId)
                            .build(challengeId))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(ChallengeSummary.class);

            if (summary != null) {
                cache.put(key, summary);
                return Optional.of(summary);
            }
            return Optional.empty();

        } catch (final HttpClientErrorException.NotFound ex) {
            LOG.warn("El desafío con id {} no existe en el catálogo", challengeId);
            return Optional.empty();

        } catch (final HttpServerErrorException ex) {
            LOG.error("El catálogo de desafíos respondió error {}: {}", ex.getStatusCode(), ex.getMessage());
            throw CommunityException.serviceUnavailable(
                    "El catálogo de desafíos no está disponible", RETRY_AFTER_SECONDS, DEPENDENCY);

        } catch (final RestClientException ex) {
            LOG.error("Fallo de comunicación con el catálogo de desafíos: {}", ex.getMessage());
            throw CommunityException.serviceUnavailable(
                    "Error de comunicación con el catálogo de desafíos", RETRY_AFTER_SECONDS, DEPENDENCY);
        }
    }

    /**
     * Counts the open attempts of one challenge in a course cohort (D18).
     * Never cached: the release decision needs the current value.
     *
     * @param organizationId organization that owns the cohort, sent as {@code organization_id}
     * @param cohortId course cohort id (the {@code courseId} path segment)
     * @param challengeId challenge whose open attempts are counted
     * @return the number of open attempts of the challenge in the cohort
     */
    @Override
    public long openAttemptCount(final UUID organizationId, final UUID cohortId, final UUID challengeId) {
        Objects.requireNonNull(organizationId, "organizationId no puede ser nulo");
        Objects.requireNonNull(cohortId, "cohortId no puede ser nulo");
        Objects.requireNonNull(challengeId, "challengeId no puede ser nulo");

        final String token = acquireServiceToken(OPEN_ATTEMPTS_SCOPE, organizationId,
                "No fue posible autenticar con el motor de desafíos");
        final OpenAttemptCount body;
        try {
            // An Engine that predates the challenge_id filter (tpi-engine-challenge#354)
            // ignores it and counts the whole cohort: conservative, it can only delay
            // a release, never anticipate it.
            body = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/engine-challenge/courses/{courseId}/attempts/open-count")
                            .queryParam("challenge_id", challengeId)
                            .queryParam("organization_id", organizationId)
                            .build(cohortId))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(OpenAttemptCount.class);
        } catch (final RestClientException ex) {
            LOG.warn("El conteo de intentos abiertos de la cohorte {} falló: {}", cohortId, ex.getMessage());
            throw CommunityException.serviceUnavailable(
                    "El conteo de intentos abiertos no está disponible", RETRY_AFTER_SECONDS, DEPENDENCY);
        }
        if (body == null || body.openCount() == null || body.openCount() < 0) {
            LOG.warn("El conteo de intentos abiertos de la cohorte {} llegó sin un open_count válido", cohortId);
            throw CommunityException.badGateway(
                    "El conteo de intentos abiertos no es válido", DEPENDENCY);
        }
        return body.openCount();
    }

    /**
     * Obtiene el token de servicio hacia engine-challenge-service.
     *
     * @param scope scope de catálogo a pedir
     * @param organizationId organization that owns the challenge or cohort
     * @param unavailableDetail detalle (seguro para el cliente) del 503 si falla la autenticación
     * @return el token de acceso
     */
    private String acquireServiceToken(
            final String scope, final UUID organizationId, final String unavailableDetail) {
        try {
            final String token = serviceTokenProvider.token(AUDIENCE, List.of(scope), null, organizationId);
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("Token de servicio nulo o vacío");
            }
            return token;
        } catch (final Exception ex) {
            LOG.error("No se pudo obtener el token de servicio para {}: {}", AUDIENCE, ex.getMessage());
            throw CommunityException.serviceUnavailable(unavailableDetail, RETRY_AFTER_SECONDS, DEPENDENCY);
        }
    }

    /** Organization-scoped catalog result key.
     * @param organizationId organization owning the cached result
     * @param challengeId challenge whose summary is cached
     */
    private record ChallengeKey(UUID organizationId, UUID challengeId) {
    }
}
