package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import jakarta.servlet.http.HttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Writes the CON-600 problem of a Git refusal. The authentication filter uses it
 * directly, because an exception thrown in a filter never reaches an advice.
 */
@SuppressWarnings("PMD.CommentSize")
final class GitProblems {

    static String challengeValue() {
        return null;
    }

    private GitProblems() {
    }

    /**
     * Builds the problem body of a transport failure, shared by the filter and the advice.
     * @param failure the transport failure
     * @return the problem body, with the code of the failure
     */
    static ErrorApi body(GitProxyException failure) {
        HttpStatus status = HttpStatus.valueOf(failure.failure().httpStatus());
        Map<String, Object> params = failure.failure() == GitProxyFailure.UPSTREAM_ERROR
                ? Map.of("dependency", "git-provider") : Map.of();
        ErrorApi problem = ProblemResponses.body(status, failure.failure().code(), failure.failure().slug(),
                status.getReasonPhrase(), failure.getMessage(), params, List.of());
        if (failure.failure().retryAfterSeconds() > 0) {
            problem.setRetryAfterSeconds((long) failure.failure().retryAfterSeconds());
        }
        return problem;
    }

    /**
     * Writes the answer of a transport failure, with its {@code Retry-After} hint
     * when the failure retries.
     * @param response the client response
     * @param failure the transport failure
     * @param json the JSON writer
     * @throws IOException when writing fails
     */
    static void write(HttpServletResponse response, GitProxyException failure, JsonMapper json)
            throws IOException {
        HttpStatus status = HttpStatus.valueOf(failure.failure().httpStatus());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Cache-Control", "no-store");
        if (failure.failure().retryAfterSeconds() > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER,
                    String.valueOf(failure.failure().retryAfterSeconds()));
        }
        json.writeValue(response.getWriter(), body(failure));
    }
}
