package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationProblem;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Maps only the GitHub App installation verification failure to the dedicated
 * lowercase problem contract. The advice is scoped to that controller so the
 * global {@code ErrorApi} uppercase codes and every other endpoint stay
 * untouched. It never returns provider text, the app JWT or the private key.
 */
@RestControllerAdvice(assignableTypes = GitHubInstallationVerificationController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GitHubInstallationVerificationExceptionHandler {

    /**
     * Prefix shared by every problem type of this service.
     */
    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    /**
     * Valid delay-seconds form of {@code Retry-After}.
     */
    private static final Pattern DELAY_SECONDS = Pattern.compile("\\d{1,18}");

    /**
     * Valid HTTP-date form of {@code Retry-After}.
     */
    private static final DateTimeFormatter HTTP_DATE = DateTimeFormatter.RFC_1123_DATE_TIME;

    /**
     * Maps the frozen reason to its exact status, lowercase code and safe
     * detail, keeping a valid {@code Retry-After} hint and dropping an invalid
     * one.
     * @param exception the verification failure
     * @return the dedicated problem response
     */
    @ExceptionHandler(GitHubInstallationVerificationException.class)
    public ResponseEntity<GitHubInstallationVerificationProblem> handle(
            GitHubInstallationVerificationException exception) {
        Reason reason = exception.reason();
        RetryAfter retryAfter = reason == Reason.GITHUB_RATE_LIMITED
                ? RetryAfter.parse(exception.retryAfter()) : RetryAfter.none();
        GitHubInstallationVerificationProblem body = new GitHubInstallationVerificationProblem(
                TYPE_PREFIX + reason.code(),
                HttpStatus.valueOf(reason.status()).getReasonPhrase(),
                reason.status(),
                reason.detail(),
                ProblemResponses.currentInstance(),
                reason.code(),
                retryAfter.delaySeconds());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(reason.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (retryAfter.headerValue() != null) {
            response.header(HttpHeaders.RETRY_AFTER, retryAfter.headerValue());
        }
        return response.body(body);
    }

    /**
     * Sanitized {@code Retry-After} hint: the header value to emit, if any,
     * and the delay in seconds when the provider sent one.
     *
     * @param headerValue the sanitized header value, or null when invalid
     * @param delaySeconds the delay in seconds, or null for an HTTP-date or an absent hint
     */
    private record RetryAfter(String headerValue, Long delaySeconds) {

        /**
         * Returns an absent hint.
         * @return the absent hint
         */
        private static RetryAfter none() {
            return new RetryAfter(null, null);
        }

        /**
         * Accepts a non-negative delay-seconds value or a valid HTTP-date and
         * rejects anything else, including any value that could inject a
         * second header.
         * @param raw the raw provider hint, may be null
         * @return the sanitized hint
         */
        @SuppressWarnings("PMD.UselessOperationOnImmutable")
        private static RetryAfter parse(String raw) {
            if (raw == null || raw.isBlank() || raw.indexOf('\r') >= 0 || raw.indexOf('\n') >= 0) {
                return none();
            }
            String value = raw.trim();
            if (DELAY_SECONDS.matcher(value).matches()) {
                try {
                    return new RetryAfter(value, Long.parseLong(value));
                } catch (NumberFormatException invalidNumber) {
                    return none();
                }
            }
            try {
                // Validation only: the original provider text stays in the header.
                ZonedDateTime.parse(value, HTTP_DATE);
                return new RetryAfter(value, null);
            } catch (DateTimeParseException invalidDate) {
                return none();
            }
        }
    }
}
