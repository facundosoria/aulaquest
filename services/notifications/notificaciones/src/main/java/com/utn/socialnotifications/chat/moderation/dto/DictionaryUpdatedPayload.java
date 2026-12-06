package com.utn.socialnotifications.chat.moderation.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Event payload indicating that the moderation dictionary was updated by an administrator.
 *
 * @param patternVersion active version identifier of the pattern catalog.
 * @param action type of update (e.g., ADDED, REMOVED, RELOAD).
 * @param termId identifier of the affected term, if applicable.
 * @param updatedAt timestamp when the change was performed.
 */
@SuppressWarnings("PMD.CommentSize")
public record DictionaryUpdatedPayload(
        String patternVersion,
        String action,
        UUID termId,
        Instant updatedAt
) {
}
