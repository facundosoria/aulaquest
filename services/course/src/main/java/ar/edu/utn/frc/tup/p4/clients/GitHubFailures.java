package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;

/**
 * Turns an error answer of GitHub into a stable reason. Only the status and
 * the quota headers are read; the body never leaves the HTTP client.
 */
final class GitHubFailures {

    /** Logger; never receives tokens or response bodies. */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubFailures.class);

    /** Quota header; "0" means the quota is spent. */
    private static final String RATE_REMAINING = "x-ratelimit-remaining";

    /** Epoch second when the quota comes back. */
    private static final String RATE_RESET = "x-ratelimit-reset";

    /** Value of the quota header once nothing is left. */
    private static final String QUOTA_SPENT = "0";

    /** Shortest wait reported, so a client never retries at once. */
    private static final long MIN_WAIT_SECONDS = 1;

    private GitHubFailures() {
        // Static helper.
    }

    /**
     * @param rejected error answer of GitHub
     * @param notFound what a 404 means for this call: a missing repository or ref
     * @return the failure with its stable reason
     */
    static GitHubRepositoryException translate(RestClientResponseException rejected, Reason notFound) {
        return translate(rejected, notFound, false);
    }

    /**
     * @param rejected error answer of GitHub
     * @param notFound what a 404 means for this call: a missing repository or ref
     * @param teacherToken whether the call carried the teacher's token
     * @return the failure with its stable reason
     */
    static GitHubRepositoryException translate(RestClientResponseException rejected, Reason notFound,
                                               boolean teacherToken) {
        int status = rejected.getStatusCode().value();
        Long retryAfter = rateLimitRetryAfter(rejected);
        if (retryAfter != null) {
            LOG.warn("GitHub quota spent; retry in {} s", retryAfter);
            return new GitHubRepositoryException(Reason.RATE_LIMITED, retryAfter, rejected);
        }
        if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.UNAVAILABLE_FOR_LEGAL_REASONS.value()) {
            return new GitHubRepositoryException(notFound, null, rejected);
        }
        // 409: the repository has no commits; 422: GitHub cannot resolve the ref.
        if (status == HttpStatus.CONFLICT.value() || status == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
            return new GitHubRepositoryException(Reason.REF_NOT_FOUND, null, rejected);
        }
        // A teacher's token that is wrong, expired, or not allowed by the organization.
        if (teacherToken && (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value())) {
            return new GitHubRepositoryException(Reason.TOKEN_REJECTED, null, rejected);
        }
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            LOG.error("GitHub rejected the configured token; check GITHUB_TOKEN");
        } else {
            LOG.warn("GitHub answered {}", status);
        }
        return new GitHubRepositoryException(Reason.UNAVAILABLE, null, rejected);
    }

    // GitHub signals a spent quota with 403 or 429 plus one of these headers.
    private static Long rateLimitRetryAfter(RestClientResponseException rejected) {
        int status = rejected.getStatusCode().value();
        HttpHeaders headers = rejected.getResponseHeaders();
        if (status != HttpStatus.FORBIDDEN.value() && status != HttpStatus.TOO_MANY_REQUESTS.value()
                || headers == null) {
            return null;
        }
        Long retryAfter = seconds(headers.getFirst(HttpHeaders.RETRY_AFTER));
        if (retryAfter != null) {
            return Math.max(MIN_WAIT_SECONDS, retryAfter);
        }
        Long reset = seconds(headers.getFirst(RATE_RESET));
        if (QUOTA_SPENT.equals(headers.getFirst(RATE_REMAINING)) && reset != null) {
            return Math.max(MIN_WAIT_SECONDS, reset - Instant.now().getEpochSecond());
        }
        return null;
    }

    private static Long seconds(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
