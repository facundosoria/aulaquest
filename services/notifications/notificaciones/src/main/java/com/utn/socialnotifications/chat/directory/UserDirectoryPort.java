package com.utn.socialnotifications.chat.directory;

import java.util.List;
import java.util.UUID;

/**
 * Directory of users the chat module reads from the Users service (HU3/5 T04, HU3/4 T06).
 *
 * <p>It is a service-to-service contract: the chat module never stores user data, it asks Users for
 * what it needs. The implementation is the HTTP adapter; tests replace it with a stub.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface UserDirectoryPort {

    /**
     * Searches accounts by a free-text term.
     *
     * @param q search term, already validated by Users.
     * @param page zero-based page index.
     * @param size page size.
     * @param organizationId organization whose accounts are searched; Users never answers across organizations.
     * @return one page of active accounts.
     */
    DirectorySearchPage search(String q, int page, int size, UUID organizationId);

    /**
     * Looks up one account by id.
     *
     * @param userId account identifier.
     * @param organizationId organization the account must belong to.
     * @return the account, in any state except deleted.
     * @throws UserNotFoundException when the account does not exist in the organization or is deleted.
     */
    DirectoryLookup lookup(UUID userId, UUID organizationId);

    /**
     * Looks up accounts within a gateway-validated organization context.
     *
     * @param userIds identifiers to look up, at most 200.
     * @param organizationId organization whose membership must be checked.
     * @return one entry per id, with {@code found} false outside that organization.
     */
    List<DirectoryBatchEntry> byIds(List<UUID> userIds, UUID organizationId);
}
