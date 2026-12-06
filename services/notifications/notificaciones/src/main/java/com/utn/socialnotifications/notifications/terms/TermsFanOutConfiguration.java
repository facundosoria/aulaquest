package com.utn.socialnotifications.notifications.terms;

import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import com.utn.socialnotifications.chat.directory.UserDirectoryService;
import com.utn.socialnotifications.common.security.EventOrganization;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Configuration and organization-aware recipient helpers for terms fan-out. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TermsFanOutConfiguration {

    /** Maximum user ids accepted by one Users membership lookup. */
    private static final int DIRECTORY_BATCH_SIZE = 200;

    /** Organization membership lookup. */
    private final UserDirectoryService userDirectoryService;

    /** Users requested per directory page. */
    private final int usersPerPage;

    /**
     * Creates the terms fan-out configuration.
     *
     * @param userDirectory organization membership lookup.
     * @param fanOutPageSize users requested per directory page.
     */
    public TermsFanOutConfiguration(final UserDirectoryService userDirectory,
                                    @Value("${app.notifications.terms.fan-out-page-size:500}")
                                    final int fanOutPageSize) {
        this.userDirectoryService = Objects.requireNonNull(userDirectory, "userDirectory must not be null");
        this.usersPerPage = fanOutPageSize;
    }

    /**
     * Requires the organization of the event.
     *
     * @param eventOrganizationId event organization identifier.
     * @return the event organization.
     */
    public UUID resolveOrganization(final UUID eventOrganizationId) {
        return EventOrganization.require(eventOrganizationId);
    }

    /**
     * Returns the configured active-user page size.
     *
     * @return users per page.
     */
    public int pageSize() {
        return usersPerPage;
    }

    /**
     * Verifies that users in the active-user page still belong to the event organization.
     *
     * @param userIds active users returned for the event organization.
     * @param organizationId event organization.
     * @return users Users confirms belong to the organization.
     */
    public List<UUID> usersInOrganization(final List<UUID> userIds, final UUID organizationId) {
        if (userIds.isEmpty()) {
            return userIds;
        }
        List<UUID> verified = new ArrayList<>();
        for (int offset = 0; offset < userIds.size(); offset += DIRECTORY_BATCH_SIZE) {
            List<UUID> batch = userIds.subList(offset, Math.min(offset + DIRECTORY_BATCH_SIZE, userIds.size()));
            userDirectoryService.byIds(batch, organizationId).stream()
                    .filter(DirectoryBatchEntry::found)
                    .map(DirectoryBatchEntry::userId)
                    .filter(batch::contains)
                    .forEach(verified::add);
        }
        return List.copyOf(verified);
    }
}
