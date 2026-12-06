package ar.edu.utn.frc.tup.p4.configs;

/**
 * Shared OpenAPI HTTP status codes and standard descriptions for documentation.
 */
public final class OpenApiResponses {

    /** OpenAPI HTTP 200 OK status code. */
    public static final String HTTP_OK = "200";

    /** OpenAPI HTTP 201 Created status code. */
    public static final String HTTP_CREATED = "201";

    /** OpenAPI HTTP 204 No Content status code. */
    public static final String HTTP_NO_CONTENT = "204";

    /** OpenAPI HTTP 400 Bad Request status code. */
    public static final String HTTP_BAD_REQUEST = "400";

    /** OpenAPI HTTP 401 Unauthorized status code. */
    public static final String HTTP_UNAUTHORIZED = "401";

    /** OpenAPI HTTP 403 Forbidden status code. */
    public static final String HTTP_FORBIDDEN = "403";

    /** OpenAPI HTTP 404 Not Found status code. */
    public static final String HTTP_NOT_FOUND = "404";

    /** OpenAPI HTTP 409 Conflict status code. */
    public static final String HTTP_CONFLICT = "409";

    /** OpenAPI HTTP 500 Internal Server Error status code. */
    public static final String HTTP_SERVER_ERROR = "500";

    /** OpenAPI HTTP 502 Bad Gateway status code. */
    public static final String HTTP_BAD_GATEWAY = "502";

    /** OpenAPI HTTP 503 Service Unavailable status code. */
    public static final String HTTP_SERVICE_UNAVAILABLE = "503";

    /**
     * OpenAPI description for bad request response.
     */
    public static final String BAD_REQUEST_DESC = "Bad request: invalid parameter format or payload";

    /**
     * OpenAPI description for unauthorized response.
     */
    public static final String UNAUTHORIZED_DESC = "No Gateway identity";

    /**
     * OpenAPI description for forbidden response.
     */
    public static final String FORBIDDEN_DESC = "Forbidden: insufficient permissions";

    /**
     * OpenAPI description for internal server error response.
     */
    public static final String SERVER_ERROR_DESC = "Internal server error";

    /**
     * OpenAPI description for bad gateway response when upstream rejects or
     * fails unexpectedly.
     */
    public static final String BAD_GATEWAY_DESC =
            "The LLM service (T07) answered an error or rejected the Backoffice credentials";

    /**
     * OpenAPI description for upstream service unavailable response.
     */
    public static final String UPSTREAM_UNAVAILABLE_DESC = "Upstream LLM service unavailable";

    /**
     * Constants holder: it must not be instantiated.
     */
    private OpenApiResponses() {
    }
}
