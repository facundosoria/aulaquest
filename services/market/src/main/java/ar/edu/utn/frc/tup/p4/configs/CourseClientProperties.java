package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration of the REST client towards Cursos (US-7343 T02): the
 * Gateway route prefix of Cursos, the timeouts of the membership call, its
 * bounded retry (US-8067 T01), its circuit breaker (enabled flag, window
 * size, failure rate threshold, minimum calls, open duration and half-open
 * calls) and the interval of the bounded WARNs (US-8067 T02). The enabled
 * flag is the rollback switch: {@code false} rejects no lookup, does not
 * cap the retry and turns the WARN throttle off.
 *
 * <p>Validated at startup: a malformed base path, a non-positive timeout
 * (where {@code 0} would mean "wait forever"), a retry or breaker setting
 * out of range, or a breaker window that contradicts the minimum calls or
 * the half-open calls stops the context, whether the breaker is enabled or
 * not. The service token is not configured here: it comes from the shared
 * provider, with the Cursos destination of {@link ServiceTokenProperties}.</p>
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.course")
@Getter
@Setter
@NoArgsConstructor
public class CourseClientProperties {

    /**
     * Default Gateway route prefix of Cursos.
     */
    public static final String DEFAULT_BASE_PATH = "/api/course";

    /**
     * Default connect timeout, in milliseconds.
     */
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 500;

    /**
     * Default read timeout, in milliseconds (per socket read).
     */
    public static final int DEFAULT_READ_TIMEOUT_MS = 2500;

    /**
     * Default number of attempts of a membership lookup: the first one and a
     * single retry.
     */
    public static final int DEFAULT_RETRY_MAX_ATTEMPTS = 2;

    /**
     * Default base wait before the retry, in milliseconds.
     */
    public static final int DEFAULT_RETRY_BACKOFF_MS = 100;

    /**
     * Upper bound of the base wait before the retry, in milliseconds.
     */
    public static final int MAX_RETRY_BACKOFF_MS = 1000;

    /**
     * Default total deadline of a lookup that retries, in milliseconds.
     */
    public static final int DEFAULT_RETRY_DEADLINE_MS = 3000;

    /**
     * Default time that the students of a course are kept, in seconds.
     */
    public static final int DEFAULT_ROSTER_CACHE_TTL_SECONDS = 60;

    /**
     * Upper bound of the roster cache time, in seconds.
     */
    public static final int MAX_ROSTER_CACHE_TTL_SECONDS = 600;

    /**
     * Default state of the circuit breaker: enabled.
     */
    public static final boolean DEFAULT_BREAKER_ENABLED = true;

    /**
     * Default number of recorded lookups that the breaker window holds.
     */
    public static final int DEFAULT_BREAKER_WINDOW_SIZE = 20;

    /**
     * Upper bound of the window size, of the minimum calls and of the
     * half-open calls: the breaker library allocates structures of that size.
     */
    public static final int MAX_WINDOW_SIZE = 1000;

    /**
     * Default failure rate, in percent, from which the breaker opens.
     */
    public static final int DEFAULT_BREAKER_FAILURE_RATE_THRESHOLD = 50;

    /**
     * Upper bound of the failure rate threshold, in percent.
     */
    public static final int MAX_FAILURE_RATE_THRESHOLD = 100;

    /**
     * Default number of recorded lookups needed before the breaker may open.
     */
    public static final int DEFAULT_BREAKER_MINIMUM_CALLS = 20;

    /**
     * Default time that the breaker stays open, in milliseconds.
     */
    public static final int DEFAULT_BREAKER_OPEN_DURATION_MS = 10000;

    /**
     * Default number of trial lookups admitted while the breaker is half-open.
     */
    public static final int DEFAULT_BREAKER_HALF_OPEN_CALLS = 3;

    /**
     * Default interval between two WARNs of the same kind, in minutes.
     */
    public static final int DEFAULT_WARN_INTERVAL_MINUTES = 5;

    /**
     * Upper bound of the WARN interval, in minutes.
     */
    public static final int MAX_WARN_INTERVAL_MINUTES = 60;

    /**
     * Gateway route prefix of Cursos: one or more {@code /segment}, each
     * made of unreserved URI characters only and never just dots. That rules
     * out a trailing or double {@code /}, {@code .} and {@code ..} segments,
     * spaces, template braces, {@code ?}, {@code #} and percent escapes,
     * which would silently change the request target.
     */
    @NotBlank
    @Pattern(regexp = "(/(?!\\.+(?:/|$))[A-Za-z0-9._~-]+)+",
            message = "market.course.base-path must be /segment[/segment...] with letters, digits, . _ ~ -")
    private String basePath = DEFAULT_BASE_PATH;

    /**
     * Connect timeout, in milliseconds.
     */
    @Min(1)
    private int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /**
     * Read timeout, in milliseconds.
     */
    @Min(1)
    private int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    /**
     * Maximum number of attempts of one lookup, between 1 and 2: the first
     * attempt and at most one retry. {@code 1} disables the retry.
     */
    @Min(value = 1, message = "market.course.retry-max-attempts must be 1 or 2 (1 disables the retry)")
    @Max(value = 2, message = "market.course.retry-max-attempts must be 1 or 2 (1 disables the retry)")
    private int retryMaxAttempts = DEFAULT_RETRY_MAX_ATTEMPTS;

    /**
     * Base wait before the retry, in milliseconds; the wait actually drawn
     * is uniform in {@code [backoff, 2 x backoff)}. {@code 0} means no wait.
     */
    @Min(value = 0, message = "market.course.retry-backoff-ms must be between 0 and " + MAX_RETRY_BACKOFF_MS)
    @Max(value = MAX_RETRY_BACKOFF_MS,
            message = "market.course.retry-backoff-ms must be between 0 and " + MAX_RETRY_BACKOFF_MS)
    private int retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;

