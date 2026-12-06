package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

/**
 * Stable identifiers of every error this service answers. The front translates
 * by {@code code}, never by text, so a code is never renamed and never reused
 * for another meaning: a new case gets a new code. Business errors carry the
 * {@code COMMUNITY_} prefix, the field codes start with {@code VALIDATION_} and
 * the rest are generic.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ErrorCode {

    /** The requested resource does not exist. */
    NOT_FOUND,

    /** The caller is authenticated but not allowed to do this. */
    FORBIDDEN,

    /** The request carries no validated identity. */
    UNAUTHORIZED,

    /** The request body or parameters failed validation; see {@code errors}. */
    VALIDATION_ERROR,

    /** The request conflicts with the current state of the resource. */
    CONFLICT,

    /** The request is malformed. */
    BAD_REQUEST,

    /** The HTTP method is not supported by the route. */
    METHOD_NOT_ALLOWED,

    /** No representation matches the {@code Accept} header. */
    NOT_ACCEPTABLE,

    /** The request content type is not supported. */
    UNSUPPORTED_MEDIA_TYPE,

    /** Unexpected failure of this service. */
    INTERNAL_ERROR,

    /** A dependency is down; {@code params.dependency} names it. */
    SERVICE_UNAVAILABLE,

    /** A dependency answered something unreadable; {@code params.dependency} names it. */
    BAD_GATEWAY,

    /** The community is read-only, so it rejects writes. */
    COMMUNITY_READ_ONLY,

    /** The cohort already has the maximum number of forums; {@code params.max} is the limit. */
    COMMUNITY_FORUM_LIMIT_REACHED,

    /** The forum is archived, so its threads reject participation writes. */
    COMMUNITY_FORUM_ARCHIVED,

    /** A user tried to vote on their own content. */
    COMMUNITY_SELF_VOTE,

    /** A user tried to accept their own answer. */
    COMMUNITY_SELF_ACCEPTANCE,

    /** The attachment exceeds the allowed size; {@code params.max} is the limit in bytes. */
    COMMUNITY_ATTACHMENT_TOO_LARGE,

    /** The attachment media type is not allowed; {@code params.allowed} lists the accepted ones. */
    COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED,

    /** The referenced challenge does not exist. */
    COMMUNITY_CHALLENGE_NOT_FOUND,

    /** The referenced challenge is not published. */
    COMMUNITY_CHALLENGE_NOT_PUBLISHED,

    /** The challenge resolution cannot be viewed yet. */
    COMMUNITY_RESOLUTION_NOT_ALLOWED_YET,

    /** The author's time to edit the content is over; {@code params.minutes} is the window. */
    COMMUNITY_EDIT_WINDOW_EXPIRED,

    /** A required field is missing or blank. */
    VALIDATION_REQUIRED,

    /** A field is longer than allowed; {@code params.max} is the limit. */
    VALIDATION_TOO_LONG,

    /** A field is shorter than allowed; {@code params.min} is the limit. */
    VALIDATION_TOO_SHORT,

    /** A number is outside the allowed range; {@code params.min} and {@code params.max} bound it. */
    VALIDATION_OUT_OF_RANGE,

    /** A field does not have the expected format. */
    VALIDATION_INVALID_FORMAT,

    /** A field is invalid for a reason with no more specific code. */
    VALIDATION_INVALID
}
