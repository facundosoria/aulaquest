package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Business error carrying its RFC 9457 type slug, HTTP status and a
 * client-safe detail. Create it through the static factories.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CommunityException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Slug of the error type (see {@link ErrorTypes}). */
    private final String type;

    /** HTTP status of the response. */
    private final HttpStatus status;

    /** Seconds to wait before retrying, or {@code null}. */
    private final Integer retryAfterSeconds;

    /** Stable identifier the front translates by. */
    private final ErrorCode code;

    /** Values the translated message interpolates; empty when there are none. */
    private final Map<String, Object> params;

    /**
     * Creates an exception without retry hint. Private on purpose: slugs come
     * only from the catalogue, through the static factories.
     *
     * @param typeSlug   slug of the error type
     * @param httpStatus HTTP status
     * @param detail     client-safe description
     * @param errorCode  stable code the front translates by
     */
    private CommunityException(final String typeSlug, final HttpStatus httpStatus, final String detail,
            final ErrorCode errorCode) {
        this(typeSlug, httpStatus, detail, null, errorCode, Map.of());
    }

    private CommunityException(final String typeSlug, final HttpStatus httpStatus, final String detail,
            final Integer retryAfter, final ErrorCode errorCode, final Map<String, Object> errorParams) {
        super(detail);
        this.type = typeSlug;
        this.status = httpStatus;
        this.retryAfterSeconds = retryAfter;
        this.code = errorCode;
        this.params = Map.copyOf(errorParams);
    }

    /**
     * Resource not found (404).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException notFound(final String detail) {
        return new CommunityException(ErrorTypes.NOT_FOUND, HttpStatus.NOT_FOUND, detail, ErrorCode.NOT_FOUND);
    }

    /**
     * Access denied (403).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException accessDenied(final String detail) {
        return new CommunityException(ErrorTypes.ACCESS_DENIED, HttpStatus.FORBIDDEN, detail, ErrorCode.FORBIDDEN);
    }

    /**
     * Validation failed (422).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException validationFailed(final String detail) {
        return new CommunityException(ErrorTypes.VALIDATION_FAILED, HttpStatus.UNPROCESSABLE_CONTENT, detail,
                ErrorCode.VALIDATION_ERROR);
    }

    /**
     * State conflict (409).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException conflict(final String detail) {
        return new CommunityException(ErrorTypes.CONFLICT, HttpStatus.CONFLICT, detail, ErrorCode.CONFLICT);
    }

    /**
     * Write on an archived forum (409), with its own type and code so the client does not
     * confuse it with the generic conflict of a locked post.
     *
     * @return the exception
     */
    public static CommunityException forumArchived() {
        return new CommunityException(ErrorTypes.FORUM_ARCHIVED, HttpStatus.CONFLICT,
                "The forum is archived and read-only", ErrorCode.COMMUNITY_FORUM_ARCHIVED);
    }

    /**
     * Community is read-only (409).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException communityReadOnly(final String detail) {
        return new CommunityException(ErrorTypes.COMMUNITY_READ_ONLY, HttpStatus.CONFLICT, detail,
                ErrorCode.COMMUNITY_READ_ONLY);
    }

    /**
     * The cohort already has the maximum number of forums (409), telling the client the limit.
     *
     * @param detail client-safe description
     * @param max    largest number of forums a cohort may have
     * @return the exception
     */
    public static CommunityException forumLimitReached(final String detail, final int max) {
        return new CommunityException(ErrorTypes.FORUM_LIMIT_REACHED, HttpStatus.CONFLICT, detail, null,
                ErrorCode.COMMUNITY_FORUM_LIMIT_REACHED, Map.of("max", max));
    }

    /**
     * Vote on own content (422).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException selfVote(final String detail) {
        return new CommunityException(ErrorTypes.SELF_VOTE, HttpStatus.UNPROCESSABLE_CONTENT, detail,
                ErrorCode.COMMUNITY_SELF_VOTE);
    }

    /**
     * Acceptance of own answer is forbidden (422).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException selfAcceptance(final String detail) {
        return new CommunityException(ErrorTypes.SELF_ACCEPTANCE, HttpStatus.UNPROCESSABLE_CONTENT, detail,
                ErrorCode.COMMUNITY_SELF_ACCEPTANCE);
    }

    /**
     * Attachment too large (413).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException attachmentTooLarge(final String detail) {
        return new CommunityException(ErrorTypes.ATTACHMENT_TOO_LARGE, HttpStatus.CONTENT_TOO_LARGE, detail,
                ErrorCode.COMMUNITY_ATTACHMENT_TOO_LARGE);
    }

    /**
     * Attachment too large (413), telling the client the limit.
     *
     * @param detail   client-safe description
     * @param maxBytes largest accepted size, in bytes
     * @return the exception
     */
    public static CommunityException attachmentTooLarge(final String detail, final long maxBytes) {
        return new CommunityException(ErrorTypes.ATTACHMENT_TOO_LARGE, HttpStatus.CONTENT_TOO_LARGE, detail,
                null, ErrorCode.COMMUNITY_ATTACHMENT_TOO_LARGE, Map.of("max", maxBytes));
    }

    /**
     * Attachment type not allowed (415).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException attachmentTypeNotAllowed(final String detail) {
        return new CommunityException(ErrorTypes.ATTACHMENT_TYPE_NOT_ALLOWED,
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, detail, ErrorCode.COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED);
    }

    /**
     * Attachment type not allowed (415), telling the client which types are.
     *
     * @param detail  client-safe description
     * @param allowed accepted media types
     * @return the exception
     */
    public static CommunityException attachmentTypeNotAllowed(final String detail, final List<String> allowed) {
        return new CommunityException(ErrorTypes.ATTACHMENT_TYPE_NOT_ALLOWED,
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, detail, null,
                ErrorCode.COMMUNITY_ATTACHMENT_TYPE_NOT_ALLOWED, Map.of("allowed", List.copyOf(allowed)));
    }

    /**
     * The author's time to edit the content is over (409), telling the client the window.
     *
     * @param detail  client-safe description
     * @param minutes length of the edit window, in minutes
     * @return the exception
     */
    public static CommunityException editWindowExpired(final String detail, final long minutes) {
        return new CommunityException(ErrorTypes.EDIT_WINDOW_EXPIRED, HttpStatus.CONFLICT, detail, null,
                ErrorCode.COMMUNITY_EDIT_WINDOW_EXPIRED, Map.of("minutes", minutes));
    }

    /**
     * Challenge not found (422).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException challengeNotFound(final String detail) {
        return new CommunityException(ErrorTypes.CHALLENGE_NOT_FOUND, HttpStatus.UNPROCESSABLE_CONTENT, detail,
                ErrorCode.COMMUNITY_CHALLENGE_NOT_FOUND);
    }

    /**
     * Challenge not published (422).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException challengeNotPublished(final String detail) {
        return new CommunityException(ErrorTypes.CHALLENGE_NOT_PUBLISHED, HttpStatus.UNPROCESSABLE_CONTENT, detail,
                ErrorCode.COMMUNITY_CHALLENGE_NOT_PUBLISHED);
    }

    /**
     * Resolution not visible yet (403).
     *
     * @param detail client-safe description
     * @return the exception
     */
    public static CommunityException resolutionNotAllowedYet(final String detail) {
        return new CommunityException(ErrorTypes.RESOLUTION_NOT_ALLOWED_YET, HttpStatus.FORBIDDEN, detail,
                ErrorCode.COMMUNITY_RESOLUTION_NOT_ALLOWED_YET);
    }

    /**
     * Dependency unavailable (503).
     *
     * @param detail            client-safe description
     * @param retryAfterSeconds seconds to wait before retrying, or {@code null}
     * @return the exception
     */
    public static CommunityException serviceUnavailable(final String detail, final Integer retryAfterSeconds) {
        return new CommunityException(ErrorTypes.SERVICE_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE, detail,
                retryAfterSeconds, ErrorCode.SERVICE_UNAVAILABLE, Map.of());
    }

    /**
     * Dependency unavailable (503), naming the dependency that is down.
     *
     * @param detail            client-safe description
     * @param retryAfterSeconds seconds to wait before retrying, or {@code null}
     * @param dependency        short name of the dependency ({@code courses}, {@code identity}, ...)
     * @return the exception
     */
    public static CommunityException serviceUnavailable(final String detail, final Integer retryAfterSeconds,
            final String dependency) {
        return new CommunityException(ErrorTypes.SERVICE_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE, detail,
                retryAfterSeconds, ErrorCode.SERVICE_UNAVAILABLE, Map.of("dependency", dependency));
    }

    /**
     * A dependency answered something this service cannot read (502).
     *
     * @param detail     client-safe description
     * @param dependency short name of the dependency ({@code courses}, {@code identity}, ...)
     * @return the exception
     */
    public static CommunityException badGateway(final String detail, final String dependency) {
        return new CommunityException(ErrorTypes.BAD_GATEWAY, HttpStatus.BAD_GATEWAY, detail, null,
                ErrorCode.BAD_GATEWAY, Map.of("dependency", dependency));
    }

    /**
     * Returns the error type slug.
     *
     * @return the slug
     */
    public String getType() {
        return type;
    }

    /**
     * Returns the HTTP status.
     *
     * @return the status
     */
    public HttpStatus getStatus() {
        return status;
    }

    /**
     * Returns the stable code the front translates by.
     *
     * @return the code
     */
    public ErrorCode getCode() {
        return code;
    }

    /**
     * Returns the values the translated message interpolates.
     *
     * @return immutable params, empty when there are none
     */
    public Map<String, Object> getParams() {
        return params;
    }

    /**
     * Returns the retry hint.
     *
     * @return seconds to wait, or {@code null}
     */
    public Integer getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
