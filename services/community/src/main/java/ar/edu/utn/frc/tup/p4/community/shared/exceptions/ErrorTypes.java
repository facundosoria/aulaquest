package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

/**
 * Catalogue of RFC 9457 error types. The {@code type} member of every problem
 * document is {@link #BASE_URI} followed by one of these slugs.
 */
public final class ErrorTypes {

    /** Base URI shared by every error type. */
    public static final String BASE_URI = "https://tpi.utn.frc/errors/";

    /** The requested resource does not exist. */
    public static final String NOT_FOUND = "not-found";

    /** The request carries no validated identity. */
    public static final String NOT_AUTHENTICATED = "not-authenticated";

    /** The caller is authenticated but not allowed to do this. */
    public static final String ACCESS_DENIED = "access-denied";

    /** The request body or parameters failed validation. */
    public static final String VALIDATION_FAILED = "validation-failed";

    /** The request conflicts with the current state of the resource. */
    public static final String CONFLICT = "conflict";

    /** The community is read-only, so it rejects writes. */
    public static final String COMMUNITY_READ_ONLY = "community-read-only";

    /** The cohort already has the maximum number of forums. */
    public static final String FORUM_LIMIT_REACHED = "forum-limit-reached";

    /** The forum is archived, so its threads reject participation writes. */
    public static final String FORUM_ARCHIVED = "forum-archived";

    /** A user tried to vote on their own content. */
    public static final String SELF_VOTE = "self-vote";

    /** A user tried to accept their own answer. */
    public static final String SELF_ACCEPTANCE = "self-acceptance";

    /** The attachment exceeds the allowed size. */
    public static final String ATTACHMENT_TOO_LARGE = "attachment-too-large";

    /** The attachment media type is not allowed. */
    public static final String ATTACHMENT_TYPE_NOT_ALLOWED = "attachment-type-not-allowed";

    /** The referenced challenge does not exist. */
    public static final String CHALLENGE_NOT_FOUND = "challenge-not-found";

    /** The referenced challenge is not published. */
    public static final String CHALLENGE_NOT_PUBLISHED = "challenge-not-published";

    /** The challenge resolution cannot be viewed yet. */
    public static final String RESOLUTION_NOT_ALLOWED_YET = "resolution-not-allowed-yet";

    /** The author's time to edit the content is over. */
    public static final String EDIT_WINDOW_EXPIRED = "edit-window-expired";

    /** A dependency is unavailable. */
    public static final String SERVICE_UNAVAILABLE = "service-unavailable";

    /** A dependency answered something unreadable. */
    public static final String BAD_GATEWAY = "bad-gateway";

    /** The request is malformed. */
    public static final String BAD_REQUEST = "bad-request";

    /** The HTTP method is not supported by the route. */
    public static final String METHOD_NOT_ALLOWED = "method-not-allowed";

    /** No representation matches the {@code Accept} header. */
    public static final String NOT_ACCEPTABLE = "not-acceptable";

    /** The request content type is not supported. */
    public static final String UNSUPPORTED_MEDIA_TYPE = "unsupported-media-type";

    /** Unexpected failure of this service. */
    public static final String INTERNAL_ERROR = "internal-error";

    private ErrorTypes() {
    }

    /**
     * Builds the full type URI of a slug.
     *
     * @param slug one of the constants of this class
     * @return the absolute type URI
     */
    public static String uri(final String slug) {
        return BASE_URI + slug;
    }
}
