package ar.edu.utn.frc.tup.p4.community.integration.users;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Mini profiles of users, fetched one by one through {@link UsersClient} and
 * cached by user id. Both answers of users-service are cached: the profile
 * and the 404. A failure is never cached and reaches the caller.
 */
@Component
public class UserMiniProfiles {

    /** Lifetime of the avatar and banner URLs users-service signs. */
    static final Duration SIGNED_URL_LIFETIME = Duration.ofHours(1);

    /** Upper bound of cached profiles, so memory stays bounded. */
    private static final long MAX_ENTRIES = 10_000L;

    /** Lookups through the gateway. */
    private final UsersClient users;

    /** Answers of users-service by user id; empty means it answered 404. */
    private final Cache<MiniProfileKey, Optional<UserMiniProfile>> cache;

    /** Organization context used to separate cached profile responses. */
    private final OrganizationPolicy organizationPolicy;

    /**
     * Creates the cache with the system clock.
     * @param usersClient lookups through the gateway
     * @param ttl how long an answer is reused
     * @param pOrganizationPolicy policy used to scope cached profile data
     */
    @Autowired
    public UserMiniProfiles(final UsersClient usersClient,
            @Value("${app.users.mini-profiles.ttl:50m}") final Duration ttl,
            final OrganizationPolicy pOrganizationPolicy) {
        this(usersClient, ttl, Ticker.systemTicker(), pOrganizationPolicy);
    }

    /**
     * Creates a cache with the default organization policy for direct callers.
     * @param usersClient lookups through the gateway
     * @param ttl how long an answer is reused
     */
    public UserMiniProfiles(final UsersClient usersClient, final Duration ttl) {
        this(usersClient, ttl, Ticker.systemTicker(), new OrganizationPolicy());
    }

    /**
     * Creates the cache with an explicit clock, so tests can expire entries.
     * @param usersClient lookups through the gateway
     * @param ttl how long an answer is reused
     * @param ticker clock of the cache
     */
    UserMiniProfiles(final UsersClient usersClient, final Duration ttl, final Ticker ticker) {
        this(usersClient, ttl, ticker, new OrganizationPolicy());
    }

    UserMiniProfiles(final UsersClient usersClient, final Duration ttl, final Ticker ticker,
            final OrganizationPolicy pOrganizationPolicy) {
        // A cached profile outliving its signed URLs would hand out broken avatars.
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(SIGNED_URL_LIFETIME) >= 0) {
            throw new IllegalArgumentException("app.users.mini-profiles.ttl must be positive and shorter than "
                    + SIGNED_URL_LIFETIME + ", the lifetime of the signed avatar URLs; got " + ttl);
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
     * Finds the mini profile of a user, from the cache while it is fresh.
     * @param userId id of the user
     * @return the profile, or empty when users-service does not show that account
     */
    // Not Cache.get(key, loader): the loader would hold a lock of the cache while
    // waiting on the gateway client (bounded by app.http.read-timeout). Two concurrent
    // misses of the same user cost two calls instead.
    public Optional<UserMiniProfile> find(final UUID userId) {
        return find(userId, organizationPolicy.forCurrentRequest());
    }

    /**
     * Finds a mini profile using an organization-scoped cache key.
     * @param userId user identifier
     * @param organizationId trusted caller organization
     * @return profile or an empty result for a missing/deactivated account
     */
    public Optional<UserMiniProfile> find(final UUID userId, final UUID organizationId) {
        final UUID resolvedOrganizationId = organizationPolicy.require(organizationId);
        final MiniProfileKey key = new MiniProfileKey(resolvedOrganizationId, userId);
        final Optional<UserMiniProfile> cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        final Optional<UserMiniProfile> answered = users.miniProfile(userId, resolvedOrganizationId);
        cache.put(key, answered);
        return answered;
    }

    /**
     * Forgets the cached profile of one user; the next lookup asks users-service.
     * @param userId user whose account changed
     */
    public void evict(final UUID userId) {
        cache.asMap().keySet().removeIf(key -> key.userId().equals(userId));
    }

    /** Organization-scoped entry for a user's mini profile.
     * @param organizationId organization owning the cached entry
     * @param userId user owning the mini profile
     */
    private record MiniProfileKey(UUID organizationId, UUID userId) {
    }
}