    /**
     * Total deadline of a lookup, in milliseconds. It only gates the
     * <em>start</em> of a retry and never cuts an attempt that is running: a
     * retry is possible only if {@code deadline >= read-timeout + backoff +
     * failure latency}, so with the defaults a read timeout is never retried.
     * The token fetch counts as elapsed time; the bound excludes the renewal
     * of the token after a {@code 401}, which happens inside an attempt.
     */
    @Min(value = 1, message = "market.course.retry-deadline-ms must be 1 or more")
    private int retryDeadlineMs = DEFAULT_RETRY_DEADLINE_MS;

    /**
     * Time that the students of a course are kept after Cursos listed them,
     * in seconds (US-9478 / Task-9556). {@code 0} turns the cache off.
     */
    @Min(value = 0, message = "market.course.roster-cache-ttl-seconds must be between 0 and "
            + MAX_ROSTER_CACHE_TTL_SECONDS)
    @Max(value = MAX_ROSTER_CACHE_TTL_SECONDS,
            message = "market.course.roster-cache-ttl-seconds must be between 0 and "
                    + MAX_ROSTER_CACHE_TTL_SECONDS)
    private int rosterCacheTtlSeconds = DEFAULT_ROSTER_CACHE_TTL_SECONDS;

    /**
     * Whether the circuit breaker guards the membership lookup. {@code false}
     * is the rollback switch: no lookup is ever rejected, the retry is not
     * capped and the deterministic WARNs are not throttled (T01 behaviour).
     * The other breaker settings are validated whatever this flag is.
     */
    private boolean breakerEnabled = DEFAULT_BREAKER_ENABLED;

    /**
     * Number of most recent lookups that the breaker window holds.
     */
    @Min(value = 1, message = "market.course.breaker-window-size must be between 1 and " + MAX_WINDOW_SIZE)
    @Max(value = MAX_WINDOW_SIZE,
            message = "market.course.breaker-window-size must be between 1 and " + MAX_WINDOW_SIZE)
    private int breakerWindowSize = DEFAULT_BREAKER_WINDOW_SIZE;

    /**
     * Failure rate of the window, in percent, from which the breaker opens
     * (or opens again after the trial lookups).
     */
    @Min(value = 1, message = "market.course.breaker-failure-rate-threshold must be between 1 and "
            + MAX_FAILURE_RATE_THRESHOLD)
    @Max(value = MAX_FAILURE_RATE_THRESHOLD, message = "market.course.breaker-failure-rate-threshold must be between "
            + "1 and " + MAX_FAILURE_RATE_THRESHOLD)
    private int breakerFailureRateThreshold = DEFAULT_BREAKER_FAILURE_RATE_THRESHOLD;

    /**
     * Number of recorded lookups needed before the breaker may open; never
     * more than the window size.
     */
    @Min(value = 1, message = "market.course.breaker-minimum-calls must be between 1 and " + MAX_WINDOW_SIZE)
    @Max(value = MAX_WINDOW_SIZE,
            message = "market.course.breaker-minimum-calls must be between 1 and " + MAX_WINDOW_SIZE)
    private int breakerMinimumCalls = DEFAULT_BREAKER_MINIMUM_CALLS;

    /**
     * Time that the breaker rejects every lookup after opening, in
     * milliseconds.
     */
    @Min(value = 1, message = "market.course.breaker-open-duration-ms must be 1 or more")
    private int breakerOpenDurationMs = DEFAULT_BREAKER_OPEN_DURATION_MS;

    /**
     * Number of trial lookups admitted while the breaker is half-open; never
     * more than the minimum calls, because the library decides after the
     * smaller of the two numbers of outcomes.
     */
    @Min(value = 1, message = "market.course.breaker-half-open-calls must be between 1 and " + MAX_WINDOW_SIZE)
    @Max(value = MAX_WINDOW_SIZE,
            message = "market.course.breaker-half-open-calls must be between 1 and " + MAX_WINDOW_SIZE)
    private int breakerHalfOpenCalls = DEFAULT_BREAKER_HALF_OPEN_CALLS;

    /**
     * Interval between two WARNs of the same kind, in minutes; the WARNs in
     * between are written at DEBUG with a running count.
     */
    @Min(value = 1, message = "market.course.warn-interval-minutes must be between 1 and "
            + MAX_WARN_INTERVAL_MINUTES)
    @Max(value = MAX_WARN_INTERVAL_MINUTES, message = "market.course.warn-interval-minutes must be between 1 and "
            + MAX_WARN_INTERVAL_MINUTES)
    private int warnIntervalMinutes = DEFAULT_WARN_INTERVAL_MINUTES;

    /**
     * Cross-field rule: the minimum calls cannot exceed the window, or the
     * breaker could never open. It is a getter-only property, so the binder
     * ignores it and the validator reports it.
     *
     * @return whether the minimum calls fit in the window
     */
    @AssertTrue(message = "market.course.breaker-minimum-calls must not exceed market.course.breaker-window-size")
    public boolean isBreakerMinimumCallsWithinWindow() {
        return breakerMinimumCalls <= breakerWindowSize;
    }

    /**
     * Cross-field rule: the half-open calls cannot exceed the minimum calls.
     * The library takes the half-open decision after the smaller of the two
     * numbers of outcomes, whereas the capability decides after all the
     * trials.
     *
     * @return whether the half-open calls fit in the minimum calls
     */
    @AssertTrue(message = "market.course.breaker-half-open-calls must not exceed "
            + "market.course.breaker-minimum-calls")
    public boolean isBreakerHalfOpenCallsWithinMinimumCalls() {
        return breakerHalfOpenCalls <= breakerMinimumCalls;
    }
}
