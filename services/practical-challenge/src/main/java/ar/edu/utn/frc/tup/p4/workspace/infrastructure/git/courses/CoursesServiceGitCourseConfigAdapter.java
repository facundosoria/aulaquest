package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.courses;

import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads the per-cohort Git configuration from Courses through the gateway.
 */
@Component
@ConditionalOnProperty(prefix = "app.git", name = "course-source", havingValue = "courses")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.HiddenField", "PMD.GodClass", "PMD.CommentSize"})
public class CoursesServiceGitCourseConfigAdapter implements CourseGitConfigPort {

    /** Audience of the Cursos service token. */
    private static final String AUDIENCE = "course-service";
    /** Service scope required by the Courses cohort Git configuration endpoint ({@code course.git-config.read}). */
    private static final String SCOPE = "course.git-config.read";
    /** Relative Gateway path of the cohort Git configuration. */
    private static final String GIT_PATH = "/api/course/course-cohorts/{cohortId}/git";
    /** Operational logger for stale-cache drift. */
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger(CoursesServiceGitCourseConfigAdapter.class);
    /** Default fresh lifetime enforced by the integration contract. */
    private static final Duration DEFAULT_FRESH_TTL = Duration.ofSeconds(30);
    /** Default stale lifetime enforced by the integration contract. */
    private static final Duration DEFAULT_STALE_TTL = Duration.ofMinutes(5);
    /** Duration a successful configuration remains fresh. */
    private final Duration freshTtl;
    /** Maximum age allowed for a last-known-good value during transient failures. */
    private final Duration staleTtl;
    /** Gateway client used for Courses reads. */
    private final RestClient http;
    /** Client-credentials service token provider. */
    private final ServiceTokenClient tokens;
    /** Gateway base URL configuration. */
    private final ServiceClientProperties clientProperties;
    /** Organization of the cohort, sent as {@code organization_id} for the service principal. */
    private final CohortOrganizationResolver organizations;
    /** Clock used to evaluate cache age. */
    private final Clock clock;
    /** Last-known-good configuration indexed by cohort id. */
    private final Map<CacheKey, CachedConfig> cache = new ConcurrentHashMap<>();

    /**
     * Creates the adapter without an organization source.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient gateway service-token provider
     * @param gatewayProperties gateway configuration
     */
    public CoursesServiceGitCourseConfigAdapter(RestClient gatewayClient, ServiceTokenClient serviceTokenClient,
            ServiceClientProperties gatewayProperties) {
        this(gatewayClient, serviceTokenClient, gatewayProperties, CohortOrganizationResolver.NONE);
    }

    /**
     * Creates the production adapter.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient gateway service-token provider
     * @param gatewayProperties gateway configuration
     * @param cohortOrganizations organization of the cohort for the service-token read
     */
    @Autowired
    public CoursesServiceGitCourseConfigAdapter(@Qualifier("gatewayRestClient") RestClient gatewayClient,
            ServiceTokenClient serviceTokenClient, ServiceClientProperties gatewayProperties,
            CohortOrganizationResolver cohortOrganizations) {
        this.http = gatewayClient;
        this.tokens = serviceTokenClient;
        this.clientProperties = gatewayProperties;
        this.organizations = cohortOrganizations;
        this.clock = Clock.systemUTC();
        this.freshTtl = DEFAULT_FRESH_TTL;
        this.staleTtl = DEFAULT_STALE_TTL;
    }

    /**
     * Initializes deterministic cache dependencies for tests.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient service-token provider
     * @param gatewayProperties gateway configuration
     * @param timeSource clock used for deterministic cache age
     * @param freshCacheTtl fresh-cache lifetime
     * @param staleCacheTtl maximum stale-cache age
     */
    public CoursesServiceGitCourseConfigAdapter(RestClient gatewayClient, ServiceTokenClient serviceTokenClient,
            ServiceClientProperties gatewayProperties, Clock timeSource, Duration freshCacheTtl,
            Duration staleCacheTtl) {
        this(gatewayClient, serviceTokenClient, gatewayProperties, CohortOrganizationResolver.NONE, timeSource,
                freshCacheTtl, staleCacheTtl);
    }

