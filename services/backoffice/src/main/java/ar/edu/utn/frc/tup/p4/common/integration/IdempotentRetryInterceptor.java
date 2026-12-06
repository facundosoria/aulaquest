package ar.edu.utn.frc.tup.p4.common.integration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.List;

/**
 * Retries reads (GET and HEAD) on an I/O failure or a 502/503/504. Writes are
 * never retried: they are not idempotent unless the peer says so.
 */
@Slf4j
public final class IdempotentRetryInterceptor implements ClientHttpRequestInterceptor {

    /** Answers worth one more attempt: the peer or the Gateway was busy. */
    private static final List<HttpStatus> TRANSIENT_STATUSES =
            List.of(HttpStatus.BAD_GATEWAY, HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.GATEWAY_TIMEOUT);

    /** Total attempts of a read, the first one included. */
    private final int maxAttempts;

    /** Pause between attempts. */
    private final Duration backoff;

    /**
     * Creates the interceptor.
     *
     * @param attempts total attempts of a read, at least 1
     * @param pause pause between attempts, zero for none
     */
    public IdempotentRetryInterceptor(int attempts, Duration pause) {
        if (attempts < 1 || pause == null || pause.isNegative()) {
            throw new IllegalArgumentException("Retry needs at least 1 attempt and a non-negative pause");
        }
        this.maxAttempts = attempts;
        this.backoff = pause;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        if (!HttpMethod.GET.equals(request.getMethod()) && !HttpMethod.HEAD.equals(request.getMethod())) {
            return execution.execute(request, body);
        }
        for (int attempt = 1; attempt < maxAttempts; attempt++) {
            try {
                ClientHttpResponse response = execution.execute(request, body);
                if (!isTransient(response.getStatusCode())) {
                    return response;
                }
                log.warn("{} {} answered {} on attempt {}; retrying", request.getMethod(),
                        request.getURI().getPath(), response.getStatusCode().value(), attempt);
                response.close();
            } catch (IOException failure) {
                log.warn("{} {} failed on attempt {}: {}; retrying", request.getMethod(),
                        request.getURI().getPath(), attempt, failure.getMessage());
            }
            pause();
        }
        return execution.execute(request, body);
    }

    /**
     * Tells whether the answer deserves another attempt.
     *
     * @param status status of the answer
     * @return true for 502, 503 and 504
     */
    private static boolean isTransient(HttpStatusCode status) {
        return TRANSIENT_STATUSES.stream().anyMatch(transientStatus -> transientStatus.isSameCodeAs(status));
    }

    /**
     * Waits the configured pause before the next attempt.
     *
     * @throws IOException when the thread is interrupted while waiting
     */
    private void pause() throws IOException {
        if (backoff.isZero()) {
            return;
        }
        try {
            Thread.sleep(backoff.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("Retry interrupted");
            failure.initCause(interrupted);
            throw failure;
        }
    }
}
