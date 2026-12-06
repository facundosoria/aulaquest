package com.utn.socialnotifications.notifications.integration.profile;

import java.time.Instant;
import java.util.UUID;

/**
 * DTO representing the onboarding and profile status of an active student.
 * Decouples the delivery mechanism from the notification logic.
 *
 * @param studentId target student identifier.
 * @param organizationId organization the student belongs to.
 * @param firstLoginAt timestamp of first login, null if never logged in.
 * @param profileCompleted true if all mandatory profile fields are completed.
 * @param tourCompletedAt timestamp of tour completion, null if pending.
 */
@SuppressWarnings("PMD.CommentSize")
public record StudentAccountStatus(
        UUID studentId,
        UUID organizationId,
        Instant firstLoginAt,
        boolean profileCompleted,
        Instant tourCompletedAt) {
}
