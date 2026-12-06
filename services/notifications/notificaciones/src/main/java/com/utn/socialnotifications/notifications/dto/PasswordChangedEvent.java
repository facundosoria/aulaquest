package com.utn.socialnotifications.notifications.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Internal DTO representing a password changed domain event.
 *
 * @param studentId identifier of the student who changed credentials.
 * @param organizationId organization the student belongs to.
 * @param changedAt timestamp when the password was updated in the database.
 */
@SuppressWarnings("PMD.CommentSize")
public record PasswordChangedEvent(UUID studentId, UUID organizationId, Instant changedAt) {

    /**
     * Compact constructor validating mandatory fields.
     */
    public PasswordChangedEvent {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(changedAt, "changedAt must not be null");
    }
}
