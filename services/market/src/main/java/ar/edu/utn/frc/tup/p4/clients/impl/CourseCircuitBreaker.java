package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import org.slf4j.Logger;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

/**
 * Local circuit breaker of the Cursos membership lookup (US-8067 T02). It
 * wraps one logical lookup: it asks the Resilience4j state machine for
 * permission, picks the attempt cap from the state the lookup was admitted in
 * (the configured maximum while CLOSED, one as a trial), runs the lookup and
 * records exactly one outcome.
 *
 * <p>Whether an outcome is a failure is decided by {@link #isFailure}, which
 * is deliberately separate from {@link CourseRetryPolicy#isRetryable}: the
 * retry asks whether a second attempt is worth it, the breaker asks whether
 * Cursos is healthy. A {@code 5xx} with {@code Retry-After} and a missing
 * service token are not retried yet are failures, and coupling the two would
 * let a retry-rule edit silently alter the breaker accounting.</p>
 *
 * <p>The library only ever records {@link #RECORDED_FAILURE}, never the real
 * exception: it logs the recorded throwable at DEBUG and the real cause can
 * embed a reply body. Each state change writes one line through the injected
 * logger, with state names and the failure rate only. With
 * {@code breaker-enabled=false} there is no breaker and no line.</p>
 */
final class CourseCircuitBreaker {

    /**
     * Name of the breaker, shown in the library lines and the rejection.
     */
    private static final String BREAKER_NAME = "course-membership";

    /**
     * Cap of a trial lookup: exactly one attempt.
     */
    private static final int TRIAL_ATTEMPTS = 1;

    /**
     * Most causes the I/O search follows, so a cyclic cause chain built
     * with {@code initCause} cannot loop forever.
     */
    private static final int MAX_CAUSE_DEPTH = 16;

    /**
     * What the library records for a failure: no message and no cause, so
     * nothing of the request or the reply reaches a library line. The
     * {@code String} constructor is used because the others carry the
     * default message.
     */
    private static final CourseServiceUnavailableException RECORDED_FAILURE =
            new CourseServiceUnavailableException((String) null);

    /**
     * Attempt cap of a lookup admitted while CLOSED or with the breaker off.
     */
    private final int retryMaxAttempts;

    /**
     * The state machine; empty when the breaker is disabled.
     */
    private final Optional<CircuitBreaker> breaker;

    CourseCircuitBreaker(CourseClientProperties properties, Clock clock, Logger logger) {
        this.retryMaxAttempts = properties.getRetryMaxAttempts();
        this.breaker = properties.isBreakerEnabled()
                ? Optional.of(build(properties, clock, logger)) : Optional.empty();
    }

    private static CircuitBreaker build(CourseClientProperties properties,
            Clock clock, Logger logger) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .clock(clock)
                .slidingWindowType(SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(properties.getBreakerWindowSize())
                .minimumNumberOfCalls(properties.getBreakerMinimumCalls())
                .failureRateThreshold(properties.getBreakerFailureRateThreshold())
                .waitDurationInOpenState(
                        Duration.ofMillis(properties.getBreakerOpenDurationMs()))
                .permittedNumberOfCallsInHalfOpenState(
                        properties.getBreakerHalfOpenCalls())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .writableStackTraceEnabled(false)
                .build();
        CircuitBreaker machine = CircuitBreaker.of(BREAKER_NAME, config);
        machine.getEventPublisher().onStateTransition(event -> logTransition(
                event.getStateTransition(), machine.getMetrics().getFailureRate(), logger));
        return machine;
    }

