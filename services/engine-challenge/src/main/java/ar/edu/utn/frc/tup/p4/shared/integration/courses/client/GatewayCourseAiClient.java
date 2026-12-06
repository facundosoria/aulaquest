package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseCohortResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Validates course-cohort AI permission through the API Gateway, caching known values.
 * Fails closed on any error, timeout, null payload, or cohort mismatch.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class GatewayCourseAiClient implements CourseAiClient {

    /** Delay before retrying Courses after a failed query. */
    private static final Duration FAILURE_BACKOFF = Duration.ofSeconds(10);

    /** Maximum period for which cohort AI permission may be cached. */
    private static final long MAX_TTL_SECONDS = 60;

    /** Maximum number of cohorts retained in cache before eviction. */
    private static final int MAX_CACHED_COHORTS = 1000;

    /** Number of striped locks used to serialize queries for the same cohort. */
    private static final int LOCK_STRIPES = 64;

    /** Query parameter a service caller uses to tell Courses the organization of the cohort. */
    private static final String ORGANIZATION_PARAMETER = "organization_id";

    /** Diagnostic logger for remote failures. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayCourseAiClient.class);

    /** Gateway HTTP client. */
    private final RestClient gatewayRestClient;

    /** Service token provider. */
    private final GatewayServiceTokenProvider tokenProvider;

    /** Route to fetch course-cohort details. */
    private final String cohortPath;

    /** Destination service identifier for token issuance. */
    private final String destinationServiceId;

    /** OAuth scope required by the cohort route. */
    private final String destinationScope;

    /** Cache time-to-live. */
    private final Duration ttl;

    /** Time source for expiration checks. */
    private final Clock clock;

    /** In-memory cache of resolved cohort values. */
    private final ConcurrentMap<CohortKey, CachedValue> cache = new ConcurrentHashMap<>();

    /** Mutex array to prevent stampedes on identical cohorts. */
    private final ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];

    /**
     * Creates the Courses AI client with full configuration.
     *
     * @param client Gateway HTTP client
     * @param provider service token provider
     * @param path configured cohort details route
     * @param serviceId Courses service identifier
     * @param scope required Courses scope
     * @param ttlSeconds cache duration in seconds (capped at 60s max)
     * @param applicationClock time source
     */
    @Autowired
    public GatewayCourseAiClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.courses.cohort-path:/api/course/course-cohorts/{courseCohortId}}") String path,
            @Value("${app.courses.ai-service-id:course-service}") String serviceId,
            @Value("${app.courses.ai-scope:course.enrollment.read}") String scope,
            @Value("${app.courses.ai-cache-ttl-seconds:60}") long ttlSeconds,
            Clock applicationClock) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.cohortPath = path;
        this.destinationServiceId = serviceId;
        this.destinationScope = scope;
        this.ttl = Duration.ofSeconds(Math.max(1, Math.min(MAX_TTL_SECONDS, ttlSeconds)));
        this.clock = applicationClock != null ? applicationClock : Clock.systemDefaultZone();
        for (int i = 0; i < LOCK_STRIPES; i++) {
            locks[i] = new ReentrantLock();
        }
    }

    /**
     * Creates the Courses AI client using the system default clock.
     *
     * @param client Gateway HTTP client
     * @param provider service token provider
     * @param path configured cohort details route
     * @param serviceId Courses service identifier
     * @param scope required Courses scope
     * @param ttlSeconds cache duration in seconds
     */
    public GatewayCourseAiClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            String path,
            String serviceId,
            String scope,
            long ttlSeconds) {
        this(client, provider, path, serviceId, scope, ttlSeconds, Clock.systemDefaultZone());
    }

    @Override
    public boolean isAiEnabled(UUID courseCohortId, UUID organizationId) {
        if (courseCohortId == null || organizationId == null) {
            return false;
        }
        CohortKey key = new CohortKey(courseCohortId, organizationId);
        CachedValue current = cache.get(key);
        if (isFresh(current)) {
            return current.aiEnabled();
        }
        ReentrantLock lock = lockFor(key);
        lock.lock();
        try {
            current = cache.get(key);
            if (isFresh(current)) {
                return current.aiEnabled();
            }
            return refresh(key, current).aiEnabled();
        } finally {
            lock.unlock();
        }
    }

    private boolean isFresh(CachedValue value) {
        return value != null && clock.instant().isBefore(value.expiresAt());
    }

    private ReentrantLock lockFor(CohortKey key) {
        return locks[Math.floorMod(key.hashCode(), LOCK_STRIPES)];
    }

    private CachedValue refresh(CohortKey key, CachedValue stale) {
        if (cohortPath == null || cohortPath.isBlank()) {
            return backOff(key);
        }
        UUID courseCohortId = key.courseCohortId();
        try {
            String serviceToken = key.organizationId() == null
                    ? tokenProvider.tokenFor(destinationServiceId, destinationScope)
                    : tokenProvider.tokenFor(destinationServiceId, destinationScope, key.organizationId());
            // Courses compares this parameter with the organization's service-token context.
            CourseCohortResponse response = gatewayRestClient.get()
                    .uri(builder -> builder.path(cohortPath)
                            .queryParam(ORGANIZATION_PARAMETER, key.organizationId())
                            .build(Map.of("courseCohortId", courseCohortId)))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(CourseCohortResponse.class);
            if (response == null || response.aiEnabled() == null
                    || response.id() == null || !courseCohortId.equals(response.id())) {
                return backOff(key);
            }
            CachedValue fresh = new CachedValue(response.aiEnabled(), clock.instant().plus(ttl), false);
            store(key, fresh);
            return fresh;
        } catch (HttpClientErrorException.NotFound notFound) {
            // Missing cohort, or one of another organization, fails closed without repeated warnings
            return backOff(key);
        } catch (RestClientResponseException exception) {
            logFailure(stale, "HTTP " + exception.getStatusCode().value());
            return backOff(key);
        } catch (RuntimeException exception) {
            logFailure(stale, exception.getClass().getSimpleName());
            return backOff(key);
        }
    }

    private static void logFailure(CachedValue stale, String reason) {
        if (stale != null && stale.failed()) {
            LOGGER.debug("Courses sigue sin responder el estado de IA de la cohorte: {}", reason);
        } else {
            LOGGER.warn("No se pudo consultar el estado de IA de la cohorte a Courses: {}", reason);
        }
    }

    private CachedValue backOff(CohortKey key) {
        CachedValue value = new CachedValue(false, clock.instant().plus(FAILURE_BACKOFF), true);
        store(key, value);
        return value;
    }

    private void store(CohortKey key, CachedValue value) {
        if (cache.size() >= MAX_CACHED_COHORTS && !cache.containsKey(key)) {
            Instant now = clock.instant();
            cache.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
            if (cache.size() >= MAX_CACHED_COHORTS) {
                cache.keySet().stream().findFirst().ifPresent(cache::remove);
            }
        }
        cache.put(key, value);
    }

    /**
     * A cohort as Courses answers it: only inside the organization that owns it.
     *
     * @param courseCohortId course cohort identity
     * @param organizationId organization that owns the cohort
     */
    private record CohortKey(UUID courseCohortId, UUID organizationId) {
    }

    private record CachedValue(
            boolean aiEnabled,
            Instant expiresAt,
            boolean failed) {
    }
}
