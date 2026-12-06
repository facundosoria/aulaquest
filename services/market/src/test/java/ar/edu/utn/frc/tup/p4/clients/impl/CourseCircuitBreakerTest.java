package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.State;
import io.github.resilience4j.circuitbreaker.CircuitBreaker.StateTransition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Behaviour of the Cursos circuit breaker wrapper (US-8067 T02, AD1-AD6, AD11): admission and rejection, the attempt
 * cap by state, the failure classifier, the open duration, the trial outcomes and the recording discipline, on
 * scripted lookup functions and a {@link MutableClock}. Nothing here sleeps or reaches a server.
 *
 * <p>Classification is asserted through behaviour only: after two lookups that end the same way in a breaker of window
 * 2, the next lookup is rejected exactly when that ending counts as a failure. A {@code probe} lookup is one that
 * records a success and tells which attempt cap it was given, or that it was rejected. Every small-window setup keeps
 * {@code half-open-calls} within {@code minimum-calls} (AD12).
 */
class CourseCircuitBreakerTest {

    private static final Duration OPEN_FOR = Duration.ofMillis(CourseClientProperties.DEFAULT_BREAKER_OPEN_DURATION_MS);
    private static final Duration ONE_MILLI = Duration.ofMillis(1);
    private static final int MAX_ATTEMPTS = CourseClientProperties.DEFAULT_RETRY_MAX_ATTEMPTS;
    private static final int REJECTED = 0;
    private static final int BURST = 100;
    private static final long TIMEOUT_SECONDS = 10;
    private static final String SECRET = "BODY-MARKER-secret";
    private static final String USER_ID = "user-8067";
    private static final String TOKEN = "token-s3cret";
    private static final String COURSE_ID = "course-4242";
    private static final String CLIENT_CATEGORY = GatewayCourseCohortClient.class.getName();
    private static final String LIBRARY_CATEGORY = "io.github.resilience4j";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final IntFunction<String> SUCCEEDING = cap -> "ok";

    private final MutableClock clock = new MutableClock();
    private final LogCapture clientLogs = new LogCapture(CLIENT_CATEGORY);
    private final LogCapture libraryLogs = new LogCapture(LIBRARY_CATEGORY);
    private final ExecutorService executor = Executors.newFixedThreadPool(3);

    @AfterEach
    void releaseResources() {
        executor.shutdownNow();
        libraryLogs.close();
        clientLogs.close();
    }

    /** Captures one logger category at DEBUG on a list and puts the logger back as it was. */
    private static final class LogCapture {
        private final Logger logger;
        private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        private final Level level;
        private final boolean additive;

        LogCapture(String category) {
            logger = (Logger) LoggerFactory.getLogger(category);
            level = logger.getLevel();
            additive = logger.isAdditive();
            logger.setLevel(Level.DEBUG);
            logger.setAdditive(false);
            appender.start();
            logger.addAppender(appender);
        }

        List<ILoggingEvent> events() {
            return appender.list;
        }

        void close() {
            logger.detachAppender(appender);
            appender.stop();
            logger.setAdditive(additive);
            logger.setLevel(level);
        }
    }

