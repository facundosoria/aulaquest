package ar.edu.utn.frc.tup.p4.community.integration.roadmap;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Micro-to-micro client towards tpi-roadmap, through the gateway (D18). It reads the opening window
 * of a challenge in a course cohort, already resolved by Roadmap: its {@code until} is the instant
 * from which nobody in the cohort can open an attempt.
 *
 * <p>Error policy: a 404 (the challenge is in no node of the cohort) is an empty result; a 403, a
 * 5xx (503 included, when Courses is down behind Roadmap), a timeout, a token failure or an empty
 * body are a {@code CommunityException.serviceUnavailable}. Only successful answers are cached,
 * for a short time, so that a Roadmap change reaches the community soon.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RoadmapClient {

    /** Audience tpi-roadmap expects in the service token. */
    static final String AUDIENCE = "roadmap-service";

    /** Catalog scope that allows reading the opening window of a challenge. */
    static final String WINDOW_SCOPE = "roadmap.restrictions.read";

    /** Logger of the client. */
    private static final Logger LOG = LoggerFactory.getLogger(RoadmapClient.class);

    /** Seconds suggested in the retry-after header when tpi-roadmap is unavailable. */
    private static final int RETRY_AFTER_SECONDS = 30;

    /** Client-safe detail of the 503 raised when tpi-roadmap does not answer a valid window. */
    private static final String ROADMAP_UNAVAILABLE_DETAIL =
            "The roadmap service is not available. Try again later.";

    /** Gateway client. */
    private final RestClient restClient;

    /** Shared authz-starter provider of service tokens. */
    private final ServiceTokenProvider serviceTokenProvider;

    /** Windows by cohort and challenge. */
    private final Cache<WindowKey, ChallengeWindow> windowCache;

    /**
     * Creates the client.
     *
     * @param gatewayRestClient client whose base URL is the gateway
     * @param pServiceTokenProvider shared provider of service tokens
     * @param ttl how long a successful window is reused
     */
    public RoadmapClient(final RestClient gatewayRestClient,
            final ServiceTokenProvider pServiceTokenProvider,
            @Value("${app.cache.roadmap-window-ttl:1m}") final Duration ttl) {
        this.restClient = Objects.requireNonNull(gatewayRestClient, "gatewayRestClient must not be null");
        this.serviceTokenProvider = Objects.requireNonNull(pServiceTokenProvider,
                "serviceTokenProvider must not be null");
        this.windowCache = Caffeine.newBuilder().expireAfterWrite(ttl).build();
    }

    /**
     * Returns the opening window of a challenge in a course cohort, reusing the cached one.
     *
     * @param cohortId course cohort id ({@code courseCohortId} in the Roadmap path)
     * @param challengeId challenge id
     * @param organizationId organization that owns the cohort, asserted in the service token
     * @return the window, or empty when Roadmap answers 404
     * @throws CommunityException 404 without an organization, 503 when Roadmap does not answer a valid window
     */
    public Optional<ChallengeWindow> findWindow(final UUID cohortId, final UUID challengeId,
            final UUID organizationId) {
        final UUID resolvedOrganizationId = requireOrganization(organizationId);
        // A cohort belongs to exactly one organization, so the cache key does not need it.
        final WindowKey key = new WindowKey(cohortId, challengeId);
        final ChallengeWindow cached = windowCache.getIfPresent(key);
        if (cached != null) {
            return Optional.of(cached);
        }
        final String token = serviceToken(resolvedOrganizationId);
        final ChallengeWindow window;
        try {
            window = restClient.get()
                    .uri("/api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window",
                            cohortId, challengeId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(ChallengeWindow.class);
        } catch (final HttpClientErrorException.NotFound ex) {
            LOG.debug("Roadmap has no window for challenge {} in cohort {}", challengeId, cohortId);
            return Optional.empty();
        } catch (final RestClientException ex) {
            LOG.warn("Roadmap window query failed for challenge {} in cohort {}: {}",
                    challengeId, cohortId, ex.getMessage());
            throw unavailable(ex);
        }
        if (window == null) {
            LOG.warn("Roadmap answered an empty body for challenge {} in cohort {}", challengeId, cohortId);
            throw unavailable();
        }
        windowCache.put(key, window);
        return Optional.of(window);
    }

    /**
     * Forgets the cached window of a challenge in a cohort, so that the next query reaches Roadmap.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     */
    public void invalidate(final UUID cohortId, final UUID challengeId) {
        windowCache.invalidate(new WindowKey(cohortId, challengeId));
    }

    // Same generic 404 as UsersClient: no organization detail leaks.
    private static UUID requireOrganization(final UUID organizationId) {
        if (organizationId == null) {
            throw CommunityException.notFound("Resource not found");
        }
        return organizationId;
    }

    private String serviceToken(final UUID organizationId) {
        try {
            final String token = serviceTokenProvider.token(AUDIENCE, List.of(WINDOW_SCOPE), null, organizationId);
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("The service token for tpi-roadmap is null or blank");
            }
            return token;
        } catch (final RuntimeException ex) {
            LOG.warn("No service token for {}: {}", AUDIENCE, ex.getMessage());
            throw unavailable(ex);
        }
    }

    private static CommunityException unavailable() {
        return CommunityException.serviceUnavailable(ROADMAP_UNAVAILABLE_DETAIL, RETRY_AFTER_SECONDS, "roadmap");
    }

    private static CommunityException unavailable(final RuntimeException cause) {
        final CommunityException unavailable = unavailable();
        unavailable.initCause(cause);
        return unavailable;
    }

    /**
     * Cache key of a window.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     */
    private record WindowKey(UUID cohortId, UUID challengeId) {
    }
}
