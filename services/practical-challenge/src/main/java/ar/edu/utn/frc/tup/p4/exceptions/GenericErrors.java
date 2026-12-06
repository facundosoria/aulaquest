package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

/**
 * The generic answers shared by the global advice and the {@code /error} controller: the code,
 * the legacy {@code type} slug and the fixed public message of each HTTP status. None of them
 * ever carries the message of an exception.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CyclomaticComplexity"})
final class GenericErrors {

    private GenericErrors() {
    }

    /**
     * Picks the generic code of an HTTP status.
     * @param status the HTTP status value
     * @return the generic code that describes it
     */
    static PracticalErrorCode codeFor(int status) {
        HttpStatus resolved = HttpStatus.resolve(status);
        if (resolved == null) {
            return status >= HttpStatus.INTERNAL_SERVER_ERROR.value()
                    ? PracticalErrorCode.INTERNAL_ERROR : PracticalErrorCode.BAD_REQUEST;
        }
        return switch (resolved) {
            case UNAUTHORIZED -> PracticalErrorCode.UNAUTHENTICATED;
            case FORBIDDEN -> PracticalErrorCode.FORBIDDEN;
            case NOT_FOUND -> PracticalErrorCode.ROUTE_NOT_FOUND;
            case METHOD_NOT_ALLOWED -> PracticalErrorCode.METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> PracticalErrorCode.NOT_ACCEPTABLE;
            case CONTENT_TOO_LARGE -> PracticalErrorCode.PAYLOAD_TOO_LARGE;
            case UNSUPPORTED_MEDIA_TYPE -> PracticalErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case TOO_MANY_REQUESTS -> PracticalErrorCode.RATE_LIMITED;
            case BAD_GATEWAY -> PracticalErrorCode.BAD_GATEWAY;
            case SERVICE_UNAVAILABLE -> PracticalErrorCode.SERVICE_UNAVAILABLE;
            case GATEWAY_TIMEOUT -> PracticalErrorCode.TIMEOUT;
            default -> resolved.is5xxServerError()
                    ? PracticalErrorCode.INTERNAL_ERROR : PracticalErrorCode.BAD_REQUEST;
        };
    }

    /**
     * Gives the legacy {@code type} slug of a generic code.
     * @param code the generic code
     * @return the slug appended to the shared type prefix
     */
    static String slugFor(PracticalErrorCode code) {
        return switch (code) {
            case ROUTE_NOT_FOUND -> "route-not-found";
            case NOT_FOUND -> "not-found";
            case METHOD_NOT_ALLOWED -> "method-not-allowed";
            case NOT_ACCEPTABLE -> "not-acceptable";
            case UNSUPPORTED_MEDIA_TYPE -> "unsupported-media-type";
            case PAYLOAD_TOO_LARGE -> "payload-too-large";
            case RATE_LIMITED -> "rate-limited";
            case SERVICE_UNAVAILABLE -> "service-unavailable";
            case BAD_GATEWAY -> "bad-gateway";
            case TIMEOUT -> "timeout";
            default -> code.legacySlug();
        };
    }

    /**
     * Gives the fixed public message of a generic code.
     * @param code the generic code
     * @return the message, free of any internal text
     */
    static String messageFor(PracticalErrorCode code) {
        return switch (code) {
            case UNAUTHENTICATED -> "Authentication is required to access this resource.";
            case FORBIDDEN -> "You do not have permission to access this resource.";
            case ROUTE_NOT_FOUND, NOT_FOUND -> "The requested resource does not exist.";
            case METHOD_NOT_ALLOWED -> "The HTTP method is not supported for this route.";
            case NOT_ACCEPTABLE -> "The requested representation is not available.";
            case UNSUPPORTED_MEDIA_TYPE -> "The content type of the request is not supported.";
            case PAYLOAD_TOO_LARGE -> "The request is larger than the server accepts.";
            case RATE_LIMITED -> "Too many requests. Try again later.";
            case BAD_GATEWAY -> "A service this one depends on failed.";
            case SERVICE_UNAVAILABLE -> "The service is temporarily unavailable.";
            case TIMEOUT -> "A service this one depends on did not answer in time.";
            case INTERNAL_ERROR -> "An unexpected error occurred.";
            default -> "The request is not valid.";
        };
    }

    /**
     * Builds the generic answer of an HTTP status.
     * @param status the HTTP status of the response
     * @param headers headers to keep from the original failure, such as {@code Allow}
     * @return the problem+json response
     */
    static ResponseEntity<ErrorApi> forStatus(HttpStatusCode status, HttpHeaders headers) {
        PracticalErrorCode code = codeFor(status.value());
        return response(status, code, messageFor(code), Map.of(), headers);
    }

    /**
     * Builds a generic problem+json response.
     * @param status the HTTP status of the response
     * @param code the generic code
     * @param message the fixed public message
     * @param params the camelCase params of the error
     * @param headers headers to keep from the original failure
     * @return the problem+json response
     */
    static ResponseEntity<ErrorApi> response(HttpStatusCode status, PracticalErrorCode code, String message,
            Map<String, Object> params, HttpHeaders headers) {
        HttpStatus resolved = HttpStatus.resolve(status.value()) == null
                ? HttpStatus.INTERNAL_SERVER_ERROR : HttpStatus.valueOf(status.value());
        ResponseEntity<ErrorApi> problem = ProblemResponses.coded(resolved, code, slugFor(code),
                resolved.getReasonPhrase(), message, params, List.of());
        return ResponseEntity.status(status).headers(headers).headers(problem.getHeaders()).body(problem.getBody());
    }
}
