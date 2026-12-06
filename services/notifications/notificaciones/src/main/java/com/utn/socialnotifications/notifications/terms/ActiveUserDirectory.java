package com.utn.socialnotifications.notifications.terms;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Source of the ids of active users in one organization or for platform-wide reconciliation, of every role.
 *
 * <p>tpi-users owns that list and exposes it through {@code GET /api/users/active-ids}, read by
 * {@link HttpActiveUserDirectory}. {@link UnconfiguredActiveUserDirectory} is wired only when the adapter
 * is disabled.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ActiveUserDirectory {

    /**
     * Tells whether the directory can be queried.
     *
     * @return false when the tpi-users adapter is disabled.
     */
    boolean isConfigured();

    /**
     * Fetches one page of active user ids for an organization.
     *
     * @param page zero-based page number.
     * @param size page size.
     * @param organizationId organization from the owning event.
     * @return the page.
     */
    ActiveUserPage fetch(int page, int size, UUID organizationId);

    /**
     * Fetches a page for platform-wide reconciliation jobs that enumerate every organization.
     *
     * @param page zero-based page number.
     * @param size page size.
     * @return the page.
     */
    default ActiveUserPage fetch(final int page, final int size) {
        return fetch(page, size, null);
    }

    /**
     * One page of active user ids.
     *
     * @param userIds ids in this page.
     * @param last whether this is the last page.
     * @param organizations organization of each id when the response includes it.
     */
    @SuppressWarnings("checkstyle:HiddenField")
    record ActiveUserPage(List<UUID> userIds, boolean last, Map<UUID, UUID> organizations) {

        /**
         * Keeps the map immutable and never null. Reassigning the component parameter is how a compact
         * constructor normalizes it, which PMD reads as an unused assignment.
         */
        @SuppressWarnings({"checkstyle:HiddenField", "PMD.UnusedAssignment"})
        public ActiveUserPage {
            organizations = organizations == null ? Map.of() : Map.copyOf(organizations);
        }

        /**
         * A page whose organizations are unknown.
         *
         * @param userIds ids in this page.
         * @param last whether this is the last page.
         */
        public ActiveUserPage(final List<UUID> userIds, final boolean last) {
            this(userIds, last, Map.of());
        }

        /**
         * Organization of one id of the page.
         *
         * @param userId user identifier.
         * @return its organization, or null when tpi-users did not name one.
         */
        public UUID organizationOf(final UUID userId) {
            return organizations.get(userId);
        }
    }
}
