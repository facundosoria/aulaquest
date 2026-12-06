package com.utn.socialnotifications.chat.directory;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Display names for the copy of chat notifications, such as "Ana Pérez te mencionó en el chat grupal".
 *
 * <p>Users is another service reached over HTTP, so it may be down, slow or deploying, or the account
 * may be gone. A name it cannot give now is simply absent: the caller writes a neutral word instead and
 * the notification still goes out. Answers come through {@link UserDirectoryService}, cached per id.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AuthorNames {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuthorNames.class);

    /** Cached Users directory. */
    private final UserDirectoryService directory;

    /**
     * Creates the lookup.
     *
     * @param userDirectory cached Users directory.
     */
    public AuthorNames(final UserDirectoryService userDirectory) {
        this.directory = userDirectory;
    }

    /**
     * Name to show for a person.
     *
     * @param userId person, possibly null.
     * @return the display name, or the given and family names; empty when Users gives none.
     */
    public Optional<String> nameOf(final UUID userId) {
        return nameOf(userId, null);
    }

    /**
     * Name to show for a person, restricted to the event's organization.
     *
     * @param userId person, possibly null.
     * @param organizationId organization from the persisted chat event.
     * @return the display name, or the given and family names; empty when Users gives none.
     */
    public Optional<String> nameOf(final UUID userId, final UUID organizationId) {
        if (userId == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(directory.lookup(userId, organizationId)).flatMap(AuthorNames::displayName);
        } catch (RuntimeException ex) {
            LOGGER.debug("No display name for user {}", userId, ex);
            return Optional.empty();
        }
    }

    private static Optional<String> displayName(final DirectoryLookup account) {
        final String full = trimmed(account.fullName());
        if (!full.isEmpty()) {
            return Optional.of(full);
        }
        final String joined = (trimmed(account.firstNames()) + " " + trimmed(account.lastNames())).trim();
        return joined.isEmpty() ? Optional.empty() : Optional.of(joined);
    }

    private static String trimmed(final String value) {
        return value == null ? "" : value.trim();
    }
}
