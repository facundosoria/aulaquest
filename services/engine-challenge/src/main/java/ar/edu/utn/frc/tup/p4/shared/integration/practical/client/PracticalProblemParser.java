package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalProblemResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Validates a known structured problem returned by Tema 05 before forwarding it.
 * Only the confirmed attempt-opening contract is accepted; any other body keeps
 * the client's legacy sanitized rejection.
 */
final class PracticalProblemParser {

    /** Shared prefix of the Tema 05 problem types. */
    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    /** Maximum size of a structured problem body accepted from Tema 05. */
    private static final int MAX_PROBLEM_BODY = 16_384;

    /** Maximum size of a structured problem text member. */
    private static final int MAX_TEXT = 2_000;

    /** Shape of a UTC instant written by Tema 05. */
    private static final Pattern PROBLEM_TIMESTAMP =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?Z");

    /** Contract member with the stable problem code. */
    private static final String CODE = "code";

    /** Contract member with the problem variable data. */
    private static final String PARAMS = "params";

    /** Contract member with the problem field errors. */
    private static final String ERRORS = "errors";

    /** Contract member with the problem UTC instant. */
    private static final String TIMESTAMP_MEMBER = "timestamp";

    /** Legacy contract member with the retry hint. */
    private static final String RETRY_AFTER_SECONDS = "retry_after_seconds";

    /** Legacy short error label. */
    private static final String ERROR = "error";

    /** Legacy explanation. */
    private static final String MESSAGE = "message";

    /** Parser of structured upstream problems. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Problems the Tema 05 attempt opening can answer, with their type and status. */
    private static final Set<KnownProblem> KNOWN_PROBLEMS = Set.of(
            new KnownProblem("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED", "student-git-not-configured", 422),
            new KnownProblem("PRACTICAL_TEMPLATE_NOT_READY", "challenge-template-not-ready", 422),
            // Definitive 409 of a bug-fixing challenge with no ready baseline run: agreed
            // with Tema 05 as the only validated conflict answer; any other 409 keeps the
            // legacy ambiguous PRACTICAL_ATTEMPT_CONFLICT mapping.
            new KnownProblem("PRACTICAL_BUG_FIX_BASELINE_NOT_READY", "bug-fix-baseline-not-ready", 409),
            // Definitive 409: the creator has not approved the LLM grading prompt yet, so the
            // attempt cannot start; it is not "the attempt already exists".
            new KnownProblem("PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED", "grading-prompt-approval-required", 409),
            // Definitive 409: the challenge owns a grading plan but is not
            // graded in AUTOMATIC mode, so no attempt can ever start until
            // the creator changes the mode or removes the plan.
            new KnownProblem("PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED", "grading-plan-mode-unsupported", 409),
            new KnownProblem("PRACTICAL_ATTEMPT_COHORT_INVALID", "invalid-attempt-cohort", 400),
            new KnownProblem("PRACTICAL_WORKSPACE_PATH_INVALID", "invalid-workspace-path", 400),
            new KnownProblem("PRACTICAL_PROVIDER_UNSUPPORTED", "unsupported-provider", 400),
            new KnownProblem("PRACTICAL_TEST_SOURCE_MISPLACED", "misplaced-test-source", 400),
            new KnownProblem("PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE", "incomplete-challenge-content", 400),
            new KnownProblem("VALIDATION_ERROR", "validation-error", 400),
            new KnownProblem("PRACTICAL_CHALLENGE_NOT_FOUND", "challenge-not-found", 404),
            new KnownProblem("PRACTICAL_GIT_PROVIDER_RATE_LIMITED", "provider-rate-limited", 429),
            new KnownProblem("BAD_GATEWAY", "provider-rejected", 502),
            new KnownProblem("SERVICE_UNAVAILABLE", "identity-unavailable", 503),
            new KnownProblem("SERVICE_UNAVAILABLE", "provider-unavailable", 503),
            new KnownProblem("SERVICE_UNAVAILABLE", "teaching-membership-unavailable", 503),
            new KnownProblem("PRACTICAL_WORKSPACE_NOT_CONFIGURED", "workspace-not-configured", 503),
            new KnownProblem("PRACTICAL_WORKSPACE_PROVISIONING", "workspace-provisioning", 503),
            new KnownProblem("PRACTICAL_GIT_CREDENTIAL_REJECTED", "provider-credential-rejected", 503));

    private PracticalProblemParser() {
    }

