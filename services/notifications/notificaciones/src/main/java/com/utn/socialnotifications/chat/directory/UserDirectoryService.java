package com.utn.socialnotifications.chat.directory;

import java.util.List;
import java.util.UUID;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Cached access to the Users directory (HU3/5, T04; HU3/4, T06).
 *
 * <p>It lives in its own bean, apart from the HTTP adapter, on purpose: Spring's cache interceptor
 * only applies across bean boundaries. Every chat caller goes through here, so a repeated search or
 * lookup is answered from the cache, which is what keeps the latency budget without hammering
 * Users.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class UserDirectoryService {

    /** Directory adapter. */
    private final UserDirectoryPort port;

    /**
     * Creates the service.
     *
     * @param directoryPort directory adapter.
     */
    public UserDirectoryService(final UserDirectoryPort directoryPort) {
        this.port = directoryPort;
    }

    /**
     * Searches accounts by a free-text term, cached per term and page.
     *
     * @param q search term.
     * @param page zero-based page index.
     * @param size page size.
     * @param organizationId organization whose accounts are searched; part of the cache key.
     * @return one page of active accounts.
     */
    @Cacheable(cacheNames = UserDirectoryCacheConfig.SEARCH,
            key = "#organizationId + '|' + #q + '|' + #page + '|' + #size")
    public DirectorySearchPage search(final String q, final int page, final int size, final UUID organizationId) {
        return port.search(q, page, size, organizationId);
    }

    /**
     * Looks up one account by id, cached per id.
     *
     * @param userId account identifier.
     * @param organizationId organization the account must belong to; part of the cache key.
     * @return the account.
     * @throws UserNotFoundException when the account does not exist in the organization or is deleted.
     */
    @Cacheable(cacheNames = UserDirectoryCacheConfig.LOOKUP, key = "#organizationId + '|' + #userId")
    public DirectoryLookup lookup(final UUID userId, final UUID organizationId) {
        return port.lookup(userId, organizationId);
    }

    /**
     * Looks up several accounts in a validated organization context, with a separate cache key per organization.
     *
     * @param userIds identifiers to look up.
     * @param organizationId organization whose membership must be checked.
     * @return one entry per id, with {@code found} false outside that organization.
     */
    @Cacheable(cacheNames = UserDirectoryCacheConfig.BY_IDS,
            key = "#organizationId.toString() + '|' + #userIds")
    public List<DirectoryBatchEntry> byIds(final List<UUID> userIds, final UUID organizationId) {
        return port.byIds(userIds, organizationId);
    }
}