    private static CourseClientProperties properties(int window, int minimum, int halfOpen) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBreakerWindowSize(window);
        properties.setBreakerMinimumCalls(minimum);
        properties.setBreakerHalfOpenCalls(halfOpen);
        return properties;
    }

    private CourseCircuitBreaker breaker(int size) {
        return new CourseCircuitBreaker(properties(size, size, size), clock, clientLogs.logger);
    }

    private static IntFunction<String> throwing(Throwable failure) {
        return cap -> CourseCircuitBreakerTest.<RuntimeException>sneakyThrow(failure);
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable> String sneakyThrow(Throwable failure) throws E {
        throw (E) failure;
    }

    private static Throwable run(CourseCircuitBreaker breaker, IntFunction<String> lookup) {
        return catchThrowable(() -> breaker.execute(lookup));
    }

    /** Runs a lookup that succeeds and returns the attempt cap it was given, or {@code REJECTED}. */
    private static int probe(CourseCircuitBreaker breaker) {
        AtomicInteger cap = new AtomicInteger(REJECTED);
        run(breaker, given -> {
            cap.set(given);
            return "ok";
        });
        return cap.get();
    }

    private static CourseServiceUnavailableException down() {
        return new CourseServiceUnavailableException(new ResourceAccessException("down"));
    }

    /** Records {@code failures} lookups that end in a connection error. */
    private static void fail(CourseCircuitBreaker breaker, int failures) {
        for (int i = 0; i < failures; i++) {
            run(breaker, throwing(down()));
        }
    }

    /** Opens a breaker whose minimum calls is {@code minimum} and moves the clock just past the open duration. */
    private void halfOpen(CourseCircuitBreaker breaker, int minimum) {
        fail(breaker, minimum);
        clock.advance(OPEN_FOR.plus(ONE_MILLI));
    }

    /**
     * Plays a script: {@code F} a lookup that fails with {@code failure}, {@code S} one that succeeds, {@code W} waits out
     * the open duration.
     */
    private void play(CourseCircuitBreaker breaker, String script, Throwable failure) {
        for (char step : script.toCharArray()) {
            switch (step) {
                case 'F' -> run(breaker, throwing(new CourseServiceUnavailableException(failure)));
                case 'S' -> run(breaker, SUCCEEDING);
                case 'W' -> clock.advance(OPEN_FOR.plus(ONE_MILLI));
                default -> throw new IllegalArgumentException("Unknown script step: " + step);
            }
        }
    }

    private static boolean carriesData(String text) {
        return text != null && (text.contains(SECRET) || text.contains(USER_ID) || text.contains(TOKEN)
                || text.contains(COURSE_ID));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("latch released in time").isTrue();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted", interrupted);
        }
    }

    private static Throwable jacksonFailure(InputStream body) {
        return catchThrowable(() -> MAPPER.readTree(body));
    }

    private static Arguments cause(String label, Throwable cause, boolean failure) {
        return arguments(named(label, cause), failure);
    }

    /** A {@code RestClientException} chain whose {@code IOException} sits at link {@code index}, counting from 0. */
    private static RestClientException ioAtLink(int index) {
        RestClientException link = new RestClientException("extract", new IOException("deep"));
        for (int i = 1; i < index; i++) {
            link = new RestClientException("extract", link);
        }
        return link;
    }

    private static HttpServerErrorException serverError(int status, boolean retryAfter, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (retryAfter) {
            headers.set(HttpHeaders.RETRY_AFTER, "1");
        }
        return HttpServerErrorException.create(HttpStatus.valueOf(status), "", headers,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private static HttpClientErrorException clientError(int status, String body) {
        return HttpClientErrorException.create(HttpStatus.valueOf(status), "", new HttpHeaders(),
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    static Stream<Arguments> causes() {
        InputStream stalled = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new SocketTimeoutException("Read timed out");
            }
        };
        Stream<Arguments> failures = Stream.of(
                cause("connection error or timeout", new ResourceAccessException("down"), true),
                cause("Gateway service-unavailable 503", serverError(503, false,
                        "{\"type\":\"https://tpi.utn.frc/errors/service-unavailable\"}"), true),
                cause("no service token", new ServiceTokenUnavailableException("no token"), true),
                cause("200 body that stalls (IOException in the chain)",
                        new RestClientException("extract", jacksonFailure(stalled)), true),
                cause("IOException at link 15, the last one followed", ioAtLink(15), true));
        Stream<Arguments> serverErrors = Stream.of(500, 502, 503, 504).flatMap(status -> Stream.of(
                cause(status + " without Retry-After", serverError(status, false, ""), true),
                cause(status + " with Retry-After", serverError(status, true, ""), true)));
        Stream<Arguments> statuses = Stream.of(400, 401, 405, 408, 409, 410, 422, 429).map(status ->
                cause(status + " is not a health signal", clientError(status, ""), false));
        Stream<Arguments> others = Stream.of(
                cause("Cursos 403 (scope)", clientError(403, ""), false),
                cause("Cursos 404 (cohort not available)", clientError(404, ""), false),
                cause("Gateway 403 with a catalog type", clientError(403,
                        "{\"type\":\"https://tpi.utn.frc/errors/pending-account\"}"), false),
                cause("Gateway 404 with a catalog type", clientError(404,
                        "{\"type\":\"https://tpi.utn.frc/errors/route-not-found\"}"), false),
                cause("reply that is no decision", new IllegalStateException("Unexpected Cursos status 204"), false),
                cause("200 body that does not parse (no IOException)", new RestClientException("extract",
                        jacksonFailure(new ByteArrayInputStream("{not json".getBytes(StandardCharsets.UTF_8)))), false),
                cause("IOException at link 16, beyond the depth cap", ioAtLink(16), false));
        return Stream.of(failures, serverErrors, statuses, others).flatMap(rows -> rows);
    }

    static Stream<Arguments> uncounted() {
        Error error = new LinkageError("unexpected error");
        RuntimeException unexpected = new IllegalArgumentException("unexpected");
        return Stream.of(arguments(named("an Error", error), error), arguments(named("a RuntimeException", unexpected),
                unexpected));
    }

    @Test
    @DisplayName("Given an open breaker, when 100 lookups arrive, then each is unavailable with the rejection as its "
            + "cause, none runs the lookup and nothing is logged")
    void execute_openBreaker_rejectsSilentlyWithoutCallingTheLookup() {
        CourseCircuitBreaker breaker = breaker(2);
        fail(breaker, 2);
        clientLogs.events().clear();
        AtomicInteger calls = new AtomicInteger();

        for (int i = 0; i < BURST; i++) {
            Throwable thrown = run(breaker, cap -> "called " + calls.incrementAndGet());
            assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                    .hasCauseInstanceOf(CallNotPermittedException.class);
        }

        assertThat(calls).hasValue(0);
        assertThat(clientLogs.events()).isEmpty();
    }

    @ParameterizedTest(name = "retry-max-attempts {0}")
    @ValueSource(ints = {1, 2})
    @DisplayName("Given a CLOSED breaker, when a lookup is admitted, then it gets retry-max-attempts as its cap "
            + "(a trial gets 1: see the open duration test)")
    void execute_closed_givesTheConfiguredCap(int maxAttempts) {
        CourseClientProperties properties = properties(2, 2, 2);
        properties.setRetryMaxAttempts(maxAttempts);

        assertThat(probe(new CourseCircuitBreaker(properties, clock, clientLogs.logger)))
                .isEqualTo(maxAttempts);
    }

    @Test
    @DisplayName("Given the breaker disabled, when 50 lookups fail, then none is rejected, each keeps the full cap "
            + "and nothing is logged")
    void execute_disabled_passesThroughAndNeverRejects() {
        CourseClientProperties properties = properties(2, 2, 2);
        properties.setBreakerEnabled(false);
        CourseCircuitBreaker breaker = new CourseCircuitBreaker(properties, clock, clientLogs.logger);
        List<Integer> caps = new ArrayList<>();

        for (int i = 0; i < 50; i++) {
            run(breaker, cap -> {
                caps.add(cap);
                return sneakyThrow(down());
            });
        }

        assertThat(caps).hasSize(50).containsOnly(MAX_ATTEMPTS);
        assertThat(probe(breaker)).isEqualTo(MAX_ATTEMPTS);
        assertThat(clientLogs.events()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("causes")
    @DisplayName("Given two lookups that end the same way, when another arrives, then it is rejected only if that "
            + "ending says Cursos is unhealthy, and the caller still gets the original exception")
    void execute_cause_opensTheBreakerOnlyForFailureOutcomes(Throwable cause, boolean failure) {
        CourseCircuitBreaker breaker = breaker(2);
        CourseServiceUnavailableException unavailable = new CourseServiceUnavailableException(cause);

        assertThat(run(breaker, throwing(unavailable))).isSameAs(unavailable);
        assertThat(run(breaker, throwing(unavailable))).isSameAs(unavailable);

        assertThat(probe(breaker) == REJECTED).isEqualTo(failure);
    }

    @ParameterizedTest(name = "{0} is recorded as a success and propagates unchanged")
    @MethodSource("uncounted")
    @DisplayName("Given an unexpected error in a half-open trial, when it ends the trial, then it propagates unchanged, "
            + "counts as a success and does not leak the permit")
    void execute_unexpectedThrowable_isASuccessAndFreesThePermit(Throwable unexpected, Throwable expected) {
        CourseCircuitBreaker breaker = new CourseCircuitBreaker(properties(2, 2, 1), clock, clientLogs.logger);
        halfOpen(breaker, 2);

        assertThat(run(breaker, throwing(unexpected))).isSameAs(expected);

        assertThat(probe(breaker)).as("closed again, so the next lookup gets the full cap").isEqualTo(MAX_ATTEMPTS);
    }

    @Test
    @DisplayName("Given one failing lookup, when another arrives, then it is admitted: a lookup is one outcome and "
            + "the lookup function runs once")
    void execute_oneFailingLookup_isOneOutcome() {
        CourseCircuitBreaker breaker = breaker(2);
        AtomicInteger calls = new AtomicInteger();

        run(breaker, cap -> {
            calls.incrementAndGet();
            return sneakyThrow(down());
        });

        assertThat(calls).hasValue(1);
        assertThat(probe(breaker)).isEqualTo(MAX_ATTEMPTS);
    }

    @Test
    @DisplayName("Given a failing lookup, when it is recorded, then the library only ever sees a fixed throwable with "
            + "no message and no cause")
    void execute_failure_recordsOnlyASanitizedThrowableInTheLibrary() {
        CourseCircuitBreaker breaker = breaker(2);

        run(breaker, throwing(new CourseServiceUnavailableException(new ResourceAccessException(SECRET))));

        assertThat(libraryLogs.events()).filteredOn(event -> event.getThrowableProxy() != null).singleElement()
                .satisfies(event -> {
                    assertThat(event.getThrowableProxy().getClassName())
                            .isEqualTo(CourseServiceUnavailableException.class.getName());
                    assertThat(event.getThrowableProxy().getMessage()).isNull();
                    assertThat(event.getThrowableProxy().getCause()).isNull();
                });
        assertThat(libraryLogs.events()).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains(SECRET));
    }

    @Test
    @DisplayName("Given an open breaker, when lookups arrive, then they are rejected up to and including the deadline, "
            + "rejections do not move it and the first lookup after it is the first trial")
    void execute_open_rejectsUntilTheDeadlineAndAdmitsTheFirstTrialAfterIt() {
        CourseCircuitBreaker breaker = breaker(2);
        fail(breaker, 2);

        clock.advance(OPEN_FOR.dividedBy(2));
        assertThat(probe(breaker)).as("half of the open duration").isEqualTo(REJECTED);
        clock.advance(OPEN_FOR.dividedBy(2).minus(ONE_MILLI));
        assertThat(IntStream.range(0, BURST).map(i -> probe(breaker))).as("1 ms before the deadline")
                .containsOnly(REJECTED);
        clock.advance(ONE_MILLI);
        assertThat(probe(breaker)).as("exactly the deadline").isEqualTo(REJECTED);
        clock.advance(ONE_MILLI);
        assertThat(probe(breaker)).as("1 ms after the deadline: the first trial, one attempt").isEqualTo(1);
    }

    @Test
    @DisplayName("Given failed trials, when the last one ends, then a full new open duration starts from it")
    void execute_failedTrials_openAgainForAFullOpenDuration() {
        CourseCircuitBreaker breaker = breaker(3);
        halfOpen(breaker, 3);
        fail(breaker, 3);

        clock.advance(OPEN_FOR);
        assertThat(probe(breaker)).as("exactly the new deadline").isEqualTo(REJECTED);
        clock.advance(ONE_MILLI);
        assertThat(probe(breaker)).as("1 ms after the new deadline").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0} trials {1}: opens again = {2}")
    @CsvSource({"3, SFF, true", "3, SSF, false", "3, SSS, false", "2, SF, true"})
    @DisplayName("Given trials with mixed outcomes at threshold 50, when all end, then the breaker opens again from "
            + "50% of failures and closes, with the full cap, below it")
    void execute_trialOutcomes_decideAtTheThreshold(int size, String trials, boolean opensAgain) {
        CourseCircuitBreaker breaker = breaker(size);
        halfOpen(breaker, size);

        trials.chars().forEach(outcome -> run(breaker, outcome == 'S' ? SUCCEEDING : throwing(down())));

        assertThat(probe(breaker)).isEqualTo(opensAgain ? REJECTED : MAX_ATTEMPTS);
    }

    @Test
    @DisplayName("Given 3 trials still running, when a 4th lookup arrives, then it is rejected without running, and "
            + "the 3 trials are recorded when they end")
    void execute_trialPermitsInUse_rejectTheNextLookupAndEveryTrialIsRecorded() throws Exception {
        CourseCircuitBreaker breaker = breaker(3);
        halfOpen(breaker, 3);
        CountDownLatch entered = new CountDownLatch(3);
        CountDownLatch release = new CountDownLatch(1);
        List<Future<String>> trials = IntStream.range(0, 3).mapToObj(i -> executor.submit(
                () -> breaker.execute(cap -> {
                    entered.countDown();
                    await(release);
                    return "ok";
                }))).toList();
        await(entered);

        assertThat(probe(breaker)).as("4th lookup while the 3 trials run").isEqualTo(REJECTED);
        release.countDown();
        for (Future<String> trial : trials) {
            trial.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(probe(breaker)).as("3 recorded successes closed it").isEqualTo(MAX_ATTEMPTS);
    }

    @Test
    @DisplayName("Given a lookup admitted while CLOSED, when it ends after the breaker went half-open, then it is "
            + "recorded as a trial outcome (accepted race R10)")
    void execute_lookupAdmittedWhileClosed_endingInHalfOpen_countsAsATrialOutcome() throws Exception {
        CourseCircuitBreaker breaker = breaker(2);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<Throwable> straggler = executor.submit(() -> run(breaker, cap -> {
            started.countDown();
            await(release);
            return sneakyThrow(down());
        }));
        await(started);
        halfOpen(breaker, 2);
        assertThat(probe(breaker)).as("the first trial succeeds").isEqualTo(1);

        release.countDown();
        straggler.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        assertThat(probe(breaker)).as("1 success + the late failure = 50%: open again").isEqualTo(REJECTED);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "CLOSED to OPEN; 2; ''; FF; WARN; Cursos membership circuit breaker opened: from=CLOSED, failureRate=100.0",
            "OPEN to HALF_OPEN; 2; FFW; S; INFO; Cursos membership circuit breaker half-open",
            "HALF_OPEN to CLOSED; 2; FFWS; S; INFO; Cursos membership circuit breaker closed, from=HALF_OPEN",
            "HALF_OPEN to OPEN (1 of 2); 2; FFWS; F; WARN; Cursos membership circuit breaker opened: from=HALF_OPEN, failureRate=50.0",
            "HALF_OPEN to OPEN (2 of 3); 3; FFFWS; FF; WARN; Cursos membership circuit breaker opened: from=HALF_OPEN, failureRate=66.7"})
    @DisplayName("Given a breaker about to change state, when it does, then exactly one line is written by the breaker "
            + "through the injected logger, at the level of the new state, with no throwable")
    void execute_stateChange_writesExactlyOneLine(String transition, int size, String setup, String step, String level,
            String message) {
        CourseCircuitBreaker breaker = breaker(size);
        play(breaker, setup, new ResourceAccessException("down"));
        clientLogs.events().clear();

        play(breaker, step, new ResourceAccessException("down"));

        assertThat(clientLogs.events()).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).hasToString(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    @DisplayName("Given a transition to a state other than OPEN, HALF_OPEN or CLOSED, when it is reported, then nothing is written")
    void logTransition_otherTargetStates_areIgnored() {
        for (State target : List.of(State.DISABLED, State.METRICS_ONLY, State.FORCED_OPEN)) {
            CourseCircuitBreaker.logTransition(StateTransition.transitionBetween("test", State.CLOSED, target), 0f, clientLogs.logger);
        }

        assertThat(clientLogs.events()).isEmpty();
    }

    @Test
    @DisplayName("Given lookups whose exception carries a body marker, a user id, a token and a course id, when the breaker opens, "
            + "half-opens, closes and opens again, then no line of the client or of the library carries any of them")
    void execute_stateChanges_neverWriteRequestOrReplyData() {
        CourseCircuitBreaker breaker = breaker(2);
        String leaky = String.join(" ", SECRET, USER_ID, TOKEN, COURSE_ID);

        play(breaker, "FFWSSFF", new ResourceAccessException(leaky));

        assertThat(clientLogs.events()).hasSize(4).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(CourseCircuitBreakerTest::carriesData);
        assertThat(clientLogs.events()).extracting(ILoggingEvent::getThrowableProxy).containsOnlyNulls();
        assertThat(libraryLogs.events()).isNotEmpty().noneMatch(event -> carriesData(event.getFormattedMessage())
                || event.getThrowableProxy() != null && carriesData(event.getThrowableProxy().getMessage()));
    }
}