    /**
     * Writes the line of one state change: WARN when the breaker opens, INFO
     * when it half-opens or closes; other target states are ignored.
     * Package-private so those states can be driven. The line holds state
     * names and the failure rate (one decimal) only, never a throwable or
     * request data.
     *
     * @param transition the state change
     * @param failureRate the failure rate of the breaker, in percent
     * @param logger where the line is written
     */
    static void logTransition(CircuitBreaker.StateTransition transition, float failureRate, Logger logger) {
        CircuitBreaker.State from = transition.getFromState();
        CircuitBreaker.State to = transition.getToState();
        if (to == CircuitBreaker.State.OPEN) {
            logger.warn("Cursos membership circuit breaker opened: from={}, failureRate={}", from,
                    String.format(Locale.ROOT, "%.1f", failureRate));
        } else if (to == CircuitBreaker.State.HALF_OPEN) {
            logger.info("Cursos membership circuit breaker half-open");
        } else if (to == CircuitBreaker.State.CLOSED) {
            logger.info("Cursos membership circuit breaker closed, from={}", from);
        }
    }

    /**
     * Runs one lookup under the breaker. A rejected lookup raises
     * {@link CourseServiceUnavailableException} whose cause is the rejection,
     * makes no request and writes no line. An admitted lookup receives its
     * attempt cap and is recorded once when it ends, however it ends, so no
     * half-open permit can leak. Only a
     * {@link CourseServiceUnavailableException} whose cause is a failure
     * counts as one; it reaches the caller unchanged.
     *
     * @param lookup the lookup, given the number of attempts it may make
     * @param <T> what the lookup returns
     * @return what the lookup returned
     * @throws CourseServiceUnavailableException when the lookup is rejected
     *         or ends without a decision
     */
    <T> T execute(IntFunction<T> lookup) {
        if (breaker.isEmpty()) {
            return lookup.apply(retryMaxAttempts);
        }
        return guarded(breaker.get(), lookup);
    }

    private <T> T guarded(CircuitBreaker machine, IntFunction<T> lookup) {
        long startedAt = machine.getCurrentTimestamp();
        if (!machine.tryAcquirePermission()) {
            throw new CourseServiceUnavailableException(
                    CallNotPermittedException.createCallNotPermittedException(machine));
        }
        boolean failed = false;
        try {
            boolean closed = machine.getState() == CircuitBreaker.State.CLOSED;
            return lookup.apply(closed ? retryMaxAttempts : TRIAL_ATTEMPTS);
        } catch (CourseServiceUnavailableException unavailable) {
            failed = isFailure(unavailable.getCause());
            throw unavailable;
        } finally {
            record(machine, startedAt, failed);
        }
    }

    private static void record(CircuitBreaker machine, long startedAt,
            boolean failed) {
        long elapsed = machine.getCurrentTimestamp() - startedAt;
        TimeUnit unit = machine.getTimestampUnit();
        if (failed) {
            machine.onError(elapsed, unit, RECORDED_FAILURE);
        } else {
            machine.onSuccess(elapsed, unit);
        }
    }

    /**
     * Whether the cause of an unavailable lookup says that Cursos is
     * unhealthy: a connection error or timeout, a {@code 5xx} reply (with or
     * without {@code Retry-After}, the Gateway {@code service-unavailable}
     * included), a failure to obtain the service token, or a {@code 200}
     * whose body could not be read because of an I/O error. Anything else (a
     * {@code 403}, {@code 404}, {@code 401} or other {@code 4xx}, a reply
     * that is no decision, a body that does not parse) says nothing about its
     * health and is a success.
     *
     * @param cause the cause of the unavailable lookup, may be {@code null}
     * @return {@code true} when the lookup counts as a failure
     */
    static boolean isFailure(Throwable cause) {
        if (cause instanceof HttpStatusCodeException reply) {
            return reply.getStatusCode().is5xxServerError();
        }
        return cause instanceof ResourceAccessException
                || cause instanceof ServiceTokenUnavailableException
                || cause instanceof RestClientException && hasIoCause(cause);
    }

    private static boolean hasIoCause(Throwable error) {
        Throwable link = error;
        for (int depth = 0; link != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (link instanceof IOException) {
                return true;
            }
            link = link.getCause();
        }
        return false;
    }
}
