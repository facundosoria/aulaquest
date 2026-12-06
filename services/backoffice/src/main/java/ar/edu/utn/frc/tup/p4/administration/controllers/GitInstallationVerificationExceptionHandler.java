package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Collections;

/**
 * RFC 9457 response for the stable failures of the installation verifier. It is
 * a specific advice so the generic handler does not erase the upstream code or
 * the Retry-After header.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class GitInstallationVerificationExceptionHandler {

    /** Source of the timestamp. */
    private final Clock clock;

    /**
     * Translates the verifier failure to ProblemDetail, preserving Retry-After.
     * @param exception stable verifier failure
     * @param request current request
     * @return problem response
     */
    @ExceptionHandler(GitInstallationVerificationException.class)
    public ResponseEntity<ProblemDetail> handle(GitInstallationVerificationException exception,
            HttpServletRequest request) {
        HttpStatus status = exception.getStatus() != null ? exception.getStatus() : HttpStatus.INTERNAL_SERVER_ERROR;
        String detail = StringUtils.hasText(exception.getMessage())
                ? exception.getMessage() : status.getReasonPhrase();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(instance(request));
        problem.setProperty("code", StringUtils.hasText(exception.getCode())
                ? exception.getCode() : "git_installation_verification_failed");
        problem.setProperty("params", Collections.emptyMap());
        problem.setProperty("errors", Collections.emptyList());
        problem.setProperty("timestamp", DateTimeFormatter.ISO_INSTANT.format(clock.instant()));
        problem.setProperty("error", status.getReasonPhrase());
        problem.setProperty("message", detail);

        HttpHeaders headers = new HttpHeaders();
        if (StringUtils.hasText(exception.getRetryAfter())) {
            headers.set(HttpHeaders.RETRY_AFTER, exception.getRetryAfter());
        }
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    private URI instance(HttpServletRequest request) {
        if (request != null && request.getRequestURI() != null) {
            try {
                return URI.create(request.getRequestURI());
            } catch (IllegalArgumentException invalidUri) {
                return URI.create("about:blank");
            }
        }
        return URI.create("about:blank");
    }
}
