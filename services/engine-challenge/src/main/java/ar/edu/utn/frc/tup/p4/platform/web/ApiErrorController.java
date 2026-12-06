package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.platform.web.dto.ProblemLabels;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Map;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Renders every error dispatch as RFC 9457 problem+json, never as HTML. */
@RestController
public class ApiErrorController implements ErrorController {

    /** Shared RFC 9457 response factory. */
    private final ProblemDetailsFactory problems;

    /**
     * Creates the API error controller.
     *
     * @param factory shared RFC 9457 response factory
     */
    public ApiErrorController(ProblemDetailsFactory factory) {
        this.problems = factory;
    }

    /**
     * Answers any unhandled failure with a sanitized problem+json body.
     *
     * @param request servlet request carrying the error attributes
     * @return sanitized problem response
     */
    @RequestMapping("/error")
    public ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
        HttpStatus status = resolve(request);
        ProblemLabels parts = parts(status);
        // A 404 reaching /error is an unknown path, not a missing resource.
        EngineErrorCode code = status == HttpStatus.NOT_FOUND
                ? EngineErrorCode.ROUTE_NOT_FOUND : EngineErrorCode.forStatus(status);
        // A 405 names the verb it received, like the MVC handler does.
        Map<String, Object> params = status == HttpStatus.METHOD_NOT_ALLOWED
                ? Map.of("method", request.getMethod()) : Map.of();
        ProblemDetail problem = problems.create(
                status, parts.type(), parts.title(), parts.detail(), request, code, params);
        Object errorUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        if (errorUri instanceof String path) {
            problem.setInstance(URI.create(path));
        }
        return problems.entity(problem);
    }

    private static HttpStatus resolve(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        if (code instanceof Integer statusCode) {
            HttpStatus resolved = HttpStatus.resolve(statusCode);
            if (resolved != null) {
                return resolved;
            }
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private static ProblemLabels parts(HttpStatus status) {
        return switch (status) {
            case UNAUTHORIZED -> new ProblemLabels("not-authenticated", "Not authenticated",
                    "A valid identity is required for this request.");
            case FORBIDDEN -> new ProblemLabels("access-denied", "Access denied",
                    "You do not have permission for this operation.");
            case NOT_FOUND -> new ProblemLabels("route-not-found", "Route not found",
                    "The requested route does not exist.");
            case METHOD_NOT_ALLOWED -> new ProblemLabels("method-not-allowed", "Method not allowed",
                    "The requested HTTP method is not supported.");
            case UNSUPPORTED_MEDIA_TYPE -> new ProblemLabels("unsupported-media-type",
                    "Unsupported media type", "The request media type is not supported.");
            case BAD_REQUEST -> new ProblemLabels("invalid-request", "Invalid request",
                    "The request is invalid.");
            default -> new ProblemLabels("unexpected-error", "Unexpected error",
                    "An unexpected error occurred.");
        };
    }
}
