package ar.edu.utn.frc.tup.p4.community.integration.users;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Names and avatars of authors are resolved through {@link UsersClient} and
 * cached by organization and user id. A failure never reaches the caller:
 * the ids it could not resolve get {@link #FALLBACK}, which is not cached.
 */
@Component
public class UserDisplayNames {

    /** Name of an id that users-service does not know ({@code found=false}). */
    public static final String UNKNOWN = "Usuario desconocido";

    /** Name of an account whose status is not ACTIVE. */
    public static final String DEACTIVATED = "Usuario desactivado";

    /** Name shown when users-service could not answer; never cached. */
    public static final String FALLBACK = "Usuario";

    /** The only account status whose real name is shown. */
    private static final String ACTIVE = "ACTIVE";

    /** Upper bound of cached authors, so memory stays bounded. */
    private static final long MAX_ENTRIES = 10_000L;

    /** Logger of the author cache. */
    private static final Logger LOG = LoggerFactory.getLogger(UserDisplayNames.class);

    /** Batch lookups through the gateway. */
    private final UsersClient users;

    /** Authors users-service answered, by user id. */
    private final Cache<CacheKey, AuthorSummary> cache;

    /** Organization context used to prevent cache reuse across tenants. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Creates the cache with the system clock.
     * @param usersClient batch lookups through the gateway
     * @param ttl how long an answered author is reused
     * @param pOrganizationPolicy policy used to scope cached author data
     */
    @Autowired
    public UserDisplayNames(final UsersClient usersClient,
            @Value("${app.users.display-names.ttl:50m}") final Duration ttl,
            final OrganizationPolicy pOrganizationPolicy) {
        this(usersClient, ttl, Ticker.systemTicker(), pOrganizationPolicy);
    }

    /**
     * Creates a cache with the default organization policy for direct callers.
     * @param usersClient batch lookups through the gateway
     * @param ttl how long an answered author is reused
     */
    public UserDisplayNames(final UsersClient usersClient, final Duration ttl) {
        this(usersClient, ttl, Ticker.systemTicker(), new OrganizationPolicy());
    }

    /**
     * Creates the cache with an explicit clock, so tests can expire entries.
     * @param usersClient batch lookups through the gateway
     * @param ttl how long an answered author is reused
     * @param ticker clock of the cache
     */
    UserDisplayNames(final UsersClient usersClient, final Duration ttl, final Ticker ticker) {
        this(usersClient, ttl, ticker, new OrganizationPolicy());
    }

    UserDisplayNames(final UsersClient usersClient, final Duration ttl, final Ticker ticker,
            final OrganizationPolicy pOrganizationPolicy) {
        // A cached author outliving its signed URL would hand out a broken avatar.
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(UserMiniProfiles.SIGNED_URL_LIFETIME) >= 0) {
            throw new IllegalArgumentException("app.users.display-names.ttl must be positive and shorter than "
                    + UserMiniProfiles.SIGNED_URL_LIFETIME + ", the lifetime of the signed avatar URLs; got " + ttl);
        }
        this.users = usersClient;
        this.organizationPolicy = pOrganizationPolicy;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(ttl)
                .maximumSize(MAX_ENTRIES)
                .ticker(ticker)
                .build();
    }

    /**
     * Resolves authors. Only ids missing from the cache reach the network, in
     * batches of at most {@link UsersClient#BY_IDS_MAX_IDS}.
     * @param userIds ids to resolve; nulls and repeats are ignored
     * @return a name, and an avatar when known, for every requested id
     */
    public Map<UUID, AuthorSummary> resolve(final Collection<UUID> userIds) {
        final UUID organizationId = organizationPolicy.forCurrentRequest();
        final List<UUID> requested = userIds.stream().filter(Objects::nonNull).distinct().toList();
        final Map<UUID, AuthorSummary> authors = new HashMap<>();
        final List<CacheKey> keys = requested.stream()
                .map(userId -> new CacheKey(organizationId, userId))
                .toList();
        final Map<CacheKey, AuthorSummary> cachedAuthors = cache.getAllPresent(keys);
        final List<UUID> missing = new ArrayList<>();
        for (final CacheKey key : keys) {
            final UUID userId = key.userId();
            final AuthorSummary cached = cachedAuthors.get(key);
            if (cached == null) {
                missing.add(userId);
            } else {
                authors.put(userId, cached);
            }
        }
        for (int from = 0; from < missing.size(); from += UsersClient.BY_IDS_MAX_IDS) {
            authors.putAll(lookUp(missing.subList(from, Math.min(from + UsersClient.BY_IDS_MAX_IDS, missing.size())),
                    organizationId));
        }
        return Collections.unmodifiableMap(authors);
    }

    /**
     * Forgets the cached author of one user; the next lookup asks users-service.
     * @param userId user whose account changed
     */
    public void evict(final UUID userId) {
        cache.asMap().keySet().removeIf(key -> key.userId().equals(userId));
    }

    // One call when every author is active (HU-C5.2 CA3). The batch only finds
    // ACTIVE accounts, so its found=false ids ask the directory to tell an
    // unknown id from a deactivated account, as HU-C5.1 shows them.
    private Map<UUID, AuthorSummary> lookUp(final List<UUID> batch, final UUID organizationId) {
        final List<MiniProfileByIdRow> rows;
        try {
            rows = users.miniProfilesByIds(batch, organizationId);
        } catch (RuntimeException failure) {
            // Also the path while the scope or the endpoint is not deployed yet.
            // Names resolved here are cached without an avatar until the TTL ends.
            LOG.warn("users-service did not answer the mini profiles of {} users, showing names only: {}",
                    batch.size(), failure.toString());
            return namesOnly(batch, organizationId);
        }
        final Map<UUID, AuthorSummary> resolved = new HashMap<>();
        final List<UUID> notFound = new ArrayList<>();
        rows.stream().filter(row -> row.id() != null).forEach(row -> {
            if (row.found()) {
                resolved.put(row.id(), new AuthorSummary(fullName(row.firstNames(), row.lastNames()), row.avatarUrl()));
            } else {
                notFound.add(row.id());
            }
        });
        resolved.forEach((userId, summary) -> cache.put(new CacheKey(organizationId, userId), summary));
        if (!notFound.isEmpty()) {
            resolved.putAll(namesOnly(notFound, organizationId));
        }
        batch.forEach(id -> resolved.putIfAbsent(id, AuthorSummary.named(FALLBACK)));
        return resolved;
    }

    // Answered names are cached. Any failure (token, timeout, 4xx, 5xx, bad
    // body) leaves the ids on FALLBACK, uncached, so the next page retries:
    // names only decorate a listing and must never break it.
    private Map<UUID, AuthorSummary> namesOnly(final List<UUID> ids, final UUID organizationId) {
        final Map<UUID, AuthorSummary> resolved = new HashMap<>();
        try {
            users.usersByIds(ids, organizationId).stream()
                    .filter(row -> row.userId() != null)
                    .forEach(row -> resolved.put(row.userId(), AuthorSummary.named(displayName(row))));
            resolved.forEach((userId, summary) -> cache.put(new CacheKey(organizationId, userId), summary));
        } catch (RuntimeException failure) {
            LOG.warn("users-service did not resolve {} user names, showing '{}': {}",
                    ids.size(), FALLBACK, failure.toString());
        }
        ids.forEach(id -> resolved.putIfAbsent(id, AuthorSummary.named(FALLBACK)));
        return resolved;
    }

    private static String displayName(final UserByIdResponse row) {
        if (!row.found()) {
            return UNKNOWN;
        }
        if (!ACTIVE.equals(row.accountStatus())) {
            return DEACTIVATED;
        }
        return fullName(row.firstNames(), row.lastNames());
    }

    private static String fullName(final String firstNames, final String lastNames) {
        final String fullName = (Objects.toString(firstNames, "") + " " + Objects.toString(lastNames, "")).strip();
        return fullName.isEmpty() ? FALLBACK : fullName;
    }

    /** Organization-scoped entry for a user's directory display data.
     * @param organizationId organization owning the cached entry
     * @param userId user owning the display data
     */
    private record CacheKey(UUID organizationId, UUID userId) {
    }
}
