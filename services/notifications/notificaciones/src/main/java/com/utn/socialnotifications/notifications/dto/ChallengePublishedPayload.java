package com.utn.socialnotifications.notifications.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload of a {@code CHALLENGE_PUBLISHED} event on {@code challenges.events}.
 *
 * <p>{@code studentUserIds} is the recipient roster supplied by the publisher. This service does
 * not look up comisión membership.</p>
 *
 * @param docenteId docente that published the desafío.
 * @param desafioId published desafío identifier.
 * @param comisionId comisión the desafío was published to.
 * @param title desafío title.
 * @param dueDate desafío due date.
 * @param customTeacherMessage optional docente-authored text. The spy REST field
 *     {@code customNotificationText} is mapped to this name before the event is built.
 * @param studentUserIds recipient student user identifiers.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ChallengePublishedPayload(
        UUID docenteId,
        UUID desafioId,
        UUID comisionId,
        String title,
        Instant dueDate,
        String customTeacherMessage,
        List<UUID> studentUserIds
) {
}
