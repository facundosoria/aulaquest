package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejectedException;
import com.utn.socialnotifications.chat.model.ModerationCopy;
import com.utn.socialnotifications.common.web.ErrorTypes;
import com.utn.socialnotifications.common.web.FieldErrors;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Error contract of every send-path refusal, shared by the REST advice and the STOMP handler so a
 * refusal reads the same on both transports: status, {@code code}, {@code params}, {@code errors} and
 * the legacy {@code reason}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SendRefusalProblems {

    /** Legacy field of the chat bodies. */
    public static final String REASON = "reason";

    /** Content field of the send body. */
    private static final String CONTENT = "content";

    private SendRefusalProblems() {
        // Static helpers only.
    }

    /**
     * A rule refused the sender. A closed room is 422, every other refusal is 403.
     *
     * @param exception refusal.
     * @return the problem builder.
     */
    public static Problems denied(final SendDeniedException exception) {
        HttpStatus status = exception.reason() == DenialReason.ROOM_CLOSED
                ? HttpStatus.UNPROCESSABLE_ENTITY : HttpStatus.FORBIDDEN;
        NotificationsErrorCode code = switch (exception.reason()) {
            case NOT_A_MEMBER -> NotificationsErrorCode.NOTIFICATIONS_CHAT_NOT_A_MEMBER;
            case ROOM_CLOSED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_ROOM_CLOSED;
            case ROOM_ARCHIVED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_ROOM_ARCHIVED;
            case NOT_ALLOWED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_SEND_NOT_ALLOWED;
            case NO_RULES -> NotificationsErrorCode.NOTIFICATIONS_CHAT_NO_RULES;
            case REQUEST_PENDING -> NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_PENDING;
            case REQUEST_DECLINED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_REQUEST_DECLINED;
            case PEER_BLOCKED -> NotificationsErrorCode.NOTIFICATIONS_CHAT_PEER_BLOCKED;
        };
        return refusal(status, code, exception.reason().name(), "The room does not accept messages from the caller.");
    }

    /**
     * The text filter refused the content. Blank, too long, an oversized client id and too many
     * mentions are field validation errors (400); anything that is not text is 422.
     *
     * @param exception refusal.
     * @return the problem builder.
     */
    public static Problems rejected(final ContentRejectedException exception) {
        String reason = exception.reason().name();
        Map<String, Object> entry = switch (exception.reason()) {
            case BLANK -> FieldErrors.entry(CONTENT, NotificationsErrorCode.VALIDATION_REQUIRED);
            case TOO_LONG -> FieldErrors.entry(CONTENT, NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", TextOnlyFilter.MAX_LENGTH));
            case INVALID_CLIENT_ID -> FieldErrors.entry("client_message_id", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", SendMessageUseCase.MAX_CLIENT_ID_LENGTH));
            case TOO_MANY_MENTIONS -> FieldErrors.entry("mentions", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MentionStage.MAX_MENTIONS));
            case UNSUPPORTED_CONTENT -> null;
        };
        if (entry == null) {
            return refusal(HttpStatus.UNPROCESSABLE_ENTITY, NotificationsErrorCode.NOTIFICATIONS_CHAT_UNSUPPORTED_CONTENT,
                    reason, "Only plain text can be sent.");
        }
        return Problems.of(NotificationsErrorCode.VALIDATION_ERROR)
                .type(ErrorTypes.VALIDATION)
                .title("Invalid request")
                .detail("The message has an invalid field.")
                .errors(List.of(entry))
                .legacy(REASON, reason);
    }

    /**
     * A reply that cannot be sent. A parent that contradicts the reply type is 400; a parent that is
     * not there for the sender, or a nested thread, is 422.
     *
     * @param exception refusal.
     * @return the problem builder.
     */
    public static Problems reply(final ReplyRejectedException exception) {
        String reason = exception.reason().name();
        return switch (exception.reason()) {
            case INVALID_REPLY -> refusal(HttpStatus.BAD_REQUEST, NotificationsErrorCode.NOTIFICATIONS_CHAT_INVALID_REPLY,
                    reason, "The reply type does not match the parent message.");
            case PARENT_NOT_FOUND -> refusal(HttpStatus.UNPROCESSABLE_ENTITY,
                    NotificationsErrorCode.NOTIFICATIONS_CHAT_REPLY_PARENT_NOT_FOUND, reason,
                    "The parent message is not available.");
            case NESTED_THREAD -> refusal(HttpStatus.UNPROCESSABLE_ENTITY,
                    NotificationsErrorCode.NOTIFICATIONS_CHAT_NESTED_THREAD, reason,
                    "Replies cannot be nested inside a thread.");
        };
    }

    /**
     * The sender is over the rate limit.
     *
     * @param exception refusal.
     * @return the problem builder, with {@code retryAfterSeconds} in params.
     */
    public static Problems rateLimited(final RateLimitedException exception) {
        return refusal(HttpStatus.TOO_MANY_REQUESTS, NotificationsErrorCode.NOTIFICATIONS_CHAT_RATE_LIMITED,
                "RATE_LIMITED", "Too many messages; wait before sending again.")
                .params(Map.of("retryAfterSeconds", exception.retryAfterSeconds()));
    }

    /**
     * Moderation blocked the text.
     *
     * @param exception refusal.
     * @return the problem builder, with the ids in params and the legacy {@code message_id}.
     */
    public static Problems blocked(final MessageBlockedException exception) {
        return Problems.of(NotificationsErrorCode.NOTIFICATIONS_CHAT_MESSAGE_BLOCKED)
                .detail(ModerationCopy.DELETED)
                .params(blockedParams(exception))
                .legacy(REASON, exception.getMessage())
                .legacy("message_id", exception.messageId().toString());
    }

    /**
     * Params of a blocked message: its id and the channel and client ids when known. Severity stays
     * off this map so the frontend never renders an internal moderation level.
     *
     * @param exception refusal.
     * @return camelCase params.
     */
    public static Map<String, Object> blockedParams(final MessageBlockedException exception) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("messageId", exception.messageId().toString());
        if (exception.channelId() != null) {
            params.put("channelId", exception.channelId().toString());
        }
        if (exception.clientMessageId() != null) {
            params.put("clientMessageId", exception.clientMessageId().toString());
        }
        return params;
    }

    private static Problems refusal(final HttpStatus status, final NotificationsErrorCode code, final String reason,
                                    final String detail) {
        return Problems.of(status, code).detail(detail).legacy(REASON, reason);
    }
}