    /**
     * Initializes deterministic cache dependencies and the organization source for tests.
     * @param gatewayClient gateway HTTP client
     * @param serviceTokenClient service-token provider
     * @param gatewayProperties gateway configuration
     * @param cohortOrganizations organization of the cohort for the service-token read
     * @param timeSource clock used for deterministic cache age
     * @param freshCacheTtl fresh-cache lifetime
     * @param staleCacheTtl maximum stale-cache age
     */
    public CoursesServiceGitCourseConfigAdapter(RestClient gatewayClient, ServiceTokenClient serviceTokenClient,
            ServiceClientProperties gatewayProperties, CohortOrganizationResolver cohortOrganizations,
            Clock timeSource, Duration freshCacheTtl, Duration staleCacheTtl) {
        this.http = gatewayClient;
        this.tokens = serviceTokenClient;
        this.clientProperties = gatewayProperties;
        this.organizations = cohortOrganizations;
        this.clock = timeSource;
        this.freshTtl = freshCacheTtl;
        this.staleTtl = staleCacheTtl;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitCourseConfig> findByCourseId(String courseId) {
        return Optional.empty();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitCourseConfig> findByCohortId(String cohortId) {
        if (cohortId == null || cohortId.isBlank()) {
            throw new IllegalStateException("A cohort id is required for Git configuration");
        }
        return findByCohortId(cohortId, organizationOf(cohortId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitCourseConfig> findByCohortId(String cohortId, UUID organizationId) {
        if (cohortId == null || cohortId.isBlank()) {
            throw new IllegalStateException("A cohort id is required for Git configuration");
        }
        if (organizationId == null) {
            throw new IllegalStateException("An organization is required for Git configuration");
        }
        CacheKey cacheKey = new CacheKey(cohortId, organizationId);
        CachedConfig cached = cache.get(cacheKey);
        Instant now = clock.instant();
        if (cached != null && now.isBefore(cached.freshUntil())) {
            return Optional.of(cached.config());
        }
        try {
            GitCourseConfig resolved = requestConfiguration(cohortId, organizationId);
            cache.put(cacheKey, new CachedConfig(resolved, organizationId, now.plus(freshTtl), now));
            return Optional.of(resolved);
        } catch (RestClientResponseException responseFailure) {
            return handleResponseFailure(cohortId, organizationId, cached, now, responseFailure);
        } catch (org.springframework.web.client.ResourceAccessException unavailable) {
            return staleOrThrow(cohortId, cached, now, unavailable);
        } catch (WorkspaceNotConfiguredException notConfigured) {
            // An explicit "disabled/incomplete" answer is a decision, so the
            // last-known-good value must not survive it.
            cache.remove(cacheKey);
            throw notConfigured;
        } catch (RestClientException | IllegalArgumentException malformed) {
            throw new ProviderTransientException("Courses returned an invalid Git configuration", malformed);
        }
    }

    private Optional<GitCourseConfig> handleResponseFailure(String cohortId, UUID organizationId,
            CachedConfig cached, Instant now, RestClientResponseException failure) {
        CacheKey cacheKey = new CacheKey(cohortId, organizationId);
        int status = failure.getStatusCode().value();
        if (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
            tokens.invalidate(AUDIENCE, SCOPE, organizationId);
            throw new ProviderAuthException("Courses rejected service authorization for Git configuration", failure);
        }
        if (status == HttpStatus.NOT_FOUND.value()) {
            // Unknown or inactive cohort is a definite answer: never serve the
            // stale value, not even on a later transient failure.
            cache.remove(cacheKey);
            throw new WorkspaceNotConfiguredException("The cohort is unknown or inactive", failure);
        }
        if (status == HttpStatus.CONFLICT.value()) {
            // The peer contract states 409 means no active Git integration: that is
            // the port's "not configured" answer, not a transport failure. The stale
            // value must not survive an explicit decision either.
            cache.remove(cacheKey);
            return Optional.empty();
        }
        if (failure.getStatusCode().is5xxServerError()) {
            return staleOrThrow(cohortId, cached, now, failure);
        }
        throw new ProviderTransientException("Courses returned an unavailable Git configuration", failure);
    }

    private Optional<GitCourseConfig> staleOrThrow(String cohortId, CachedConfig cached, Instant now,
            RuntimeException failure) {
        if (cached != null && now.isBefore(cached.fetchedAt().plus(staleTtl))) {
            reportStaleFallback(cohortId);
            return Optional.of(cached.config());
        }
        throw new ProviderTransientException("Courses Git configuration is unavailable", failure);
    }

    private GitCourseConfig requestConfiguration(String cohortId, UUID organizationId) {
        CourseGitResponse response = http.get()
                .uri(CohortOrganizationResolver.withOrganization(GIT_PATH, organizationId), cohortId)
                .header("Authorization", "Bearer " + tokens.tokenForGatewayPeer(AUDIENCE, SCOPE, organizationId))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve().body(CourseGitResponse.class);
        if (response == null || response.provider() == null || response.provider().isBlank()
                || response.organization() == null || response.organization().isBlank()
                || response.apiBaseUrl() == null || response.apiBaseUrl().isBlank()
                || response.enabled() == null || !response.enabled()) {
            throw new WorkspaceNotConfiguredException(
                    "Courses returned an incomplete or disabled cohort Git configuration");
        }
        GitProviderType provider = provider(response.provider());
        return new GitCourseConfig(provider, response.organization(), response.apiBaseUrl());
    }

    private UUID organizationOf(String cohortId) {
        try {
            return organizations.organizationOf(cohortId);
        } catch (DataAccessException failure) {
            throw new IllegalStateException("The cohort organization cannot be resolved", failure);
        }
    }

    private static GitProviderType provider(String providerName) {
        GitProviderType provider;
        try {
            provider = GitProviderType.valueOf(providerName);
        } catch (IllegalArgumentException unsupportedProvider) {
            throw new WorkspaceNotConfiguredException("Courses returned an unsupported Git provider",
                    unsupportedProvider);
        }
        if (provider != GitProviderType.GITHUB) {
            throw new WorkspaceNotConfiguredException("Courses returned an unsupported Git provider");
        }
        return provider;
    }

    private record CourseGitResponse(String provider, String organization, Boolean configured, Boolean enabled,
                                     @JsonProperty("api_base_url") String apiBaseUrl) { }

    /**
     * Emits a drift signal when a stale cache value is served.
     * @param cohortId cohort whose cached value is used
     */
    private static void reportStaleFallback(String cohortId) {
        LOGGER.warn("Using last-known-good Git configuration for cohort {} during Courses outage", cohortId);
    }

    private record CachedConfig(GitCourseConfig config, UUID organizationId, Instant freshUntil, Instant fetchedAt) { }

    /** Cache key includes the persisted organization owner.
     * @param cohortId the course cohort identifier
     * @param organizationId the persisted organization owner
     */
    private record CacheKey(String cohortId, UUID organizationId) { }
}
