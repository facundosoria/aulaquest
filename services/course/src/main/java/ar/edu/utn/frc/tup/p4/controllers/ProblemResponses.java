package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Builds the problem body every rejection answers with: RFC 9457 details served
 * as {@code application/problem+json} with a stable {@code code} under the
 * platform vocabulary, the {@code params} the frontend interpolates, an
 * {@code errors} list (empty unless the request failed validation) and the
 * {@code timestamp} of the failure. The legacy {@code type}, {@code message} and
 * {@code request_id} members are kept for compatibility.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ProblemResponses {

    private ProblemResponses() {
    }

    /**
     * Builds the problem shared by every rejection, deriving the generic
     * {@code code} from the status.
     *
     * @param status the rejected status
     * @param type the RFC 9457 type kept for compatibility
     * @param detail human-readable explanation specific to this occurrence
     * @param request current request, for instance and request id
     * @return the problem body ready to answer with
     */
    public static ProblemDetail problem(HttpStatusCode status, URI type, String detail,
            HttpServletRequest request) {
        return problem(status, type, ErrorTypes.codeFor(status), Map.of(), detail, request);
    }

    /**
     * Builds the problem shared by every rejection with an explicit business
     * {@code code} and its interpolation {@code params}.
     *
     * @param status the rejected status
     * @param type the RFC 9457 type kept for compatibility
     * @param code the stable error code a client branches on
     * @param params values the frontend interpolates for the code, may be null
     * @param detail human-readable explanation specific to this occurrence
     * @param request current request, for instance and request id
     * @return the problem body ready to answer with
     */
    public static ProblemDetail problem(HttpStatusCode status, URI type, String code,
            Map<String, Object> params, String detail, HttpServletRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(type);
        body.setTitle(titleOf(status));
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("code", code);
        body.setProperty("params", params == null ? Map.of() : params);
        body.setProperty("errors", List.of());
        body.setProperty("message", detail);
        body.setProperty("timestamp", now());
        String requestId = request.getHeader(IdentityHeaders.REQUEST_ID);
        if (requestId != null && !requestId.isBlank()) {
            body.setProperty("request_id", requestId);
        }
        return body;
    }

    /**
     * Builds the validation-failed problem the malformed request handlers share.
     *
     * @param detail human-readable explanation specific to this occurrence
     * @param request current request, for instance and request id
     * @return a 400 problem with the validation-error code
     */
    public static ProblemDetail badRequest(String detail, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION, detail, request);
    }

    /**
     * Current instant, in UTC and truncated to seconds, as the contract asks.
     *
     * @return the failure timestamp
     */
    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    }

    /**
     * Derives the human title from the status, without leaking internals.
     *
     * @param status the rejected status
     * @return the standard reason phrase for that status
     */
    public static String titleOf(HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        return known == null ? "Request failed" : known.getReasonPhrase();
    }

    /**
     * Names the type a path parameter was expected to convert to.
     *
     * @param exception the type mismatch that rejected the parameter
     * @return the expected simple type name, or a generic fallback
     */
    public static String expectedTypeOf(MethodArgumentTypeMismatchException exception) {
        Class<?> requiredType = exception.getRequiredType();
        return requiredType == null ? "a supported value" : requiredType.getSimpleName();
    }
}
