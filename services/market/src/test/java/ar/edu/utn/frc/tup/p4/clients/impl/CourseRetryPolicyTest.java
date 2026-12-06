package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Decisions of {@link CourseRetryPolicy} (US-8067 T01): which failures of the Cursos membership GET may be retried,
 * whether the retry still fits in the deadline, how long to wait and how the wait ends. The policy is pure
 * arithmetic over a lambda ticker and a lambda sleeper: no test here sleeps or touches the network.
 */
class CourseRetryPolicyTest {

    private static final String GATEWAY_UNAVAILABLE_BODY =
            "{\"type\":\"https://tpi.utn.frc/errors/service-unavailable\",\"status\":503}";

    private static final long NANOS_PER_MS = 1_000_000L;
    private static final long STARTED_AT = 5_000_000_000L;
    private static final int READ_TIMEOUT_MS = 2500;
    private static final int DEADLINE_MS = 3000;
    private static final int DRAWS = 200;

    private static CourseClientProperties properties(int maxAttempts, int backoffMs) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setRetryMaxAttempts(maxAttempts);
        properties.setRetryBackoffMs(backoffMs);
        properties.setReadTimeoutMs(READ_TIMEOUT_MS);
        properties.setRetryDeadlineMs(DEADLINE_MS);
        return properties;
    }

    private static CourseRetryPolicy policy(int maxAttempts, int backoffMs, LongSupplier ticker) {
        return new CourseRetryPolicy(properties(maxAttempts, backoffMs), ticker, delay -> { });
    }

    private static HttpServerErrorException serverError(int status, String retryAfter, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (retryAfter != null) {
            headers.add(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return HttpServerErrorException.create(HttpStatusCode.valueOf(status), "status " + status, headers,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private static HttpClientErrorException clientError(int status) {
        return HttpClientErrorException.create(HttpStatusCode.valueOf(status), "status " + status,
                new HttpHeaders(), new byte[0], StandardCharsets.UTF_8);
    }

    private static Stream<Arguments> failureEligibility() {
        return Stream.of(
                Arguments.of("connection error", new ResourceAccessException("connect failed"), true),
                Arguments.of("500 without Retry-After", serverError(500, null, ""), true),
                Arguments.of("500 with null headers",
                        HttpServerErrorException.create(HttpStatusCode.valueOf(500), "x", null, new byte[0],
                                StandardCharsets.UTF_8), true),
                Arguments.of("503 without Retry-After", serverError(503, null, ""), true),
                Arguments.of("503 without Retry-After, Gateway service-unavailable type",
                        serverError(503, null, GATEWAY_UNAVAILABLE_BODY), true),
                Arguments.of("599 without Retry-After (any 5xx)", serverError(599, null, ""), true),
                Arguments.of("500 with Retry-After seconds", serverError(500, "1", ""), false),
                Arguments.of("502 with Retry-After zero", serverError(502, "0", ""), false),
                Arguments.of("503 with Retry-After date", serverError(503, "Wed, 21 Oct 2026 07:28:00 GMT", ""), false),
                Arguments.of("504 with an empty Retry-After", serverError(504, "", ""), false),
                Arguments.of("503 with Retry-After and Gateway type",
                        serverError(503, "1", GATEWAY_UNAVAILABLE_BODY), false),
                Arguments.of("401", clientError(401), false),
                Arguments.of("403", clientError(403), false),
                Arguments.of("404", clientError(404), false),
                Arguments.of("429", clientError(429), false),
                Arguments.of("plain RestClientException (unparseable 200)", new RestClientException("bad body"), false),
                Arguments.of("unexpected runtime error", new IllegalStateException("boom"), false),
                Arguments.of("service token unavailable",
                        new ServiceTokenUnavailableException("no token"), false));
    }

    @ParameterizedTest(name = "{0} -> retryable={2}")
    @MethodSource("failureEligibility")
    @DisplayName("Only a connection error or a 5xx without Retry-After is retryable, and retryDelay follows it")
    void isRetryable(String label, Throwable failure, boolean expected) {
        Optional<Duration> delay = policy(2, 100, () -> STARTED_AT).retryDelay(failure, 1, STARTED_AT, 2);

        assertThat(CourseRetryPolicy.isRetryable(failure)).isEqualTo(expected);
        if (expected) {
            assertThat(delay).isPresent();
        } else {
            assertThat(delay).isEmpty();
        }
    }

    @ParameterizedTest(name = "max {0}, cap {1}, made {2} -> delay present={3}, clock read={4}")
    @CsvSource({
        "2, 2, 2, false, false",
        "2, 2, 3, false, false",
        "1, 1, 1, false, false",
        "2, 2, 1, true, true",
        "2, 1, 1, false, false",
        "1, 2, 1, false, false",
        "3, 2, 1, true, true",
        "3, 2, 2, false, false"})
    @DisplayName("The attempt cap (the smaller of the per-lookup cap and the configured maximum) is checked before the clock")
    void capComesBeforeTheGate(int maxAttempts, int attemptCap, int attemptsMade, boolean present, boolean clockRead) {
        AtomicInteger reads = new AtomicInteger();
        LongSupplier ticker = () -> {
            reads.incrementAndGet();
            return STARTED_AT;
        };

        Optional<Duration> delay = policy(maxAttempts, 0, ticker)
                .retryDelay(new ResourceAccessException("connect failed"), attemptsMade, STARTED_AT, attemptCap);

        assertThat(delay.isPresent()).isEqualTo(present);
        assertThat(reads.get() > 0).isEqualTo(clockRead);
    }

    @ParameterizedTest(name = "backoff 0, elapsed {0} ns -> retry={1}")
    @CsvSource({
        "0, true",
        "500000000, true",
        "500000001, false"})
    @DisplayName("Deadline gate without backoff: elapsed + read timeout <= deadline, inclusive to the nanosecond")
    void gateBoundaryWithoutBackoff(long elapsedNanos, boolean retry) {
        Optional<Duration> delay = policy(2, 0, () -> STARTED_AT + elapsedNanos)
                .retryDelay(new ResourceAccessException("connect failed"), 1, STARTED_AT, 2);

        assertThat(delay.isPresent()).isEqualTo(retry);
        delay.ifPresent(wait -> assertThat(wait).isEqualTo(Duration.ZERO));
    }

    @ParameterizedTest(name = "backoff 100, elapsed {0} ms -> every draw retries={1}")
    @CsvSource({
        "300, true",
        "401, false"})
    @DisplayName("Deadline gate with backoff 100: 300 ms always fits, 401 ms never fits, whatever the draw")
    void gateWithBackoffHoldsForEveryDraw(long elapsedMs, boolean retry) {
        CourseRetryPolicy policy = policy(2, 100, () -> STARTED_AT + elapsedMs * NANOS_PER_MS);

        List<Boolean> outcomes = IntStream.range(0, DRAWS)
                .mapToObj(draw -> policy.retryDelay(new ResourceAccessException("connect failed"), 1, STARTED_AT, 2)
                        .isPresent())
                .toList();

        assertThat(outcomes).hasSize(DRAWS).containsOnly(retry);
    }

    @ParameterizedTest(name = "backoff {0} ms -> every delay in [{0}, {1}) ms")
    @CsvSource({"100, 200", "2, 4"})
    @DisplayName("The wait is drawn uniformly in [backoff, 2 x backoff) and is not constant")
    void delayLiesInItsWindow(int backoffMs, int upperBoundMs) {
        CourseClientProperties properties = properties(2, backoffMs);
        properties.setRetryDeadlineMs(Integer.MAX_VALUE);
        CourseRetryPolicy policy = new CourseRetryPolicy(properties, () -> STARTED_AT, delay -> { });

        Set<Duration> drawn = new HashSet<>();
        for (int draw = 0; draw < DRAWS; draw++) {
            Optional<Duration> delay = policy.retryDelay(new ResourceAccessException("connect failed"), 1, STARTED_AT, 2);
            assertThat(delay).isPresent();
            assertThat(delay.get())
                    .isGreaterThanOrEqualTo(Duration.ofMillis(backoffMs))
                    .isLessThan(Duration.ofMillis(upperBoundMs));
            drawn.add(delay.get());
        }

        assertThat(drawn.size()).isGreaterThan(1);
    }

    @ParameterizedTest(name = "pause {0} ms, interrupted={1} -> continues={2}, waits={3}, flag={4}")
    @CsvSource({
        "0, true, true, 0, false",
        "150, false, true, 1, false",
        "150, true, false, 1, true"})
    @DisplayName("pause skips a zero wait and, when interrupted, restores the flag and stops the retry")
    void pauseWaitsAndHandlesInterruption(long delayMs, boolean interrupted, boolean continues, int waits,
            boolean flag) {
        List<Duration> recorded = new ArrayList<>();
        CourseRetryPolicy.Sleeper sleeper = delay -> {
            recorded.add(delay);
            if (interrupted) {
                throw new InterruptedException("interrupted by the test");
            }
        };
        CourseRetryPolicy policy = new CourseRetryPolicy(properties(2, 100), () -> STARTED_AT, sleeper);

        try {
            boolean result = policy.pause(Duration.ofMillis(delayMs));

            assertThat(result).isEqualTo(continues);
            assertThat(recorded).hasSize(waits);
            recorded.forEach(wait -> assertThat(wait).isEqualTo(Duration.ofMillis(delayMs)));
            assertThat(Thread.currentThread().isInterrupted()).isEqualTo(flag);
        } finally {
            Thread.interrupted();
        }
    }

    @ParameterizedTest(name = "ticker at {0} ns")
    @CsvSource({"0", "5000000000"})
    @DisplayName("now() reads the injected ticker")
    void nowReadsTheTicker(long nanos) {
        assertThat(policy(2, 100, () -> nanos).now()).isEqualTo(nanos);
    }
}
