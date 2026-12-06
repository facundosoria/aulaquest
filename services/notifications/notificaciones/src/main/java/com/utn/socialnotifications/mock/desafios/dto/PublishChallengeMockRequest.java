package com.utn.socialnotifications.mock.desafios.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Body of the desafío-publish spy.
 *
 * @param docenteId docente publishing the desafío.
 * @param comisionId comisión the desafío is published to.
 * @param title desafío title, at most {@link #TITLE_MAX_LENGTH} characters.
 * @param dueDate desafío due date.
 * @param customNotificationText optional docente-authored text, at most
 *     {@link #CUSTOM_TEXT_MAX_LENGTH} characters. Mapped to {@code customTeacherMessage} on the bus.
 * @param studentUserIds recipient student user identifiers. At least one.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PublishChallengeMockRequest(
        @NotNull UUID docenteId,
        @NotNull UUID comisionId,
        @NotBlank @Size(max = PublishChallengeMockRequest.TITLE_MAX_LENGTH) String title,
        @NotNull Instant dueDate,
        @Size(max = PublishChallengeMockRequest.CUSTOM_TEXT_MAX_LENGTH) String customNotificationText,
        @NotEmpty List<UUID> studentUserIds
) {

    /** Desafío title maximum length. */
    public static final int TITLE_MAX_LENGTH = 150;

    /** Custom notification text maximum length. */
    public static final int CUSTOM_TEXT_MAX_LENGTH = 300;
}
