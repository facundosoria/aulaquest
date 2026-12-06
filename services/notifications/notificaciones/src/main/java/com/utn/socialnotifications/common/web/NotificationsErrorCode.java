package com.utn.socialnotifications.common.web;

import org.springframework.http.HttpStatus;

/**
 * Every error code this service emits, in the {@code code} field of a problem+json response or of an
 * {@code errors[]} entry (common error contract, RFC 9457).
 *
 * <p>The frontend picks the translated text by {@code code} alone, so a code means the same thing in
 * every service. Rules: a code is never renamed or reused; a code that stops being emitted is marked
 * {@link Deprecated}; a code is only added here once the service really emits it. Generic codes have no
 * prefix; business codes start with {@code NOTIFICATIONS_}.
 */
public enum NotificationsErrorCode {

    // ---- Generic codes shared by every service ----

    /** Bean Validation, unreadable body, bad parameter type, missing parameter or header. */
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST),

    /** A 400 that is not a field validation problem. */
    BAD_REQUEST(HttpStatus.BAD_REQUEST),

    /** The request carries no valid identity. */
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED),

    /** The caller is identified but not allowed. */
    FORBIDDEN(HttpStatus.FORBIDDEN),

    /** A resource reported as missing by the framework, not by a business rule. */
    NOT_FOUND(HttpStatus.NOT_FOUND),

    /** Organization-scoped requests must carry trusted organization context. */
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.NOT_FOUND),

    /** No route matches the path. */
    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The route exists but not for that verb. Params: {@code method}, {@code allowed}. */
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),

    /** The Accept header cannot be satisfied. */
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE),

    /** The Content-Type is not supported. */
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),

    /** The request body or upload is too large. */
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),

    /** The change conflicts with the stored state and no business code describes it. */
    CONFLICT(HttpStatus.CONFLICT),

    /** An asynchronous request timed out before producing a response. */
    TIMEOUT(HttpStatus.SERVICE_UNAVAILABLE),

    /** Unexpected failure. The response never carries internal details. */
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),

    // ---- Field codes, used in errors[] entries ----

    /** Field missing, null or blank. */
    VALIDATION_REQUIRED(HttpStatus.BAD_REQUEST),

    /** Field shorter than allowed. Params: {@code min}. */
    VALIDATION_TOO_SHORT(HttpStatus.BAD_REQUEST),

    /** Field longer than allowed. Params: {@code max}. */
    VALIDATION_TOO_LONG(HttpStatus.BAD_REQUEST),

    /** Number or date outside the allowed range. Params: {@code min}, {@code max}. */
    VALIDATION_OUT_OF_RANGE(HttpStatus.BAD_REQUEST),

    /** Field with the wrong format (UUID, date, pattern). */
    VALIDATION_INVALID_FORMAT(HttpStatus.BAD_REQUEST),

    /** Well-formed field whose value is not accepted. Params: {@code allowed} when known. */
    VALIDATION_INVALID_VALUE(HttpStatus.BAD_REQUEST),

    // ---- Notifications ----

    /** No mail delivery is recorded for that event. Params: {@code eventId}. */
    NOTIFICATIONS_MAIL_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** No bell notification with that id for the caller. */
    NOTIFICATIONS_USER_NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The course group asked about has no invite to offer: it is paused, emptied or gone. */
    NOTIFICATIONS_EXTERNAL_INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** No trigger with that id. Params: {@code triggerId}. */
    NOTIFICATIONS_TRIGGER_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** A trigger with that id already exists. Params: {@code triggerId}. */
    NOTIFICATIONS_TRIGGER_ALREADY_EXISTS(HttpStatus.CONFLICT),

    /** The template a trigger points at cannot be used. Params: {@code templateId}. */
    NOTIFICATIONS_INVALID_TEMPLATE_REFERENCE(HttpStatus.UNPROCESSABLE_ENTITY),

    /** A trigger update that changes nothing. */
    NOTIFICATIONS_TRIGGER_UPDATE_WITHOUT_CHANGE(HttpStatus.BAD_REQUEST),

    /** Another request changed the trigger first. */
    NOTIFICATIONS_TRIGGER_CONCURRENTLY_MODIFIED(HttpStatus.CONFLICT),

    /** The trigger is mandatory and cannot be disabled. */
    NOTIFICATIONS_SYSTEM_TRIGGER_CANNOT_BE_DISABLED(HttpStatus.CONFLICT),

    /** No template with that id. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** A template with that id already exists. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_ALREADY_EXISTS(HttpStatus.CONFLICT),

    /** Deprecated templates cannot be edited. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_DEPRECATED(HttpStatus.CONFLICT),

    /** The template has no draft version to approve. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_NO_DRAFT(HttpStatus.CONFLICT),

    /** The template has no approved version to deprecate. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_NO_APPROVED_VERSION(HttpStatus.CONFLICT),

    /** The event type of a template cannot change. Params: {@code templateId}. */
    NOTIFICATIONS_TEMPLATE_EVENT_TYPE_IMMUTABLE(HttpStatus.CONFLICT),

    /** The template breaks a syntax or domain rule. Each problem is an {@code errors[]} entry. */
    NOTIFICATIONS_TEMPLATE_INVALID(HttpStatus.BAD_REQUEST),

    /** Template entry: a placeholder opened and never closed. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_UNCLOSED_PLACEHOLDER(HttpStatus.BAD_REQUEST),

    /** Template entry: a closing brace without an opening one. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_UNEXPECTED_CLOSE(HttpStatus.BAD_REQUEST),

    /** Template entry: a placeholder inside another. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_NESTED_PLACEHOLDER(HttpStatus.BAD_REQUEST),

    /** Template entry: a placeholder without a variable name. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_EMPTY_VARIABLE(HttpStatus.BAD_REQUEST),

    /** Template entry: a variable name with forbidden characters. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_INVALID_VARIABLE_NAME(HttpStatus.BAD_REQUEST),

    /** Template entry: a variable used but not declared. Params: {@code position}. */
    NOTIFICATIONS_TEMPLATE_UNDECLARED_VARIABLE(HttpStatus.BAD_REQUEST),

    /** Template entry: a variable name tied to sensitive data. */
    NOTIFICATIONS_TEMPLATE_PROHIBITED_VARIABLE_NAME(HttpStatus.BAD_REQUEST),

    /** No governance alert with that id for the caller. */
    NOTIFICATIONS_GOVERNANCE_ALERT_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** No calibration state is projected for the course. */
    NOTIFICATIONS_COURSE_CALIBRATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    // ---- Notification categories (bell filter catalog) ----

    /** No category with that code. */
    NOTIFICATIONS_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** A category with that code already exists. */
    NOTIFICATIONS_CATEGORY_ALREADY_EXISTS(HttpStatus.CONFLICT),

    /** A category update that changes nothing. */
    NOTIFICATIONS_CATEGORY_UPDATE_WITHOUT_CHANGE(HttpStatus.BAD_REQUEST),

    /** OTHER is system-defined and cannot be disabled or deleted. */
    NOTIFICATIONS_SYSTEM_CATEGORY_PROTECTED(HttpStatus.CONFLICT),

    /** Another request changed the category catalog first. */
    NOTIFICATIONS_CATEGORY_CONCURRENTLY_MODIFIED(HttpStatus.CONFLICT),

    /** The notification type has no category mapping to remove. */
    NOTIFICATIONS_TYPE_MAPPING_NOT_FOUND(HttpStatus.NOT_FOUND),

    // ---- Chat: sending ----

    /** The caller is not a member of the room. Sent with 403 on send, 409 on room creation. */
    NOTIFICATIONS_CHAT_NOT_A_MEMBER(HttpStatus.FORBIDDEN),

    /** The room is closed for new messages. */
    NOTIFICATIONS_CHAT_ROOM_CLOSED(HttpStatus.UNPROCESSABLE_ENTITY),

    /** The room is archived. */
    NOTIFICATIONS_CHAT_ROOM_ARCHIVED(HttpStatus.FORBIDDEN),

    /** The room rules do not let the caller send. */
    NOTIFICATIONS_CHAT_SEND_NOT_ALLOWED(HttpStatus.FORBIDDEN),

    /** The room has no rules that allow sending. */
    NOTIFICATIONS_CHAT_NO_RULES(HttpStatus.FORBIDDEN),

    /** The content is not plain text (images, encoded data, code blocks). */
    NOTIFICATIONS_CHAT_UNSUPPORTED_CONTENT(HttpStatus.UNPROCESSABLE_ENTITY),

    /** The reply type contradicts the parent message. */
    NOTIFICATIONS_CHAT_INVALID_REPLY(HttpStatus.BAD_REQUEST),

    /** The parent of a reply is not visible to the caller. */
    NOTIFICATIONS_CHAT_REPLY_PARENT_NOT_FOUND(HttpStatus.UNPROCESSABLE_ENTITY),

    /** Replies cannot be nested inside a thread. */
    NOTIFICATIONS_CHAT_NESTED_THREAD(HttpStatus.UNPROCESSABLE_ENTITY),

    /** The sender is over the rate limit. Params: {@code retryAfterSeconds}. */
    NOTIFICATIONS_CHAT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),

    /** The same send is already being processed; retrying returns its result. */
    NOTIFICATIONS_CHAT_SEND_IN_PROGRESS(HttpStatus.CONFLICT),

    /** Moderation blocked the message. Params: {@code messageId}. */
    NOTIFICATIONS_CHAT_MESSAGE_BLOCKED(HttpStatus.UNPROCESSABLE_ENTITY),

    // ---- Chat: rooms ----

    /** A room with oneself. */
    NOTIFICATIONS_CHAT_SAME_ACTOR(HttpStatus.CONFLICT),

    /** The course of the room is not active. */
    NOTIFICATIONS_CHAT_COURSE_INACTIVE(HttpStatus.CONFLICT),

    /** The course of the room is archived. */
    NOTIFICATIONS_CHAT_COURSE_ARCHIVED(HttpStatus.CONFLICT),

    /** The rules do not allow this room. */
    NOTIFICATIONS_CHAT_CONVERSATION_NOT_ALLOWED(HttpStatus.CONFLICT),

    /** Two students who do not share an active cohort. */
    NOTIFICATIONS_CHAT_NOT_ELIGIBLE(HttpStatus.FORBIDDEN),

    /** An actor in the body that is not the authenticated caller. */
    NOTIFICATIONS_CHAT_ACTOR_MISMATCH(HttpStatus.FORBIDDEN),

    /** No room with that id. */
    NOTIFICATIONS_CHAT_CONVERSATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The caller is not a member of the course channel. */
    NOTIFICATIONS_CHAT_CHANNEL_ACCESS_DENIED(HttpStatus.FORBIDDEN),

    /** No chat message with that id. Params: {@code messageId}. */
    NOTIFICATIONS_CHAT_MESSAGE_NOT_FOUND(HttpStatus.NOT_FOUND),

    // ---- Chat: message requests ----

    /** The message request is still waiting for the recipient, so the requester may not write more. */
    NOTIFICATIONS_CHAT_REQUEST_PENDING(HttpStatus.FORBIDDEN),

    /** The recipient declined the message request, so the requester may not write until the cooldown ends. */
    NOTIFICATIONS_CHAT_REQUEST_DECLINED(HttpStatus.FORBIDDEN),

    /** No message request with that id for the caller. */
    NOTIFICATIONS_CHAT_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The message request was already accepted, so it cannot be declined. */
    NOTIFICATIONS_CHAT_REQUEST_ALREADY_DECIDED(HttpStatus.CONFLICT),

    // ---- Chat: friend group invitations ----

    /** No invitation to a friend group with that id for the caller. */
    NOTIFICATIONS_CHAT_INVITATION_NOT_FOUND(HttpStatus.NOT_FOUND),

    /** The invitation to a friend group was already accepted or declined. */
    NOTIFICATIONS_CHAT_INVITATION_ALREADY_DECIDED(HttpStatus.CONFLICT),

    // ---- Chat: users directory ----

    /** No account with that id in the Users service. */
    NOTIFICATIONS_CHAT_USER_NOT_FOUND(HttpStatus.NOT_FOUND),

    /**
     * Only students and professors browse the chat directory (the list and its course chips).
     * Params: {@code allowedRoles}.
     */
    NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY(HttpStatus.FORBIDDEN),

    /** The recipient has blocked the sender (HU-13 T03). */
    NOTIFICATIONS_CHAT_PEER_BLOCKED(HttpStatus.FORBIDDEN),

    /** The Users service could not be reached or answered badly. Sent with 502 or 503. */
    NOTIFICATIONS_DIRECTORY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),

    /** The Users service rate-limited the lookup. */
    NOTIFICATIONS_DIRECTORY_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS);

    /** Status the code is normally sent with. */
    private final HttpStatus status;

    NotificationsErrorCode(final HttpStatus defaultStatus) {
        this.status = defaultStatus;
    }

    /**
     * Gets the status the code is normally sent with.
     *
     * @return default HTTP status.
     */
    public HttpStatus status() {
        return status;
    }
}
