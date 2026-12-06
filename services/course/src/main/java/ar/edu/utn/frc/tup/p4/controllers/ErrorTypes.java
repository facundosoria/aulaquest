package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * The error type identifiers a client branches on. Every rejection answers
 * {@code application/problem+json} with a {@code type} under this namespace,
 * the same the API Gateway and the rest of the platform use, so the frontend
 * keeps one error branch instead of one per microservice. Never branch on the
 * HTTP status or the title: they are not stable across services.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ErrorTypes {

    /**
     * Common namespace for all problem type identifiers, shared with the API
     * Gateway. The last path segment is the slug a client branches on.
     */
    private static final String BASE = "https://tpi.utn.frc/errors/";

    /** Request validation failed (400). */
    public static final URI VALIDATION = URI.create(BASE + "validation");
    /** No valid identity reached the service (401). */
    public static final URI NOT_AUTHENTICATED = URI.create(BASE + "not-authenticated");
    /** The identity may not perform the operation (403). */
    public static final URI ACCESS_DENIED = URI.create(BASE + "access-denied");
    /** A service organization header disagrees with the query organization (403). */
    public static final URI ORGANIZATION_MISMATCH = URI.create(BASE + "organization-mismatch");
    /** A service request to a tenant route omitted its organization header (403). */
    public static final URI ORGANIZATION_REQUIRED = URI.create(BASE + "organization-required");
    /** The requested resource does not exist (404). */
    public static final URI RESOURCE_NOT_FOUND = URI.create(BASE + "resource-not-found");
    /** No route matches the requested path (404). */
    public static final URI ROUTE_NOT_FOUND = URI.create(BASE + "route-not-found");
    /** The HTTP verb is not allowed on that route (405). */
    public static final URI METHOD_NOT_ALLOWED = URI.create(BASE + "method-not-allowed");
    /** An agent request was rejected by a backend guard (400). */
    public static final URI AGENT_REQUEST_REJECTED = URI.create(BASE + "agent-request-rejected");
    /** The request conflicts with the current state (409). */
    public static final URI CONFLICT = URI.create(BASE + "conflict");
    /** The request Content-Type is not supported (415). */
    public static final URI UNSUPPORTED_MEDIA_TYPE = URI.create(BASE + "unsupported-media-type");
    /** The caller exceeded a rate or attempt limit (429). */
    public static final URI TOO_MANY_ATTEMPTS = URI.create(BASE + "too-many-attempts");
    /** An unexpected failure happened (500); internals are never leaked. */
    public static final URI UNEXPECTED_ERROR = URI.create(BASE + "unexpected-error");
    /** A downstream dependency is unavailable (502/503); the request is retryable. */
    public static final URI SERVICE_UNAVAILABLE = URI.create(BASE + "service-unavailable");

    private ErrorTypes() {
    }

    /**
     * Maps an HTTP status to the platform error type a client branches on.
     *
     * @param status the rejected status
     * @return the error type for that status
     */
    public static URI typeFor(HttpStatusCode status) {
        int value = status.value();
        if (value == HttpStatus.BAD_REQUEST.value()) {
            return VALIDATION;
        }
        if (value == HttpStatus.UNAUTHORIZED.value()) {
            return NOT_AUTHENTICATED;
        }
        if (value == HttpStatus.FORBIDDEN.value()) {
            return ACCESS_DENIED;
        }
        if (value == HttpStatus.NOT_FOUND.value()) {
            return RESOURCE_NOT_FOUND;
        }
        if (value == HttpStatus.METHOD_NOT_ALLOWED.value()) {
            return METHOD_NOT_ALLOWED;
        }
        if (value == HttpStatus.CONFLICT.value()) {
            return CONFLICT;
        }
        if (value == HttpStatus.UNSUPPORTED_MEDIA_TYPE.value()) {
            return UNSUPPORTED_MEDIA_TYPE;
        }
        if (value == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return TOO_MANY_ATTEMPTS;
        }
        if (value == HttpStatus.BAD_GATEWAY.value() || value == HttpStatus.SERVICE_UNAVAILABLE.value()) {
            return SERVICE_UNAVAILABLE;
        }
        return status.is5xxServerError() ? UNEXPECTED_ERROR : VALIDATION;
    }

    /**
     * Maps an HTTP status to the generic, shared error code a client branches on
     * when no business-specific code applies. The code is the stable contract
     * identifier; {@link #typeFor(HttpStatusCode) type} is kept only for
     * compatibility.
     *
     * @param status the rejected status
     * @return the generic error code for that status
     */
    public static String codeFor(HttpStatusCode status) {
        int value = status.value();
        if (value == HttpStatus.BAD_REQUEST.value()) {
            return CourseErrorCodeDto.VALIDATION_ERROR.getValue();
        }
        if (value == HttpStatus.UNAUTHORIZED.value()) {
            return CourseErrorCodeDto.UNAUTHENTICATED.getValue();
        }
        if (value == HttpStatus.FORBIDDEN.value()) {
            return CourseErrorCodeDto.FORBIDDEN.getValue();
        }
        if (value == HttpStatus.NOT_FOUND.value()) {
            return CourseErrorCodeDto.NOT_FOUND.getValue();
        }
        if (value == HttpStatus.METHOD_NOT_ALLOWED.value()) {
            return CourseErrorCodeDto.METHOD_NOT_ALLOWED.getValue();
        }
        if (value == HttpStatus.NOT_ACCEPTABLE.value()) {
            return CourseErrorCodeDto.NOT_ACCEPTABLE.getValue();
        }
        if (value == HttpStatus.CONFLICT.value()) {
            return CourseErrorCodeDto.CONFLICT.getValue();
        }
        if (value == HttpStatus.PAYLOAD_TOO_LARGE.value()) {
            return CourseErrorCodeDto.PAYLOAD_TOO_LARGE.getValue();
        }
        if (value == HttpStatus.UNSUPPORTED_MEDIA_TYPE.value()) {
            return CourseErrorCodeDto.UNSUPPORTED_MEDIA_TYPE.getValue();
        }
        if (value == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return CourseErrorCodeDto.RATE_LIMITED.getValue();
        }
        if (value == HttpStatus.BAD_GATEWAY.value()) {
            return CourseErrorCodeDto.BAD_GATEWAY.getValue();
        }
        if (value == HttpStatus.SERVICE_UNAVAILABLE.value()) {
            return CourseErrorCodeDto.SERVICE_UNAVAILABLE.getValue();
        }
        if (value == HttpStatus.GATEWAY_TIMEOUT.value()) {
            return CourseErrorCodeDto.TIMEOUT.getValue();
        }
        return status.is5xxServerError()
                ? CourseErrorCodeDto.INTERNAL_ERROR.getValue()
                : CourseErrorCodeDto.VALIDATION_ERROR.getValue();
    }

    /**
     * Builds the type of a state conflict whose reason is part of the contract,
     * so a client branches on the specific reason instead of the generic
     * {@link #CONFLICT}. The reason travels in {@code code} in UPPER_SNAKE_CASE
     * and becomes a kebab-case slug here, e.g. {@code PENDING_ENROLLMENTS} to
     * {@code https://tpi.utn.frc/errors/pending-enrollments}.
     *
     * @param reason conflict reason in UPPER_SNAKE_CASE
     * @return the error type for that reason
     */
    public static URI conflictOf(String reason) {
        return URI.create(BASE + reason.toLowerCase(Locale.ROOT).replace('_', '-'));
    }
}