    /** Parses a confirmed structured problem carried by a Tema 05 rejection.
     * @param exception rejection whose body may carry a structured problem
     * @return validated problem, or null when the body must keep the legacy mapping
     */
    static ProblemDetail parse(RestClientResponseException exception) {
        String body = exception.getResponseBodyAsString();
        if (!StringUtils.hasText(body) || body.length() > MAX_PROBLEM_BODY) {
            return null;
        }
        PracticalProblemResponse response;
        try {
            response = MAPPER.readValue(body, PracticalProblemResponse.class);
        } catch (JacksonException invalid) {
            return null;
        }
        KnownProblem known = known(response, exception.getStatusCode().value());
        if (known == null) {
            return null;
        }
        String title = text(response.title());
        String detail = text(response.detail());
        String instance = uri(response.instance());
        String timestamp = timestamp(response.timestamp());
        String error = text(response.error());
        String message = text(response.message());
        if (title == null || detail == null || instance == null || timestamp == null
                || error == null || message == null) {
            return null;
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(known.status()), detail);
        problem.setType(URI.create(response.type()));
        problem.setTitle(title);
        problem.setInstance(URI.create(instance));
        problem.setProperty(CODE, response.code());
        problem.setProperty(PARAMS, response.params() == null ? Map.of() : response.params());
        problem.setProperty(ERRORS, response.errors() == null ? List.of() : response.errors());
        problem.setProperty(TIMESTAMP_MEMBER, timestamp);
        problem.setProperty(ERROR, error);
        problem.setProperty(MESSAGE, message);
        Long retryAfterSeconds = retryAfterSeconds(response.retryAfterSeconds());
        if (retryAfterSeconds != null) {
            problem.setProperty(RETRY_AFTER_SECONDS, retryAfterSeconds);
        }
        return problem;
    }

    /** Confirms the exact professor Git authoring rejection from Tema 05.
     * @param response unread Tema 05 rejection response
     * @return true only for the confirmed professor Git problem
     * @throws IOException when the response body cannot be read
     */
    static boolean isProfessorGitNotConfigured(ClientHttpResponse response) throws IOException {
        MediaType contentType = response.getHeaders().getContentType();
        if (contentType == null || !MediaType.APPLICATION_PROBLEM_JSON.isCompatibleWith(contentType)) {
            return false;
        }
        byte[] body = response.getBody().readNBytes(MAX_PROBLEM_BODY + 1);
        if (body.length > MAX_PROBLEM_BODY) {
            return false;
        }
        JsonNode problem;
        try {
            problem = MAPPER.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (JacksonException invalid) {
            return false;
        }
        return problem != null
                && problem.isObject()
                && PracticalAuthoringEligibilityException.GIT_NOT_CONFIGURED.equals(text(problem.get(CODE)))
                && problem.path("status").isInt()
                && problem.path("status").asInt() == HttpStatus.UNPROCESSABLE_ENTITY.value()
                && (TYPE_PREFIX + "professor-git-not-configured").equals(text(problem.get("type")))
                && text(problem.get("title")) != null
                && text(problem.get("detail")) != null;
    }

    private static KnownProblem known(PracticalProblemResponse response, int transportStatus) {
        if (response == null || response.status() == null) {
            return null;
        }
        for (KnownProblem candidate : KNOWN_PROBLEMS) {
            if (candidate.matches(response, transportStatus)) {
                return candidate;
            }
        }
        return null;
    }

    private static String text(String value) {
        return StringUtils.hasText(value) && value.length() <= MAX_TEXT ? value : null;
    }

    private static String text(JsonNode node) {
        return node != null && node.isTextual() ? text(node.asText()) : null;
    }

    private static String uri(String value) {
        String text = text(value);
        if (text == null) {
            return null;
        }
        try {
            URI uri = URI.create(text);
            return uri.isAbsolute() && !isHttp(uri) ? null : text;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static boolean isHttp(URI uri) {
        return "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
    }

    private static String timestamp(String value) {
        String text = text(value);
        return text != null && PROBLEM_TIMESTAMP.matcher(text).matches() ? text : null;
    }

    private static Long retryAfterSeconds(Long value) {
        return value != null && value >= 0 ? value : null;
    }

    /** Confirmed problem of the Tema 05 attempt-opening contract.
     * @param code stable problem code
     * @param typeSlug legacy type slug
     * @param status HTTP status
     */
    private record KnownProblem(String code, String typeSlug, int status) {

        private boolean matches(PracticalProblemResponse response, int transportStatus) {
            return status == transportStatus
                    && status == response.status()
                    && code.equals(response.code())
                    && (TYPE_PREFIX + typeSlug).equals(response.type());
        }
    }
}
