package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer.CapturedRequest;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer.Reply;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseMembership;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.junit.jupiter.api.AfterEach;
import org.mockito.InOrder;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.UnknownContentTypeException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.core.JacksonException;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the Cursos membership client against a fake Cursos (US-5202 T01, US-7343 T04): the real T02 bearer
 * interceptor over a Mockito token provider, so the tests assert what reaches the wire and what comes back. Formerly
 * {@code CourseMembershipResolverTest}; no log line may carry the user id.
 */
class GatewayCourseCohortClientTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final String STUB_TOKEN = "stub-token";
    private static final String JSON = "application/json";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String ERRORS = "https://tpi.utn.frc/errors/";
    private static final String MARKER = "BODY-MARKER";
    private static final int OK = 200;
    private static final String WEB_LOGGER = "org.springframework.web";
    private static final String HTTP_LOGGER = "org.springframework.http";
    /** An error body with the marker in every field the resolver might read or be tempted to log. */
    private static final String HOSTILE_BODY = "{\"type\":\"https://example.org/" + MARKER + "\",\"title\":\""
            + MARKER + "\",\"detail\":\"" + MARKER + "\",\"role\":\"" + MARKER + "\"}";
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(500);
    /**
     * Address that usually drops TCP connects silently. It is private RFC 1918 space, so a network may route it or
     * reject it fast; {@link #assumeConnectAttemptsHang()} skips the test when the connect does not hang.
     */
    private static final String BLACKHOLE_HOST = "10.255.255.1";
    private static final int BLACKHOLE_PORT = 81;
    private static final String BLACKHOLE_URL = "http://" + BLACKHOLE_HOST + ":" + BLACKHOLE_PORT;
    private static final int PROBE_TIMEOUT_MS = 1000;
    private static final Reply MEMBER = FakeCursosServer.reply(OK, JSON, "{\"role\":\"STUDENT\"}");
    private static final CohortMembership STUDENT_ONLY = new CohortMembership(null, MembershipRole.STUDENT, false, null);
    /** A Gateway catalog refusal, the first kind of bounded WARN (US-8067 T02). */
    private static final Reply GATEWAY_REJECTION = FakeCursosServer.reply(403, PROBLEM_JSON,
            "{\"type\":\"" + ERRORS + "pending-account\"}");
    /** The Gateway itself is down: a {@code 503} with the catalog type {@code service-unavailable}. */
    private static final Reply GATEWAY_UNAVAILABLE = FakeCursosServer.reply(503, PROBLEM_JSON,
            "{\"type\":\"" + ERRORS + "service-unavailable\"}");
    private static final Duration WARN_INTERVAL =
            Duration.ofMinutes(CourseClientProperties.DEFAULT_WARN_INTERVAL_MINUTES);
    /** A failing lookup that makes exactly one request: a {@code 5xx} with {@code Retry-After} is not retried. */
    private static final Reply FAILS_FAST = status(500).withHeader("Retry-After", "1");
    private static final Duration OPEN_DURATION = Duration.ofMillis(CourseClientProperties.DEFAULT_BREAKER_OPEN_DURATION_MS);
    private static final int WINDOW = CourseClientProperties.DEFAULT_BREAKER_WINDOW_SIZE;
    private static final String SECRET_USER = "user-secret-id";
    private static final String SECRET_COURSE = "course-secret-id";
    private static final String BREAKER_LINES = "Cursos membership circuit breaker";
    private static final String OPENED_FROM_CLOSED = BREAKER_LINES + " opened: from=CLOSED, failureRate=100.0";
    private static final String OPENED_FROM_HALF_OPEN = BREAKER_LINES + " opened: from=HALF_OPEN, failureRate=100.0";
    private static final String HALF_OPENED = BREAKER_LINES + " half-open";
    private static final String CLOSED_FROM_HALF_OPEN = BREAKER_LINES + " closed, from=HALF_OPEN";
    private static final int TRIALS = CourseClientProperties.DEFAULT_BREAKER_HALF_OPEN_CALLS;
    private static final Duration SILENT_PEER_DELAY = Duration.ofSeconds(5);
    private static final String LIBRARY_LOGGER = "io.github.resilience4j";
    private static final int SHORT_READ_TIMEOUT_MS = 50;
    private static final int UNREJECTED_LOOKUPS = 50;
    private static final int CONCURRENT_LOOKUPS = 50;
    private static final long CONCURRENT_TIMEOUT_SECONDS = 30;

    @RegisterExtension
    final FakeCursosServer fake = new FakeCursosServer();

    private final AtomicLong clock = new AtomicLong();
    /** Wall time of the breaker, a second clock on purpose: the policy and the throttle use {@link #clock}. */
    private final MutableClock breakerClock = new MutableClock();
    private final List<Duration> pauses = new ArrayList<>();
    /** Attempts that fail with a refused connection before reaching the fake (see {@link #gatewayClient()}). */
    private final AtomicInteger connectionsToDrop = new AtomicInteger();
    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final Logger resolverLogger = (Logger) LoggerFactory.getLogger(GatewayCourseCohortClient.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Level originalLevel;

    /**
     * The application properties pin {@code logging.level.root=WARN}, which hides the INFO line once a Spring context
     * has run in the same JVM, so the resolver logger is raised to INFO for the test and restored afterwards.
     */
    @BeforeEach
    void captureResolverLogs() {
        originalLevel = resolverLogger.getLevel();
        resolverLogger.setLevel(Level.INFO);
        logs.start();
        resolverLogger.addAppender(logs);
    }

    @AfterEach
    void releaseResolverLogs() {
        RequestContextHolder.resetRequestAttributes();
        resolverLogger.detachAppender(logs);
        logs.stop();
        resolverLogger.setLevel(originalLevel);
    }

    static Stream<Arguments> blankIds() {
        return Stream.of(
                arguments(null, "U1"),
                arguments("", "U1"),
                arguments("  ", "U1"),
                arguments("C1", null),
                arguments("C1", ""),
                arguments("C1", "  "));
    }

    /**
     * Replies that are not a decision: (status, content type, body, redirect target, expected cause type, requests
     * that reach the fake). A {@code 401} is sent once, a {@code 500} or {@code 503} by the
     * lookup retry.
     */
    static Stream<Arguments> nonDecidingOutcomes() {
        return Stream.concat(
                IntStream.of(400, 405, 408, 409, 410, 422, 429)
                        .mapToObj(status -> arguments(status, JSON, "{}", null, HttpStatusCodeException.class, 1)),
                Stream.of(
                        arguments(500, JSON, "{}", null, HttpStatusCodeException.class, 2),
                        arguments(503, JSON, "{}", null, HttpStatusCodeException.class, 2),
                        arguments(401, JSON, "{}", null, HttpStatusCodeException.class, 1),
                        arguments(204, null, "", null, IllegalStateException.class, 1),
                        arguments(201, JSON, "{\"role\":\"STUDENT\"}", null, IllegalStateException.class, 1),
                        arguments(203, JSON, "{\"role\":\"STUDENT\"}", null, IllegalStateException.class, 1),
                        arguments(302, null, "", "/elsewhere", IllegalStateException.class, 1),
                        arguments(OK, JSON, "", null, IllegalStateException.class, 1),
                        arguments(OK, JSON, "null", null, IllegalStateException.class, 1),
                        arguments(OK, JSON, "{not json", null, RestClientException.class, 1)));
    }

    /**
     * Retry scenarios: (label, max attempts, first reply or {@code null} for a refused connection, later reply,
     * requests that reach the fake, waits, membership or {@code null} for unavailable, text of the single WARN or
     * {@code null} for none).
     */
    static Stream<Arguments> retryMatrix() {
        Reply unparseable = FakeCursosServer.reply(OK, JSON, "{not json");
        return Stream.of(
                        IntStream.of(500, 502, 503, 504).mapToObj(code ->
                                arguments("status " + code + " then member", 2, status(code), MEMBER, 2, 1, STUDENT_ONLY, null)),
                        Stream.of(
                                arguments("gateway 503 then member", 2, GATEWAY_UNAVAILABLE, MEMBER, 2, 1, STUDENT_ONLY, null),
                                arguments("connection error then member", 2, null, MEMBER, 1, 1, STUDENT_ONLY, null),
                                arguments("503 then 404", 2, status(503), status(404), 2, 1, CohortMembership.none(), null),
                                arguments("503 then 403", 2, status(503), status(403), 2, 1, null, "course.enrollment.read"),
                                arguments("503 then 500", 2, status(503), status(500), 2, 1, null,
                                        "error=InternalServerError, status=500, courseId=C1, attempts=2"),
                                arguments("503 then unparseable 200", 2, status(503), unparseable, 2, 1, null, "attempts=2"),
                                arguments("503 then 204", 2, status(503), FakeCursosServer.reply(204, null, ""), 2, 1, null,
                                        "error=IllegalStateException, status=204, courseId=C1, attempts=2"),
                                arguments("max 1, connection error", 1, null, MEMBER, 0, 0, null, "attempts=1")),
                        IntStream.of(500, 502, 503, 504).mapToObj(code -> arguments("max 1, status " + code, 1,
                                status(code), MEMBER, 1, 0, null, "status=" + code + ", courseId=C1, attempts=1")),
                        IntStream.of(500, 502, 503, 504).mapToObj(code -> arguments("status " + code + " with Retry-After",
                                2, status(code).withHeader("Retry-After", "1"), MEMBER, 1, 0, null,
                                "status=" + code + ", courseId=C1, attempts=1")))
                .flatMap(Function.identity());
    }

    private static Reply status(int code) {
        return FakeCursosServer.reply(code, JSON, "{}");
    }

    static Stream<Arguments> tokenProviderFailures() {
        return Stream.of(
                arguments(new ServiceTokenUnavailableException("token endpoint down")),
                arguments(new IllegalStateException(MARKER)));
    }

    /**
     * Failures whose WARN is asserted: (label, simple class name of the cause, status in the log or {@code null},
     * attempts made, arrangement of the fake and the provider). The "timeout" row has a 500 ms read timeout and a
     * frozen clock, so the gate is open and the lookup retries once.
     */
    static Stream<Arguments> loggedFailures() {
        return Stream.of(
                logged("500", "InternalServerError", 500, 2,
                        test -> test.fake.respond(500, JSON, "{\"note\":\"" + MARKER + "\"}")),
                logged("204", "IllegalStateException", 204, 1, test -> test.fake.respond(204, null, "")),
                logged("empty 200", "IllegalStateException", OK, 1, test -> test.fake.respond(OK, JSON, "")),
                logged("timeout", "ResourceAccessException", null, 2, test -> {
                    test.fake.respond(OK, JSON, "{}");
                    test.fake.delay(Duration.ofSeconds(2));
                }),
                logged("connection refused twice", "ResourceAccessException", null, 2,
                        test -> test.connectionsToDrop.set(2)),
                logged("token failure", "ServiceTokenUnavailableException", null, 1,
                        test -> TokenStubs.token(doThrow(new ServiceTokenUnavailableException(MARKER)).when(test.provider), AUDIENCE, SCOPE)),
                logged("unexpected", "IllegalStateException", null, 1,
                        test -> TokenStubs.token(doThrow(new IllegalStateException(MARKER)).when(test.provider), AUDIENCE, SCOPE)),
                logged("html 200", "UnknownContentTypeException", null, 1,
                        test -> test.fake.respond(OK, "text/html", "<p>" + MARKER + "</p>")));
    }

    /** A {@code 404} of Cursos itself (no Gateway type): the cohort is missing or deactivated (US-7343 T05). */
    static Stream<Arguments> cohortUnavailableReplies() {
        return nonCatalogReplies(404);
    }

    /** A {@code 403} of Cursos itself (no Gateway type): Mercado lacks {@code course.enrollment.read} (US-7343 T05). */
    static Stream<Arguments> missingScopeReplies() {
        return nonCatalogReplies(403);
    }

    /**
     * Replies with the given status that are not a Gateway catalog type: no body, not JSON, empty, Cursos' own error
     * bodies, no {@code type}, a non-textual {@code type}, other types and a catalog look-alike (the match is exact).
     */
    private static Stream<Arguments> nonCatalogReplies(int status) {
        return Stream.of(
                arguments(status, null, ""),
                arguments(status, "text/plain", "Forbidden " + MARKER),
                arguments(status, PROBLEM_JSON, ""),
                // Cursos' own error bodies (code FORBIDDEN / NOT_FOUND with free text).
                arguments(status, JSON, "{\"status\":404,\"code\":\"NOT_FOUND\",\"message\":\"Cohort not found\"}"),
                arguments(status, JSON, "{\"status\":403,\"code\":\"FORBIDDEN\",\"message\":\"Access is denied\"}"),
                arguments(status, PROBLEM_JSON, "{\"title\":\"" + MARKER + "\"}"),
                arguments(status, PROBLEM_JSON, "{\"type\":42,\"title\":\"" + MARKER + "\"}"),
                arguments(status, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "not-a-member-" + MARKER + "\"}"),
                arguments(status, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "Invalid-Audience\"}"),
                arguments(status, PROBLEM_JSON,
                        "{\"type\":\"https://example.org/other\",\"detail\":\"invalid-audience\"}"));
    }

    /**
     * Every type of the Gateway catalog (written out here, independent of the production constant) on a
     * {@code 403} and on a {@code 404}.
     */
    static Stream<Arguments> gatewayCatalogReplies() {
        return Stream.of("not-authenticated", "session-closed", "session-superseded", "pending-account",
                        "password-change-required", "onboarding-pending", "invalid-audience", "access-denied",
                        "route-not-found", "method-not-allowed", "too-many-attempts", "unexpected-error",
                        "service-unavailable")
                .flatMap(name -> Stream.of(403, 404).map(status -> arguments(status, ERRORS + name)));
    }

    /**
     * Every failure the resolver can meet, each with the marker planted where it could leak: error bodies, the
     * fields the code reads (error {@code type}, reply role and cohort), a value that breaks parsing, a header, and
     * the messages of the token provider. Each row is (label, arrangement of the fake and the provider).
     */
    static Stream<Arguments> everyFailureRow() {
        String catalogType = "{\"type\":\"" + ERRORS + "invalid-audience\",\"title\":\"" + MARKER
                + "\",\"detail\":\"" + MARKER + "\"}";
        return Stream.of(
                        IntStream.of(400, 401, 405, 408, 409, 410, 422, 429, 500, 503)
                                .mapToObj(status -> logged("status " + status,
                                        test -> test.fake.respond(status, PROBLEM_JSON, HOSTILE_BODY))),
                        Stream.of(403, 404).flatMap(status -> Stream.of(
                                logged(status + " non-catalog type",
                                        test -> test.fake.respond(status, PROBLEM_JSON, HOSTILE_BODY)),
                                logged(status + " catalog type",
                                        test -> test.fake.respond(status, PROBLEM_JSON, catalogType)),
                                logged(status + " plain text",
                                        test -> test.fake.respond(status, "text/plain", "Denied " + MARKER)))),
                        Stream.of(
                                logged("204", test -> test.fake.respond(204, null, "")),
                                logged("302", test -> test.fake.redirect(302, "/elsewhere-" + MARKER)),
                                logged("201 with a valid body", test -> test.fake.respond(201, JSON,
                                        "{\"role\":\"STUDENT\",\"note\":\"" + MARKER + "\"}")),
                                logged("200 empty", test -> test.fake.respond(OK, JSON, "")),
                                logged("200 null", test -> test.fake.respond(OK, JSON, "null")),
                                logged("200 unparseable", test -> test.fake.respond(OK, JSON, "{not json " + MARKER)),
                                logged("200 html", test -> test.fake.respond(OK, "text/html", "<p>" + MARKER + "</p>")),
                                logged("200 can_write that breaks parsing", test -> test.fake.respond(OK, JSON,
                                        "{\"role\":\"STUDENT\",\"can_write\":\"" + MARKER + "\"}")),
                                logged("200 unknown role", test -> test.fake.respond(OK, JSON,
                                        "{\"role\":\"" + MARKER + "\"}")),
                                logged("200 other cohort", test -> test.fake.respond(OK, JSON,
                                        "{\"course_cohort_id\":\"" + MARKER + "\",\"role\":\"STUDENT\"}")),
                                logged("timeout", test -> {
                                    test.fake.respond(OK, JSON, "{}");
                                    test.fake.delay(Duration.ofSeconds(2));
                                }),
                                logged("token failure",
                                        test -> TokenStubs.token(doThrow(new ServiceTokenUnavailableException(MARKER)).when(test.provider), AUDIENCE, SCOPE)),
                                logged("unexpected failure",
                                        test -> TokenStubs.token(doThrow(new IllegalStateException(MARKER)).when(test.provider), AUDIENCE, SCOPE))))
                .flatMap(Function.identity());
    }

    private static Arguments logged(String label, Consumer<GatewayCourseCohortClientTest> arrangement) {
        return arguments(label, arrangement);
    }

    private static Arguments logged(String label, String errorName, Integer status, int attempts,
            Consumer<GatewayCourseCohortClientTest> arrangement) {
        return arguments(label, errorName, status, attempts, arrangement);
    }

    @Test
    @DisplayName("Given a 401 then a 200, when resolved, then the 401 is not retried (the shared provider has no "
            + "invalidation) and Cursos is unavailable (US-7343 T06)")
    void resolve_unauthorizedThenOk_isNotRetried() {
        fake.respondInSequence(
                FakeCursosServer.reply(401, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "token-expired\"}"),
                FakeCursosServer.reply(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\","
                        + "\"role\":\"STUDENT\",\"can_read\":true,\"can_write\":false}"));
        GatewayCourseCohortClient client = resolver();
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn("token-1", "token-2");

        Throwable thrown = catchThrowable(() -> client.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requests()).extracting(FakeCursosServer.CapturedRequest::authorization)
                .containsExactly("Bearer token-1");
        assertThat(pauses).as("an unauthorized answer is not retried").isEmpty();
    }

    @Test
    @DisplayName("Given a member, when resolved, then it is a GET with encoded ids and the token interceptor is last")
    void resolve_member_sendsGetWithEncodedQueryAndBearer() {
        fake.respond(OK, JSON, "{\"role\":\"STUDENT\"}");

        CohortMembership result = resolver().findMembership("C 1&x", "U 1&y");

        assertThat(result.access()).contains(CourseMembership.STUDENT);
        assertThat(fake.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo("/api/course/course-cohorts/C%201%26x/membership");
            assertThat(request.query()).isEqualTo("user_id=U%201%26y");
            assertThat(request.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
            assertThat(request.accept()).isEqualTo("application/json, application/problem+json");
        });
    }

    @ParameterizedTest(name = "wire role {0} -> {1}")
    @CsvSource({"STUDENT, STUDENT", "GESTOR, GESTOR", "PROFESSOR, PROFESSOR", "PROFESSOR_READ_ONLY, PROFESSOR_READ_ONLY"})
    @DisplayName("Given a recognized role over the wire, when resolved, then the matching membership is returned")
    void resolve_recognizedRole_returnsMembership(String wireRole, CourseMembership expected) {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"role\":\"" + wireRole + "\",\"can_read\":true}");

        assertThat(resolver().findMembership("C1", "U1").access()).contains(expected);
    }

    @ParameterizedTest(name = "cohort_status {0}")
    @ValueSource(strings = {"DRAFT", "ACTIVE", "ARCHIVED"})
    @DisplayName("Given a member reply, when resolved, then the cohort status, role and flags of the confirmed contract "
            + "are returned (US-7343 T04)")
    void resolve_memberReply_returnsStatusRoleAndFlags(String status) {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"" + status + "\","
                + "\"role\":\"PROFESSOR\",\"can_read\":true,\"can_write\":true}");

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result).isEqualTo(new CohortMembership(CohortStatus.valueOf(status), MembershipRole.PROFESSOR,
                true, true));
        assertThat(logs.list).isEmpty();
    }

    @Test
    @DisplayName("Given the non-member reply of Cursos (role null), when resolved, then the status is kept, there is no "
            + "role or access, and nothing is logged (US-7343 T04)")
    void resolve_nonMemberReply_keepsStatusWithoutRole() {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":null,"
                + "\"can_read\":false,\"can_write\":false}");

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result).isEqualTo(new CohortMembership(CohortStatus.ACTIVE, null, false, false));
        assertThat(result.access()).isEmpty();
        assertThat(result.isCohortActive()).isTrue();
        assertThat(logs.list).isEmpty();
    }

    @ParameterizedTest(name = "cohort_status [{0}]")
    @ValueSource(strings = {"PAUSED", "active", ""})
    @DisplayName("Given an unrecognized cohort status, when resolved, then the status is absent and one WARN carries "
            + "only the course, never the value (US-7343 T04)")
    void resolve_unrecognizedCohortStatus_isAbsentWithOneWarn(String status) {
        resolveUnrecognizedCohortStatus(status);
    }

    @Test
    @DisplayName("Given both an unrecognized cohort status and role, when resolved, then both are absent and exactly two "
            + "WARNs carry only the course (US-7343 T04)")
    void resolve_unrecognizedStatusAndRole_logsTwoWarns() {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"PAUSED\",\"role\":\"ADMIN\"}");

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result.cohortStatus()).isNull();
        assertThat(result.role()).isNull();
        assertThat(result.access()).isEmpty();
        assertThat(logs.list).hasSize(2).allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("C1").doesNotContain("U1", "PAUSED", "ADMIN");
        });
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .anySatisfy(message -> assertThat(message).contains("cohort status"))
                .anySatisfy(message -> assertThat(message).contains("role"));
    }

    @Test
    @DisplayName("Given a member reply without can_read, when resolved, then canRead is false (US-7343 T04)")
    void resolve_replyWithoutCanRead_readsAsFalse() {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\"}");

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result.canRead()).isFalse();
        assertThat(result.canWrite()).isNull();
        assertThat(result.access()).contains(CourseMembership.STUDENT);
    }

    private void resolveUnrecognizedCohortStatus(String status) {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"" + status + "\","
                + "\"role\":\"STUDENT\"}");

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result.cohortStatus()).isNull();
        assertThat(result.isCohortActive()).isFalse();
        assertThat(result.access()).contains(CourseMembership.STUDENT);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("cohort status", "C1").doesNotContain("U1");
            if (!status.isBlank()) {
                assertThat(event.getFormattedMessage()).doesNotContain(status);
            }
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "wire role {0} with can_write=false -> PROFESSOR_READ_ONLY")
    @ValueSource(strings = {"GESTOR", "PROFESSOR"})
    @DisplayName("Given a write role with can_write=false over the wire, when resolved, then it is narrowed to read-only")
    void resolve_writeRoleWithCanWriteFalse_isNarrowedToReadOnly(String wireRole) {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"role\":\"" + wireRole + "\",\"can_write\":false}");

        assertThat(resolver().findMembership("C1", "U1").access()).contains(CourseMembership.PROFESSOR_READ_ONLY);
    }

    @ParameterizedTest(name = "course [{0}], user [{1}]")
    @MethodSource("blankIds")
    @DisplayName("Given a blank course or user id, when resolved, then it grants nothing and Cursos receives no request")
    void resolve_blankCourseOrUserId_returnsEmptyWithoutRequest(String courseId, String userId) {
        fake.respond(OK, JSON, "{\"role\":\"STUDENT\"}");

        assertThat(resolver().findMembership(courseId, userId)).isEqualTo(CohortMembership.none());

        assertThat(fake.requestCount()).isZero();
    }

    @ParameterizedTest(name = "reply {0}")
    @ValueSource(strings = {
            "{\"role\":\"SUPERUSER\",\"note\":\"BODY-MARKER\"}",
            "{\"role\":\"\",\"note\":\"BODY-MARKER\"}",
            "{\"role\":\"  \",\"note\":\"BODY-MARKER\"}"})
    @DisplayName("Given an unrecognized role, when resolved, then it has no access and one WARN carries only the course")
    void resolve_unrecognizedRole_logsExactlyOneWarn(String reply) {
        fake.respond(OK, JSON, reply);

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result.role()).isNull();
        assertThat(result.access()).isEmpty();

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("C1").doesNotContain("U1", MARKER, "SUPERUSER");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "status {0}, reply [{2}]")
    @MethodSource("nonDecidingOutcomes")
    @DisplayName("Given a reply that is not a decision, when resolved, then it is unavailable with a cause and no redirect")
    void resolve_nonDecidingOutcome_throwsUnavailableWithCause(int status, String contentType, String body,
            String location, Class<? extends Throwable> cause, int requests) {
        reply(status, contentType, body, location);
        GatewayCourseCohortClient resolver = resolver();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE)
                .hasCauseInstanceOf(cause);
        assertThat(fake.requestCount()).isEqualTo(requests);
        TokenStubs.token(verify(provider, times(requests)), AUDIENCE, SCOPE);
    }

    @Test
    @DisplayName("Given a peer slower than the read timeout, when resolved, then it is unavailable within the bound")
    void resolve_peerSlowerThanReadTimeout_throwsUnavailableWithResourceAccessCause() {
        fake.respond(OK, JSON, "{\"role\":\"STUDENT\"}");
        fake.delay(Duration.ofSeconds(5));
        GatewayCourseCohortClient resolver = resolver(Duration.ofMillis(200));
        long start = System.nanoTime();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        assertThat(fake.requestCount()).isEqualTo(2);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2500));
    }

    @Test
    @DisplayName("Given a peer that never accepts the connection, when resolved, then the configured connect timeout "
            + "cuts it (US-7343 T02)")
    void resolve_unreachablePeer_isCutByTheConfiguredConnectTimeout() {
        assumeConnectAttemptsHang();
        CourseClientProperties properties = new CourseClientProperties();
        properties.setConnectTimeoutMs(300);
        properties.setReadTimeoutMs(60_000);
        RestClient unreachable = RestClient.builder().baseUrl(BLACKHOLE_URL).build();
        GatewayCourseCohortClient resolver = new GatewayCourseCohortClient(unreachable, tokenInterceptor(), properties,
                new CohortRosterCache(properties, java.time.Clock.systemUTC()));
        long start = System.nanoTime();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        // Without the connect timeout the OS default (about 21 s on Windows, longer on Linux) would apply; the read
        // timeout cannot fire because no connection is ever opened.
        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("Given a configured base path, when resolved, then the membership route hangs from it (US-7343 T02)")
    void resolve_configuredBasePath_callsMembershipUnderThatPrefix() {
        fake.respond(OK, JSON, "{\"role\":\"STUDENT\"}");
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBasePath("/gw/course");

        new GatewayCourseCohortClient(gatewayClient(), tokenInterceptor(), properties,
                new CohortRosterCache(properties, java.time.Clock.systemUTC())).findMembership("C1", "U1");

        assertThat(fake.requests()).singleElement()
                .satisfies(request -> assertThat(request.path()).isEqualTo("/gw/course/course-cohorts/C1/membership"));
    }

    @Test
    @DisplayName("Given the default properties and a very slow peer, when resolved with the real clock, then the default "
            + "read timeout cuts it, nothing is retried and one WARN says attempts=1")
    void resolve_defaultPropertiesSlowPeer_throwsUnavailableBeforeFourSeconds() {
        fake.respond(OK, JSON, "{\"role\":\"STUDENT\"}");
        fake.delay(Duration.ofSeconds(4));
        GatewayCourseCohortClient resolver = new GatewayCourseCohortClient(gatewayClient(), tokenInterceptor(),
                new CourseClientProperties(), new CohortRosterCache(new CourseClientProperties(),
                        java.time.Clock.systemUTC()));
        long start = System.nanoTime();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(3900));
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("attempts=1");
        });
    }

    @Test
    @DisplayName("Given a 200 JSON body that does not parse, when resolved, then the cause is a parse failure")
    void resolve_unparseableJson200_causeIsAParseFailure() {
        fake.respond(OK, JSON, "{not json");
        GatewayCourseCohortClient resolver = resolver();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(RestClientException.class)
                .hasRootCauseInstanceOf(JacksonException.class);
        assertThat(thrown.getCause()).isNotInstanceOf(ResourceAccessException.class)
                .isNotInstanceOf(UnknownContentTypeException.class);
        assertThat(causeChain(thrown)).as("a parse failure is not an I/O failure (US-8067 T02, JD3)")
                .noneMatch(IOException.class::isInstance);
    }

    @Test
    @DisplayName("Given a 200 whose body stalls mid-stream, when resolved, then the cause is a client exception with an "
            + "IOException in its chain, unlike a parse failure (US-8067 T02, JD3)")
    void resolve_stalled200Body_causeChainHoldsAnIoException() {
        fake.respond(FakeCursosServer.reply(OK, JSON, "{\"role\":\"STUD").truncatedBy(20));
        GatewayCourseCohortClient resolver = resolver(Duration.ofMillis(200));

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(RestClientException.class);
        assertThat(thrown.getCause()).isNotInstanceOf(ResourceAccessException.class);
        assertThat(causeChain(thrown)).anyMatch(IOException.class::isInstance);
    }

    @ParameterizedTest(name = "provider throws {0}")
    @MethodSource("tokenProviderFailures")
    @DisplayName("Given the token provider fails, when resolved, then that failure is the cause and nothing else escapes")
    void resolve_tokenProviderThrows_wrapsThatCause(RuntimeException failure) {
        GatewayCourseCohortClient resolver = resolver();
        TokenStubs.token(doThrow(failure).when(provider), AUDIENCE, SCOPE);

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class).hasCause(failure);
        assertThat(fake.requestCount()).isZero();
        TokenStubs.token(verify(provider), AUDIENCE, SCOPE);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("loggedFailures")
    @DisplayName("Given a failure, when resolved, then one WARN names the cause class, the status if any and the ids")
    void resolve_failure_logsOneWarnWithClassNameStatusAndIds(String label, String errorName, Integer status,
            int attempts, Consumer<GatewayCourseCohortClientTest> arrangement) {
        GatewayCourseCohortClient resolver = resolver(SHORT_TIMEOUT);
        arrangement.accept(this);

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains(errorName, "C1", "attempts=" + attempts)
                    .doesNotContain("U1", "CourseServiceUnavailableException", MARKER, STUB_TOKEN,
                            thrown.getCause().getMessage());
            if (status == null) {
                assertThat(event.getFormattedMessage()).doesNotContain("status=");
            } else {
                assertThat(event.getFormattedMessage()).contains("status=" + status);
            }
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "{0} [{2}]")
    @MethodSource("cohortUnavailableReplies")
    @DisplayName("Given a 404 of Cursos (not a Gateway type), when resolved, then the cohort is not available: it "
            + "grants nothing and one INFO says so (US-7343 T05)")
    void resolve_cursos404_isCohortNotAvailableWithInfo(int status, String contentType, String body) {
        fake.respond(status, contentType, body);

        CohortMembership result = resolver().findMembership("C1", "U1");

        assertThat(result).isEqualTo(CohortMembership.none());
        assertThat(result.isCohortActive()).isFalse();
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("cohort not available", "status=" + status, "C1")
                    .doesNotContain("U1", MARKER);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "{0} [{2}]")
    @MethodSource("missingScopeReplies")
    @DisplayName("Given a 403 of Cursos (not a Gateway type), when resolved, then it is unavailable with no retry and "
            + "one WARN that names the missing scope, never a membership (US-7343 T05)")
    void resolve_cursos403_isUnavailableBecauseTheScopeIsMissing(int status, String contentType, String body) {
        fake.respond(status, contentType, body);
        GatewayCourseCohortClient resolver = resolver();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE)
                .hasCauseInstanceOf(HttpStatusCodeException.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("status=403", "course.enrollment.read", "C1")
                    .doesNotContain("U1", MARKER, STUB_TOKEN);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("gatewayCatalogReplies")
    @DisplayName("Given a Gateway catalog type on a 403 or 404, when resolved, then it is unavailable with one WARN")
    void resolve_gatewayCatalogType_throwsUnavailableWithWarn(int status, String type) {
        fake.respond(status, PROBLEM_JSON,
                "{\"type\":\"" + type + "\",\"title\":\"" + MARKER + "\",\"detail\":\"" + MARKER + "\"}");
        GatewayCourseCohortClient resolver = resolver();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE)
                .hasCauseInstanceOf(HttpStatusCodeException.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("Gateway rejected", "status=" + status, type, "C1")
                    .doesNotContain("U1", MARKER, STUB_TOKEN, thrown.getCause().getMessage());
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "reply cohort [{0}]")
    @ValueSource(strings = {"C2-BODY-MARKER", "c1", " C1 ", "", "   "})
    @DisplayName("Given a reply for another or a blank cohort, when resolved, then it is unavailable with one WARN")
    void resolve_cohortMismatchOrBlank_throwsUnavailableWithWarn(String cohort) {
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"" + cohort + "\",\"role\":\"STUDENT\"}");
        GatewayCourseCohortClient resolver = resolver();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("different cohort", "C1").doesNotContain("U1", MARKER);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest(name = "reply {0}")
    @ValueSource(strings = {
            "{\"course_cohort_id\":\"C1\",\"role\":\"STUDENT\"}",
            "{\"role\":\"STUDENT\"}",
            "{\"course_cohort_id\":null,\"role\":\"STUDENT\"}"})
    @DisplayName("Given a reply for the same or no cohort, when resolved, then the member is returned and nothing is logged")
    void resolve_cohortMatchingOrAbsent_returnsMembership(String reply) {
        fake.respond(OK, JSON, reply);

        assertThat(resolver().findMembership("C1", "U1").access()).contains(CourseMembership.STUDENT);

        assertThat(logs.list).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyFailureRow")
    @DisplayName("Given any failure with a marker planted in the reply, when resolved with DEBUG logging, then no log "
            + "line carries the marker, the token or a cause message, and no event carries a throwable")
    void resolve_everyFailureRow_neverLogsBodyTokenOrCauseMessage(String label,
            Consumer<GatewayCourseCohortClientTest> arrangement) {
        GatewayCourseCohortClient resolver = resolver(SHORT_TIMEOUT);
        arrangement.accept(this);

        Throwable thrown = resolveWithDebugLogging(resolver);

        assertThat(logs.list).extracting(ILoggingEvent::getLoggerName)
                .contains(GatewayCourseCohortClient.class.getName());
        assertThat(logs.list).allSatisfy(event -> {
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).doesNotContain(forbiddenTexts(thrown));
        });
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN
                && GatewayCourseCohortClient.class.getName().equals(event.getLoggerName())).hasSizeLessThanOrEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("retryMatrix")
    @DisplayName("Given a first and a later reply, when resolved, then the outcome, the identical requests, the waits "
            + "and the single WARN follow the retry rules (US-8067 T01)")
    void resolve_retryMatrix_followsTheRetryRules(String label, int maxAttempts, Reply first, Reply later, int requests,
            int waits, CohortMembership expected, String warn) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setRetryMaxAttempts(maxAttempts);
        if (first == null) {
            connectionsToDrop.set(1);
        } else {
            fake.respondInSequence(first);
        }
        fake.respond(later);
        GatewayCourseCohortClient resolver = resolver(properties);

        if (expected == null) {
            Class<? extends Throwable> cause = warn != null && warn.contains("error=IllegalStateException")
                    ? IllegalStateException.class : RestClientException.class;
            assertThat(catchThrowable(() -> resolver.findMembership("C1", "U1")))
                    .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                    .hasCauseInstanceOf(cause);
        } else {
            assertThat(resolver.findMembership("C1", "U1")).isEqualTo(expected);
        }
        assertThat(fake.requestCount()).isEqualTo(requests);
        assertThat(fake.requests()).allSatisfy(request -> assertThat(request).isEqualTo(new CapturedRequest("GET",
                "/api/course/course-cohorts/C1/membership", "user_id=U1", "Bearer " + STUB_TOKEN,
                "application/json, application/problem+json")));
        assertThat(pauses).hasSize(waits).allSatisfy(wait -> assertThat(wait)
                .isGreaterThanOrEqualTo(Duration.ofMillis(100)).isLessThan(Duration.ofMillis(200)));
        List<ILoggingEvent> warns = logs.list.stream().filter(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
                .toList();
        if (warn == null) {
            assertThat(warns).isEmpty();
        } else {
            assertThat(warns).singleElement()
                    .satisfies(event -> assertThat(event.getFormattedMessage()).contains(warn));
        }
    }

    @Test
    @DisplayName("Given a read timeout shorter than the first delayed reply, when resolved, then the retry fits the "
            + "deadline and the member is returned")
    void resolve_shortReadTimeout_retriesAndReturnsTheMember() {
        fake.respondInSequence(MEMBER.after(Duration.ofSeconds(1)));
        fake.respond(MEMBER);

        assertThat(resolver(Duration.ofMillis(200)).findMembership("C1", "U1")).isEqualTo(STUDENT_ONLY);

        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Given a deadline that cannot hold another attempt, when resolved, then it ends after one request")
    void resolve_deadlineTooShortForAnotherAttempt_endsAfterOneRequest() {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setReadTimeoutMs(250);
        properties.setRetryDeadlineMs(300);
        properties.setRetryBackoffMs(100);
        fake.respond(MEMBER.after(Duration.ofSeconds(1)));
        GatewayCourseCohortClient resolver = resolver(properties);

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(pauses).isEmpty();
    }

    @Test
    @DisplayName("Given a token fetch of 2.9 s, when a 502 follows, then the time already spent closes the gate")
    void resolve_slowTokenFetch_countsAsElapsedTime() {
        fake.respondInSequence(status(502));
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver();
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenAnswer(call -> {
            clock.addAndGet(Duration.ofMillis(2900).toNanos());
            return STUB_TOKEN;
        });

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(pauses).isEmpty();
    }

    @Test
    @DisplayName("Given a 502 and then a silent peer, when resolved with the defaults, then it stops after two "
            + "requests inside 4 s")
    void resolve_failureThenSilentPeer_endsAfterTwoRequestsInsideFourSeconds() {
        fake.delay(Duration.ofSeconds(4));
        fake.respondInSequence(status(502).after(Duration.ZERO));
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver();
        long start = System.nanoTime();

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(ResourceAccessException.class);
        assertThat(fake.requestCount()).isEqualTo(2);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
    }

    @Test
    @DisplayName("Given no backoff, when a 503 is followed by a 200, then the member is returned without any wait")
    void resolve_zeroBackoff_retriesWithoutWaiting() {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setRetryBackoffMs(0);
        fake.respondInSequence(status(503));
        fake.respond(MEMBER);

        assertThat(resolver(properties).findMembership("C1", "U1")).isEqualTo(STUDENT_ONLY);

        assertThat(fake.requestCount()).isEqualTo(2);
        assertThat(pauses).isEmpty();
    }

    @Test
    @DisplayName("Given an interrupt while waiting, when resolved, then it stops with the failed attempt's cause and "
            + "the thread stays interrupted")
    void resolve_interruptedWhileWaiting_stopsAndKeepsTheInterruptFlag() {
        fake.respondInSequence(status(503));
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver(new CourseClientProperties(), wait -> {
            throw new InterruptedException();
        });

        Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));
        boolean interrupted = Thread.interrupted(); // also clears the flag, so it cannot leak into other tests

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(HttpServerErrorException.ServiceUnavailable.class);
        assertThat(fake.requestCount()).isEqualTo(1);
        assertThat(interrupted).isTrue();
        assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
                .contains("attempts=1"));
    }

    @Test
    @DisplayName("listStudentEnrollments sends GET with encoded student_id and bearer token")
    void listStudentEnrollments_success_sendsGetWithEncodedQueryAndBearer() {
        fake.respond(OK, JSON, "[{\"enrollment_id\":\"en-1\",\"cohort_id\":\"c-1\",\"course_base_name\":\"Math\","
                + "\"cohort_status\":\"ACTIVE\",\"enrollment_status\":\"VALIDATED\"}]");

        List<StudentCohortEnrollmentResponseDto> result = resolver().listStudentEnrollments("S 1&x");

        assertThat(result).singleElement().extracting(StudentCohortEnrollmentResponseDto::enrollmentId)
                .isEqualTo("en-1");
        assertThat(fake.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo("/api/course/enrollments");
            assertThat(request.query()).isEqualTo("student_id=S%201%26x");
            assertThat(request.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
            assertThat(request.accept()).isEqualTo("application/json, application/problem+json");
        });
    }

    @Test
    @DisplayName("listStudentEnrollments with an empty listing returns an empty list")
    void listStudentEnrollments_emptyResult_returnsEmptyList() {
        fake.respond(OK, JSON, "[]");

        assertThat(resolver().listStudentEnrollments("S1")).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("listStudentEnrollments with a blank studentId returns an empty list without calling Cursos")
    void listStudentEnrollments_blankStudentId_noRequest(String blankId) {
        assertThat(resolver().listStudentEnrollments(blankId)).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 404, 500})
    @DisplayName("listStudentEnrollments on an error status of Cursos throws CourseServiceUnavailableException, "
            + "never an empty list")
    void listStudentEnrollments_errorStatus_throwsUnavailable(int status) {
        fake.respond(status, JSON, "{\"status\":" + status + ",\"message\":\"" + MARKER + "\"}");

        Throwable thrown = catchThrowable(() -> resolver().listStudentEnrollments("S1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).as("a listing is never retried").isEqualTo(1);
    }

    @Test
    @DisplayName("listStudentEnrollments with a Gateway catalog rejection throws CourseServiceUnavailableException")
    void listStudentEnrollments_gatewayCatalogRejection_throwsUnavailable() {
        fake.respond(403, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "access-denied\"}");

        Throwable thrown = catchThrowable(() -> resolver().listStudentEnrollments("S1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("listProfessorCohorts sends GET with encoded professor_id, status=ACTIVE, page and size")
    void listProfessorCohorts_success_sendsGetWithEncodedQueryAndBearer() {
        fake.respond(OK, JSON, "{\"content\":[{\"id\":\"c-1\",\"course_base_name\":\"CS\",\"status\":\"ACTIVE\","
                + "\"professor_role\":\"PROFESSOR\"}],\"page\":0,\"size\":50,\"total_elements\":1,\"total_pages\":1}");

        List<CourseCohortItemResponseDto> result = resolver().listProfessorCohorts("P 1&x");

        assertThat(result).singleElement().extracting(CourseCohortItemResponseDto::id).isEqualTo("c-1");
        assertThat(fake.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo("/api/course/course-cohorts");
            assertThat(request.query()).isEqualTo("professor_id=P%201%26x&status=ACTIVE&page=0&size="
                    + GatewayCourseListings.PROFESSOR_COHORTS_PAGE_SIZE);
            assertThat(request.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
            assertThat(request.accept()).isEqualTo("application/json, application/problem+json");
        });
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    @DisplayName("listProfessorCohorts with a blank professorId returns an empty list without calling Cursos")
    void listProfessorCohorts_blankProfessorId_noRequest(String blankId) {
        assertThat(resolver().listProfessorCohorts(blankId)).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 404, 500})
    @DisplayName("listProfessorCohorts on an error status of Cursos throws CourseServiceUnavailableException, "
            + "never an empty list")
    void listProfessorCohorts_errorStatus_throwsUnavailable(int status) {
        fake.respond(status, JSON, "{\"status\":" + status + ",\"message\":\"" + MARKER + "\"}");

        Throwable thrown = catchThrowable(() -> resolver().listProfessorCohorts("P1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).as("a listing is never retried").isEqualTo(1);
    }

    @Test
    @DisplayName("listProfessorCohorts fails as a whole when a later page fails: no partial list")
    void listProfessorCohorts_laterPageFails_throwsUnavailable() {
        fake.respondWith(request -> request.query().contains("page=0")
                ? "{\"content\":[{\"id\":\"c-1\",\"status\":\"ACTIVE\",\"professor_role\":\"PROFESSOR\"}],"
                        + "\"page\":0,\"size\":50,\"total_elements\":51,\"total_pages\":2}"
                : "not json");

        Throwable thrown = catchThrowable(() -> resolver().listProfessorCohorts("P1"));

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("A failed listing logs neither the user id, the body nor a throwable")
    void listing_failure_neverLogsUserIdOrBody() {
        fake.respond(403, JSON, "{\"message\":\"" + MARKER + "\"}");

        catchThrowable(() -> resolver().listStudentEnrollments("student-secret-id"));
        catchThrowable(() -> resolver().listProfessorCohorts("professor-secret-id"));

        assertThat(logs.list).hasSize(2).allSatisfy(event -> {
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage())
                    .doesNotContain("student-secret-id", "professor-secret-id", MARKER, STUB_TOKEN);
        });
    }

    /**
     * The two bounded WARNs of US-8067 T02, each with the reply that raises it and the start of its text.
     */
    static Stream<Arguments> deterministicRefusals() {
        return Stream.of(
                arguments("Gateway rejection", GATEWAY_REJECTION, "Gateway rejected the Cursos membership call"),
                arguments("Cursos scope refusal", status(403), "Cursos refused the membership call"));
    }

    /**
     * WARNs that stay unbounded: (label, reply, start of the text). Each lookup writes its own, every time.
     */
    static Stream<Arguments> unboundedWarnReplies() {
        return Stream.of(
                arguments("unrecognized role", FakeCursosServer.reply(OK, JSON, "{\"role\":\"SUPERUSER\"}"),
                        "Cursos membership reply without a recognized role"),
                arguments("reply for another cohort",
                        FakeCursosServer.reply(OK, JSON, "{\"course_cohort_id\":\"C2\",\"role\":\"STUDENT\"}"),
                        "Cursos membership reply for a different cohort"),
                arguments("failed lookup", status(500).withHeader("Retry-After", "1"),
                        "Cursos membership call failed"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("deterministicRefusals")
    @DisplayName("Given a deterministic refusal on every request, when lookups are resolved at 0, 1 min, 4 min 59 s, "
            + "5 min, 6 min and 10 min, then the lines are WARN, DEBUG, DEBUG, WARN suppressed=2, DEBUG and WARN "
            + "suppressed=1, each lookup with one request. Also covers CM 'A repeated deterministic refusal is "
            + "bounded, not changed' (US-8067 T02)")
    void resolve_deterministicRefusal_writesOneWarnPerInterval(String label, Reply refusal, String text) {
        resolverLogger.setLevel(Level.DEBUG);
        fake.respond(refusal);
        GatewayCourseCohortClient resolver = resolver();

        List<ILoggingEvent> written = resolveAt(resolver, List.of(Duration.ZERO, Duration.ofMinutes(1),
                Duration.ofMinutes(5).minusSeconds(1), Duration.ofMinutes(5), Duration.ofMinutes(6),
                Duration.ofMinutes(10)));

        String line = written.get(0).getFormattedMessage();
        assertThat(line).startsWith(text).contains("status=403", "C1").doesNotContain("suppressed", "U1");
        assertThat(written).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN, Level.DEBUG, Level.DEBUG,
                Level.WARN, Level.DEBUG, Level.WARN);
        assertThat(written).extracting(ILoggingEvent::getFormattedMessage).containsExactly(line, line, line,
                line + ", suppressed=2", line, line + ", suppressed=1");
    }

    @Test
    @DisplayName("Given refusals of both kinds for different cohorts, statuses and types within one minute, when "
            + "resolved, then each kind has one window: WARN, DEBUG for the Gateway and WARN, DEBUG for Cursos")
    void resolve_deterministicRefusals_shareOneWindowPerKindNotPerCohortStatusOrType() {
        resolverLogger.setLevel(Level.DEBUG);
        fake.respondInSequence(GATEWAY_REJECTION,
                FakeCursosServer.reply(404, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "invalid-audience\"}"),
                status(403), status(403));
        GatewayCourseCohortClient resolver = resolver();

        for (String cohort : List.of("C1", "C2", "C3", "C4")) {
            clock.addAndGet(Duration.ofSeconds(10).toNanos());
            assertThat(catchThrowable(() -> resolver.findMembership(cohort, "U1")))
                    .isExactlyInstanceOf(CourseServiceUnavailableException.class);
        }

        assertThat(fake.requestCount()).isEqualTo(4);
        assertThat(logs.list).extracting(ILoggingEvent::getLevel)
                .containsExactly(Level.WARN, Level.DEBUG, Level.WARN, Level.DEBUG);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).satisfiesExactly(
                message -> assertThat(message).contains("Gateway rejected", "status=403", "pending-account", "C1"),
                message -> assertThat(message).contains("Gateway rejected", "status=404", "invalid-audience", "C2"),
                message -> assertThat(message).contains("Cursos refused", "status=403", "C3"),
                message -> assertThat(message).contains("Cursos refused", "status=403", "C4"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unboundedWarnReplies")
    @DisplayName("Given a WARN that is not one of the two bounded kinds, when three lookups are resolved within one "
            + "minute, then each writes its own WARN with no suppressed field (US-8067 T02)")
    void resolve_otherWarns_areNotBounded(String label, Reply reply, String text) {
        resolverLogger.setLevel(Level.DEBUG);
        fake.respond(reply);
        GatewayCourseCohortClient resolver = resolver();

        for (int lookup = 0; lookup < 3; lookup++) {
            clock.addAndGet(Duration.ofSeconds(10).toNanos());
            catchThrowable(() -> resolver.findMembership("C1", "U1"));
        }

        assertThat(logs.list).hasSize(3).allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).startsWith(text).contains("C1").doesNotContain("suppressed");
        });
    }

    @Test
    @DisplayName("Given two Gateway rejections and two Cursos refusals inside one window with a marker in the bodies, "
            + "when resolved with DEBUG logging, then no WARN or DEBUG line holds the user id, the marker, the token "
            + "or a cause message, and none carries a throwable")
    void resolve_suppressedLines_keepTheSecrecyRules() {
        resolverLogger.setLevel(Level.DEBUG);
        Reply gateway = FakeCursosServer.reply(403, PROBLEM_JSON, "{\"type\":\"" + ERRORS + "invalid-audience\","
                + "\"title\":\"" + MARKER + "\",\"detail\":\"" + MARKER + "\"}");
        Reply scope = FakeCursosServer.reply(403, PROBLEM_JSON, HOSTILE_BODY);
        fake.respondInSequence(gateway, gateway, scope, scope);
        GatewayCourseCohortClient resolver = resolver();

        List<Throwable> failures = IntStream.range(0, 4)
                .mapToObj(lookup -> catchThrowable(() -> resolver.findMembership("C1", SECRET_USER))).toList();

        assertThat(failures).hasSize(4).allSatisfy(failure -> assertThat(failure)
                .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(HttpStatusCodeException.class));
        assertThat(logs.list).extracting(ILoggingEvent::getLevel)
                .containsExactly(Level.WARN, Level.DEBUG, Level.WARN, Level.DEBUG);
        assertThat(logs.list).allSatisfy(event -> {
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).doesNotContain(SECRET_USER, MARKER, STUB_TOKEN);
            failures.forEach(failure -> assertThat(event.getFormattedMessage())
                    .doesNotContain(failure.getCause().getMessage()));
        });
    }

    @Test
    @DisplayName("Given 50 threads that resolve a Cursos refusal inside one window, when all complete, then one WARN "
            + "without suppressed and 49 DEBUG lines were written, and the next WARN after the interval says "
            + "suppressed=49")
    void resolve_concurrentRefusals_areCountedOnce() throws Exception {
        resolverLogger.setLevel(Level.DEBUG);
        fake.respond(status(403));
        GatewayCourseCohortClient resolver = resolver();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_LOOKUPS);
        try {
            List<Future<Throwable>> lookups = new ArrayList<>();
            for (int thread = 0; thread < CONCURRENT_LOOKUPS; thread++) {
                lookups.add(pool.submit(() -> {
                    start.await();
                    return catchThrowable(() -> resolver.findMembership("C1", "U1"));
                }));
            }
            start.countDown();
            for (Future<Throwable> lookup : lookups) {
                assertThat(lookup.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                        .hasCauseInstanceOf(HttpStatusCodeException.class);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(fake.requestCount()).isEqualTo(CONCURRENT_LOOKUPS);
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN).singleElement()
                .satisfies(event -> assertThat(event.getFormattedMessage()).doesNotContain("suppressed"));
        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.DEBUG).hasSize(CONCURRENT_LOOKUPS - 1);
        int written = logs.list.size();

        clock.addAndGet(WARN_INTERVAL.toNanos());
        catchThrowable(() -> resolver.findMembership("C1", "U1"));

        assertThat(logs.list.subList(written, logs.list.size())).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).endsWith("suppressed=" + (CONCURRENT_LOOKUPS - 1));
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("deterministicRefusals")
    @DisplayName("Given the breaker flag is false, when the same refusal is resolved three times within one minute, "
            + "then every lookup writes its own WARN with no suppressed field and no DEBUG replaces a WARN")
    void resolve_breakerDisabled_writesEveryDeterministicWarn(String label, Reply refusal, String text) {
        resolverLogger.setLevel(Level.DEBUG);
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBreakerEnabled(false);
        fake.respond(refusal);
        GatewayCourseCohortClient resolver = resolver(properties);

        List<ILoggingEvent> written = resolveAt(resolver,
                List.of(Duration.ZERO, Duration.ofSeconds(20), Duration.ofSeconds(40)));

        assertThat(written).extracting(ILoggingEvent::getLevel).containsOnly(Level.WARN).hasSize(3);
        assertThat(written).extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(message -> assertThat(message).startsWith(text).doesNotContain("suppressed"));
    }

    /**
     * Outcomes that count as a failure of Cursos (US-8067 T02): (label, arrangement of the fake and the provider, read
     * timeout in ms). The body cut and the silent peer ("does not answer within the read timeout") wait for the read
     * timeout, so their rows use 50 ms (JD4). They are the accepted exception to "scenarios never wait in real time":
     * the frozen deadline gate still admits a retry, so a silent-peer lookup costs two timeouts and its 20 lookups take
     * 2-3 s of wall time. The fake serves each request on its own thread, so delayed replies never queue up.
     */
    static Stream<Arguments> failureOutcomes() {
        Reply bodyCut = FakeCursosServer.reply(OK, JSON, "{\"role\":\"STUD").truncatedBy(20);
        int readTimeout = CourseClientProperties.DEFAULT_READ_TIMEOUT_MS;
        return Stream.of(
                        IntStream.of(500, 502, 503, 504).boxed().flatMap(code -> Stream.of(
                                failing("status " + code, status(code), readTimeout),
                                failing("status " + code + " with Retry-After", status(code).withHeader("Retry-After", "1"),
                                        readTimeout))),
                        Stream.of(
                                failing("gateway service-unavailable", GATEWAY_UNAVAILABLE, readTimeout),
                                arguments("connection error", (Consumer<GatewayCourseCohortClientTest>)
                                        test -> test.connectionsToDrop.set(Integer.MAX_VALUE), readTimeout),
                                arguments("token provider unavailable", (Consumer<GatewayCourseCohortClientTest>)
                                        test -> TokenStubs.token(doThrow(new ServiceTokenUnavailableException(MARKER)).when(test.provider), AUDIENCE, SCOPE), readTimeout),
                                failing("body cut mid-stream", bodyCut, SHORT_READ_TIMEOUT_MS),
                                failing("does not answer within the read timeout", MEMBER.after(SILENT_PEER_DELAY),
                                        SHORT_READ_TIMEOUT_MS)))
                .flatMap(Function.identity());
    }

    private static Arguments failing(String label, Reply reply, int readTimeoutMs) {
        return arguments(label, (Consumer<GatewayCourseCohortClientTest>) test -> test.fake.respond(reply), readTimeoutMs);
    }

    private static Arguments replying(String label, Reply reply) {
        return logged(label, test -> test.fake.respond(reply));
    }

    /**
     * Outcomes that say nothing about the health of Cursos: the non-5xx rows of {@link #nonDecidingOutcomes()}, every
     * Gateway catalog type, the {@code 200} variants, the Cursos {@code 404} and {@code 403}, and an unexpected error.
     */
    static Stream<Arguments> healthyOutcomes() {
        return Stream.of(
                        nonDecidingOutcomes().filter(row -> (int) row.get()[0] < 500).map(row -> replying(
                                "reply " + row.get()[0] + " [" + row.get()[2] + "]", new Reply((int) row.get()[0],
                                        (String) row.get()[1], (String) row.get()[2], (String) row.get()[3]))),
                        gatewayCatalogReplies().map(row -> replying("gateway " + row.get()[0] + " " + row.get()[1],
                                FakeCursosServer.reply((int) row.get()[0], PROBLEM_JSON,
                                        "{\"type\":\"" + row.get()[1] + "\"}"))),
                        Stream.of(
                                replying("200 STUDENT", MEMBER),
                                replying("200 SUPERUSER", FakeCursosServer.reply(OK, JSON, "{\"role\":\"SUPERUSER\"}")),
                                replying("200 without a role", status(OK)),
                                replying("404 of Cursos", status(404)),
                                replying("403 of Cursos", status(403)),
                                replying("200 for another cohort", FakeCursosServer.reply(OK, JSON,
                                        "{\"course_cohort_id\":\"other\",\"role\":\"STUDENT\"}")),
                                logged("unexpected error of the token provider",
                                        test -> TokenStubs.token(doThrow(new IllegalStateException(MARKER)).when(test.provider), AUDIENCE, SCOPE))))
                .flatMap(Function.identity());
    }

    /** Lookups that make two attempts: (label, reply of the second attempt, lookups, lookups that end unavailable). */
    static Stream<Arguments> retriedLookups() {
        return Stream.of(
                arguments("10 lookups of 503 and 503", status(503), 10, 10),
                arguments("20 lookups of 503 and 200", MEMBER, WINDOW, 0));
    }

    /** Failures of a trial: (label, reply or {@code null} for a connection error before any reply). */
    static Stream<Arguments> trialFailures() {
        return Stream.of(
                IntStream.of(500, 502, 503, 504).mapToObj(code -> arguments("status " + code, status(code))),
                Stream.of(arguments("gateway service-unavailable", GATEWAY_UNAVAILABLE),
                        arguments("connection error", null)))
                .flatMap(Function.identity());
    }

    /** One transition each, default properties: (label, start HALF_OPEN, reply, lookups before the change, level, line). */
    static Stream<Arguments> breakerTransitions() {
        return Stream.of(
                arguments("CLOSED to OPEN", false, FAILS_FAST, WINDOW - 1, Level.WARN, OPENED_FROM_CLOSED),
                arguments("OPEN to HALF_OPEN", true, MEMBER, 0, Level.INFO, HALF_OPENED),
                arguments("HALF_OPEN to CLOSED", true, MEMBER, TRIALS - 1, Level.INFO, CLOSED_FROM_HALF_OPEN),
                arguments("HALF_OPEN to OPEN", true, FAILS_FAST, TRIALS - 1, Level.WARN, OPENED_FROM_HALF_OPEN));
    }

    @ParameterizedTest(name = "{0} -> next lookup admitted: {1}")
    @CsvSource(delimiter = '|', value = {"20F|false", "10F 10S|false", "10S 10F|false", "9F 11S|true", "19F|true",
            "9F 11S 9F 1F|false"})
    @DisplayName("Given recorded outcomes (F failing, S succeeding), when one more lookup is resolved, then it is "
            + "rejected at 50% failures (CR Opening threshold, Only the most recent outcomes count, "
            + "The breaker is shared by cohorts and users)")
    void resolve_recordedOutcomes_openTheBreakerAtTheThreshold(String recorded, boolean next) {
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver();

        int played = play(resolver, recorded);

        assertThat(admitted(resolver, played)).isEqualTo(next);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("retriedLookups")
    @DisplayName("Given lookups of two attempts each, when the next is resolved, then it is admitted "
            + "(CR One outcome per lookup, A lookup that recovered)")
    void resolve_retriedLookups_recordOneOutcomeEach(String label, Reply later, int lookups, int unavailable) {
        fake.respondInSequence(IntStream.range(0, 2 * lookups).mapToObj(n -> n % 2 == 0 ? status(503) : later)
                .toArray(Reply[]::new));
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver();

        List<Object> outcomes = IntStream.range(0, lookups).mapToObj(n -> outcome(resolver, n)).toList();

        assertThat(outcomes).filteredOn(Throwable.class::isInstance).hasSize(unavailable);
        assertThat(outcomes).filteredOn(CohortMembership.class::isInstance).hasSize(lookups - unavailable)
                .allMatch(STUDENT_ONLY::equals);
        assertThat(fake.requestCount()).isEqualTo(2 * lookups);
        assertThat(admitted(resolver, lookups)).isTrue();
    }

    @Test
    @DisplayName("Given 19 failing lookups, when the 20th fails, then it writes its own WARN and one breaker WARN "
            + "(CR The lookup that opens the breaker)")
    void resolve_openingLookup_writesItsOwnWarnAndOneBreakerLine() {
        fake.respond(FAILS_FAST);
        GatewayCourseCohortClient resolver = resolver();
        IntStream.range(0, WINDOW - 1).forEach(n -> lookup(resolver, n));
        logs.list.clear();

        Throwable thrown = lookup(resolver, WINDOW);

        assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).isEqualTo(WINDOW);
        assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN, Level.WARN);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).satisfiesExactly(
                message -> assertThat(message).contains("Cursos membership call failed", "attempts=1"),
                message -> assertThat(message).contains("circuit breaker opened", "failureRate=100.0"));
    }

    @Test
    @DisplayName("A trial answered with a 404 is 'not a member' and counts as a success (CR Recording keeps the outcome mapping)")
    void resolve_trialWith404_returnsNoneAndCountsAsSuccess() {
        GatewayCourseCohortClient resolver = halfOpen(breakerOf(2, 1));
        fake.respond(status(404));

        assertThat(resolver.findMembership("C1", "U1")).isEqualTo(CohortMembership.none());

        assertThat(admitted(resolver, 1)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failureOutcomes")
    @DisplayName("Given a failure outcome, when 20 lookups are resolved, then the 21st is rejected "
            + "(CR Failure outcomes open the breaker)")
    void resolve_failureOutcome_opensTheBreaker(String label, Consumer<GatewayCourseCohortClientTest> arrangement,
            int readTimeoutMs) {
        GatewayCourseCohortClient resolver = resolver(Duration.ofMillis(readTimeoutMs));
        arrangement.accept(this);

        IntStream.range(0, WINDOW).forEach(n -> assertThat(lookup(resolver, n)).isNotNull());

        assertThat(admitted(resolver, WINDOW)).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("healthyOutcomes")
    @DisplayName("Given a healthy outcome, when 20 lookups are resolved, then the 21st is admitted "
            + "(CR Other outcomes never open the breaker)")
    void resolve_healthyOutcome_neverOpensTheBreaker(String label, Consumer<GatewayCourseCohortClientTest> arrangement) {
        GatewayCourseCohortClient resolver = resolver();
        arrangement.accept(this);

        IntStream.range(0, WINDOW).forEach(n -> lookup(resolver, n));

        assertThat(admitted(resolver, WINDOW)).isTrue();
    }

    @Test
    @DisplayName("Given an OPEN breaker, when 100 lookups are resolved, then each is unavailable and silent at any level, "
            + "with no request (CR Rejected lookup, A burst of rejections is silent; CM rejected lookups are unavailable and silent)")
    void resolve_openBreaker_rejectsEveryLookupUnavailableAndSilent() {
        GatewayCourseCohortClient resolver = openBreaker(breakerOf(2, 2));
        int requests = fake.requestCount();
        resolverLogger.setLevel(Level.DEBUG);
        logs.list.clear();
        clearInvocations(provider);

        List<Throwable> rejected = IntStream.range(0, 100).mapToObj(n -> lookup(resolver, n)).toList();

        assertThat(rejected).hasSize(100).allSatisfy(thrown -> assertThat(thrown)
                .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasMessage(CourseServiceUnavailableException.DEFAULT_MESSAGE).cause()
                .isInstanceOf(CallNotPermittedException.class));
        assertThat(fake.requestCount()).isEqualTo(requests);
        verifyNoInteractions(provider);
        assertThat(logs.list).as("no line at any level, DEBUG included").isEmpty();
    }

    @Test
    @DisplayName("Given 100 rejections, when the open duration ends, then the lookup 1 ms after it is the first trial: one request "
            + "and no wait (CR Rejections change nothing)")
    void resolve_openBreaker_rejectionsDoNotExtendTheOpenDuration() {
        GatewayCourseCohortClient resolver = openBreaker(breakerOf(2, 2));
        IntStream.range(0, 99).forEach(n -> assertThat(admitted(resolver, n)).as("rejection %s", n + 1).isFalse());
        breakerClock.advance(OPEN_DURATION.minusMillis(1));
        assertThat(admitted(resolver, 99)).as("the 100th, just before the end").isFalse();
        breakerClock.advance(Duration.ofMillis(1));
        assertThat(admitted(resolver, 100)).as("exactly at the end").isFalse();
        breakerClock.advance(Duration.ofMillis(1));
        fake.respond(status(500));
        pauses.clear();
        int requests = fake.requestCount();

        Throwable trial = lookup(resolver, 101);

        assertThat(trial).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(HttpServerErrorException.class);
        assertThat(fake.requestCount() - requests).as("admitted as the first trial: one attempt").isEqualTo(1);
        assertThat(pauses).as("a trial is not retried, so it does not wait").isEmpty();
    }

    @Test
    @DisplayName("An OPEN breaker admits only strictly after the open duration (CR Rejection lasts the open duration)")
    void resolve_openBreaker_admitsOnlyStrictlyAfterTheOpenDuration() {
        GatewayCourseCohortClient resolver = openBreaker(breakerOf(2, 2));
        fake.respond(MEMBER);

        assertRejectedUntilTheOpenDurationEnds(resolver);
    }

    @Test
    @DisplayName("Failing trials reopen the breaker for a full new open duration (CR Failed trials open the breaker again)")
    void resolve_failingTrials_openTheBreakerForAFullNewDuration() {
        GatewayCourseCohortClient resolver = halfOpen(breakerOf(2, 2));

        assertThat(lookup(resolver, 0)).isNotNull();
        assertThat(lookup(resolver, 1)).isNotNull();

        assertThat(admitted(resolver, 2)).isFalse();
        assertRejectedUntilTheOpenDurationEnds(resolver);
    }

    @Test
    @DisplayName("Succeeding trials close the breaker and a 500 is retried again (CR Successful trials close the "
            + "breaker, A trial that recovers on the first attempt)")
    void resolve_succeedingTrials_closeTheBreakerAndRestoreTheRetry() {
        GatewayCourseCohortClient resolver = halfOpen(breakerOf(2, 2));
        int requests = fake.requestCount();
        fake.respond(MEMBER);

        assertThat(outcome(resolver, 0)).isEqualTo(STUDENT_ONLY);
        assertThat(outcome(resolver, 1)).isEqualTo(STUDENT_ONLY);
        assertThat(fake.requestCount() - requests).as("one request per trial").isEqualTo(2);
        fake.respond(status(500));
        assertThat(lookup(resolver, 2)).isNotNull();

        assertThat(fake.requestCount() - requests).as("CLOSED again: the 500 is retried").isEqualTo(4);
        assertThat(admitted(resolver, 3)).as("one recorded failure is below the minimum").isTrue();
    }

    @Test
    @DisplayName("Given the default properties and 3 succeeding trials, when a 4th lookup is resolved, then it is admitted, and 19 "
            + "failing lookups after it are all admitted (CR Successful trials close the breaker)")
    void resolve_succeedingTrials_closeTheBreakerAndEmptyTheWindow() {
        GatewayCourseCohortClient resolver = halfOpen(new CourseClientProperties());
        int requests = fake.requestCount();
        fake.respond(MEMBER);

        IntStream.range(0, TRIALS).forEach(n -> assertThat(outcome(resolver, n)).isEqualTo(STUDENT_ONLY));
        assertThat(fake.requestCount() - requests).as("one request per trial").isEqualTo(TRIALS);
        assertThat(admitted(resolver, TRIALS)).as("the 4th lookup").isTrue();
        assertThat(breakerLines()).extracting(ILoggingEvent::getFormattedMessage).endsWith(CLOSED_FROM_HALF_OPEN);

        fake.respond(FAILS_FAST);
        IntStream.range(0, WINDOW - 1).forEach(n -> assertThat(admitted(resolver, n)).as("failing lookup %s", n + 1).isTrue());
        assertThat(admitted(resolver, WINDOW)).as("1 success and 19 failures fill the new window").isFalse();
    }

    @Test
    @DisplayName("Given an interrupt while waiting before the retry, when 2 lookups are resolved, then each ends with the outcome of its "
            + "failed attempt and the flag is restored, and both count as failures (CR Outcome recorded per lookup)")
    void resolve_interruptedWhileWaiting_isRecordedAsAFailure() {
        fake.respond(status(500));
        GatewayCourseCohortClient resolver = resolver(breakerOf(2, 2), wait -> {
            pauses.add(wait);
            throw new InterruptedException();
        });

        for (int n = 0; n < 2; n++) {
            Throwable thrown = lookup(resolver, n);
            boolean interrupted = Thread.interrupted(); // also clears the flag, so it cannot leak into other tests

            assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                    .hasCauseInstanceOf(HttpServerErrorException.class);
            assertThat(interrupted).as("the interrupt flag is restored").isTrue();
        }

        assertThat(pauses).as("each lookup started a wait").hasSize(2);
        assertThat(fake.requestCount()).as("no retry after the interrupt").isEqualTo(2);
        assertThat(admitted(resolver, 2)).as("2 recorded failures fill the window of 2").isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("trialFailures")
    @DisplayName("A HALF_OPEN trial makes 1 attempt, a CLOSED lookup 2 (CR Attempts by breaker state, No retry in half-open)")
    void resolve_failure_makesTwoAttemptsWhenClosedAndOneAsATrial(String label, Reply failure) {
        CourseClientProperties properties = breakerOf(2, 2);

        assertThat(attemptsOf(resolver(properties), failure)).as("CLOSED").isEqualTo(2);
        assertThat(attemptsOf(halfOpen(properties), failure)).as("HALF_OPEN trial").isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {"cache hit|C10|U10", "blank user id|C10|''", "blank cohort id|''|U10"})
    @DisplayName("A cache hit or a blank id makes no request and is not recorded (CR Lookups that do not reach Cursos are not recorded)")
    void resolve_lookupsThatDoNotReachCursos_areNotRecorded(String label, String cohortId, String userId) {
        inOneHttpRequest();
        fake.respond(MEMBER);
        GatewayCourseCohortClient resolver = resolver();
        int recorded = play(resolver, "10F 9S");

        resolver.findMembership(cohortId, userId);

        assertThat(fake.requestCount()).as("answered without a request").isEqualTo(recorded);
        assertThat(admitted(resolver, recorded)).as("the 20th outcome is still to come").isTrue();
    }

    @Test
    @DisplayName("A cached member is served while the breaker is OPEN (CR A cached success is served while the breaker is open)")
    void resolve_cachedSuccess_isServedWhileTheBreakerIsOpen() {
        inOneHttpRequest();
        GatewayCourseCohortClient resolver = resolver();
        int recorded = play(resolver, "1S 19F");

        assertThat(admitted(resolver, recorded)).as("the breaker is OPEN").isFalse();
        assertThat(resolver.findMembership("C0", "U0")).isEqualTo(STUDENT_ONLY);
        assertThat(fake.requestCount()).isEqualTo(recorded);
    }

    @Test
    @DisplayName("Window 10, minimum 3: 1 success, 5 cache hits and 2 failures open the breaker (design Testing Strategy, AD1)")
    void resolve_cacheHits_doNotDiluteTheWindow() {
        inOneHttpRequest();
        fake.respondInSequence(MEMBER, FAILS_FAST, FAILS_FAST);
        GatewayCourseCohortClient resolver = resolver(breakerOf(10, 3, 3));

        IntStream.range(0, 6).forEach(n -> assertThat(outcome(resolver, 0)).isEqualTo(STUDENT_ONLY));
        lookup(resolver, 1);
        lookup(resolver, 2);

        assertThat(fake.requestCount()).isEqualTo(3);
        assertThat(admitted(resolver, 3)).isFalse();
    }

    @Test
    @DisplayName("Given an OPEN breaker, when the listings are called, then each reaches Cursos and returns its result "
            + "(CR Listings are unaffected by the breaker)")
    void listings_whileTheBreakerIsOpen_stillReachCursos() {
        GatewayCourseCohortClient resolver = openBreaker(breakerOf(2, 2));
        int requests = fake.requestCount();
        fake.respond(OK, JSON, "[]");
        assertThat(resolver.listStudentEnrollments("S1")).isEmpty();
        fake.respond(OK, JSON, "{\"content\":[]}");
        assertThat(resolver.listProfessorCohorts("P1")).isEmpty();

        assertThat(fake.requestCount() - requests).isEqualTo(2);
        assertThat(admitted(resolver, 0)).as("the membership breaker is still OPEN").isFalse();
    }

    @Test
    @DisplayName("Given a fresh client, when 20 listing calls fail, then the next membership lookup is admitted "
            + "(CR Listings are unaffected by the breaker)")
    void listings_failures_areNotRecorded() {
        fake.respond(FAILS_FAST);
        GatewayCourseCohortClient resolver = resolver();

        IntStream.range(0, WINDOW / 2).forEach(n -> {
            assertThat(catchThrowable(() -> resolver.listStudentEnrollments("S1")))
                    .isInstanceOf(CourseServiceUnavailableException.class);
            assertThat(catchThrowable(() -> resolver.listProfessorCohorts("P1")))
                    .isInstanceOf(CourseServiceUnavailableException.class);
        });

        assertThat(fake.requestCount()).isEqualTo(WINDOW);
        assertThat(admitted(resolver, 0)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("breakerTransitions")
    @DisplayName("Given a lookup that changes the state of the breaker, when it is resolved, then the breaker writes "
            + "exactly one line, at the level of the new state (CR One line per transition)")
    void resolve_stateChange_writesOneBreakerLine(String label, boolean afterOpenDuration, Reply reply, int before, Level level,
            String line) {
        CourseClientProperties properties = new CourseClientProperties();
        GatewayCourseCohortClient resolver = afterOpenDuration ? halfOpen(properties) : resolver(properties);
        fake.respond(reply);
        IntStream.range(0, before).forEach(n -> lookup(resolver, n));
        logs.list.clear();

        lookup(resolver, before);

        assertThat(breakerLines()).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .containsExactly(tuple(level, line));
    }

    @Test
    @DisplayName("A full breaker cycle never logs the marker, user id, token or cause messages (CR Secrecy of the breaker lines)")
    void resolve_breakerCycle_neverLogsRequestOrReplyData() {
        resolverLogger.setLevel(Level.DEBUG);
        Reply hostile = FakeCursosServer.reply(500, PROBLEM_JSON, HOSTILE_BODY).withHeader("Retry-After", "1");
        fake.respondInSequence(hostile, hostile, MEMBER, MEMBER, hostile, hostile, hostile, hostile);
        GatewayCourseCohortClient resolver = resolver(breakerOf(2, 2));
        Logger library = (Logger) LoggerFactory.getLogger(LIBRARY_LOGGER);
        ListAppender<ILoggingEvent> libraryLogs = new ListAppender<>();
        Level libraryLevel = library.getLevel();
        boolean libraryAdditive = library.isAdditive();
        libraryLogs.start();
        library.setLevel(Level.DEBUG);
        library.setAdditive(false);
        library.addAppender(libraryLogs);
        List<Throwable> failures = new ArrayList<>();
        try {
            for (int n = 0; n < 8; n++) {
                if (n % 4 == 2) {
                    breakerClock.advance(OPEN_DURATION.plusMillis(1));
                }
                failures.add(catchThrowable(() -> resolver.findMembership(SECRET_COURSE, SECRET_USER)));
            }
        } finally {
            library.detachAppender(libraryLogs);
            library.setAdditive(libraryAdditive);
            library.setLevel(libraryLevel);
            libraryLogs.stop();
        }

        List<Throwable> unavailable = failures.stream().filter(Objects::nonNull).toList();
        assertThat(unavailable).hasSize(6);
        assertThat(breakerLines()).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage).containsExactly(
                tuple(Level.WARN, OPENED_FROM_CLOSED), tuple(Level.INFO, HALF_OPENED), tuple(Level.INFO, CLOSED_FROM_HALF_OPEN),
                tuple(Level.WARN, OPENED_FROM_CLOSED), tuple(Level.INFO, HALF_OPENED), tuple(Level.WARN, OPENED_FROM_HALF_OPEN));
        assertThat(breakerLines()).extracting(ILoggingEvent::getThrowableProxy).containsOnlyNulls();
        assertThat(breakerLines()).extracting(ILoggingEvent::getFormattedMessage).noneMatch(line -> line.contains(SECRET_COURSE));
        String[] forbidden = Stream.concat(Stream.of(SECRET_USER), unavailable.stream()
                .flatMap(failure -> Arrays.stream(forbiddenTexts(failure)))).toArray(String[]::new);
        assertThat(logs.list).as("every line of the client's category, throwables included").isNotEmpty()
                .noneMatch(line -> carries(line, forbidden));
        assertThat(libraryLogs.list).isNotEmpty().noneMatch(line -> carries(line, MARKER, SECRET_USER, STUB_TOKEN, SECRET_COURSE));
    }

    @Test
    @DisplayName("Breaker disabled: nothing is rejected, the retry is not capped (CR Nothing is ever rejected, Retry is not capped)")
    void resolve_breakerDisabled_neverRejectsAndKeepsTheRetry() {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBreakerEnabled(false);
        fake.respond(FAILS_FAST);
        GatewayCourseCohortClient resolver = resolver(properties);

        IntStream.range(0, UNREJECTED_LOOKUPS).forEach(n -> assertThat(lookup(resolver, n))
                .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(HttpStatusCodeException.class));

        assertThat(fake.requestCount()).isEqualTo(UNREJECTED_LOOKUPS);
        assertThat(logs.list).as("one failed-lookup WARN each and no breaker line").hasSize(UNREJECTED_LOOKUPS)
                .allSatisfy(line -> {
                    assertThat(line.getLevel()).isEqualTo(Level.WARN);
                    assertThat(line.getFormattedMessage()).startsWith("Cursos membership call failed");
                });
        fake.respond(status(503));
        assertThat(lookup(resolver, UNREJECTED_LOOKUPS)).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount()).as("two attempts after 50 failures").isEqualTo(UNREJECTED_LOOKUPS + 2);
    }

    private void inOneHttpRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    /** The lines the breaker wrote through the client's logger. */
    private List<ILoggingEvent> breakerLines() {
        return logs.list.stream().filter(line -> line.getFormattedMessage().startsWith(BREAKER_LINES)).toList();
    }

    /** Whether the message of a line, or the message of any throwable in its cause chain, holds any of the texts. */
    private static boolean carries(ILoggingEvent line, String... texts) {
        StringBuilder seen = new StringBuilder(line.getFormattedMessage());
        for (IThrowableProxy proxy = line.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
            seen.append(proxy.getMessage());
        }
        return Arrays.stream(texts).anyMatch(seen.toString()::contains);
    }

    /** Properties with window = minimum calls = {@code window} and the given trial count (half-open at most minimum). */
    private static CourseClientProperties breakerOf(int window, int halfOpenCalls) {
        return breakerOf(window, window, halfOpenCalls);
    }

    private static CourseClientProperties breakerOf(int window, int minimumCalls, int halfOpenCalls) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBreakerWindowSize(window);
        properties.setBreakerMinimumCalls(minimumCalls);
        properties.setBreakerHalfOpenCalls(halfOpenCalls);
        return properties;
    }

    /** Resolves a different cohort and user per index; returns the membership, or what the lookup threw. */
    private Object outcome(GatewayCourseCohortClient resolver, int index) {
        try {
            return resolver.findMembership("C" + index, "U" + index);
        } catch (CourseServiceUnavailableException unavailable) {
            return unavailable;
        }
    }

    /** Like {@link #outcome}, returning only what the lookup threw, or {@code null} on success. */
    private Throwable lookup(GatewayCourseCohortClient resolver, int index) {
        return outcome(resolver, index) instanceof Throwable thrown ? thrown : null;
    }

    /**
     * Resolves one lookup and tells whether it was admitted, that is, whether the client's interceptor chain was
     * entered. The drop interceptor counts down {@link #connectionsToDrop} on every request, whatever its value, and
     * runs before the token interceptor, so the counter moves exactly when an attempt starts. A rejected lookup moves
     * nothing and must also have made no request.
     */
    private boolean admitted(GatewayCourseCohortClient resolver, int index) {
        int requests = fake.requestCount();
        int drops = connectionsToDrop.get();
        lookup(resolver, index);
        boolean entered = connectionsToDrop.get() != drops;
        if (!entered) {
            assertThat(fake.requestCount()).as("a rejected lookup makes no request").isEqualTo(requests);
        }
        return entered;
    }

    /** Plays steps such as {@code "9F 11S"}: 9 failing then 11 succeeding lookups; returns how many were played. */
    private int play(GatewayCourseCohortClient resolver, String steps) {
        Reply[] replies = Arrays.stream(steps.split(" ")).flatMap(step -> Collections.nCopies(
                Integer.parseInt(step.substring(0, step.length() - 1)), step.endsWith("F") ? FAILS_FAST : MEMBER).stream())
                .toArray(Reply[]::new);
        fake.respondInSequence(replies);
        IntStream.range(0, replies.length).forEach(n -> lookup(resolver, n));
        assertThat(fake.requestCount()).as("every recorded lookup was admitted").isEqualTo(replies.length);
        return replies.length;
    }

    /** A client whose breaker has opened on {@code minimum calls} failing lookups; the fake still fails. */
    private GatewayCourseCohortClient openBreaker(CourseClientProperties properties) {
        fake.respond(FAILS_FAST);
        GatewayCourseCohortClient resolver = resolver(properties);
        IntStream.range(0, properties.getBreakerMinimumCalls()).forEach(n -> lookup(resolver, n));
        return resolver;
    }

    /** An opened breaker whose open duration has just passed: the next lookup finds it HALF_OPEN. */
    private GatewayCourseCohortClient halfOpen(CourseClientProperties properties) {
        GatewayCourseCohortClient resolver = openBreaker(properties);
        breakerClock.advance(OPEN_DURATION.plusMillis(1));
        return resolver;
    }

    /** Right after the breaker opened: rejected at half, 1 ms before and exactly at the open duration, then admitted. */
    private void assertRejectedUntilTheOpenDurationEnds(GatewayCourseCohortClient resolver) {
        Duration half = OPEN_DURATION.dividedBy(2);
        breakerClock.advance(half);
        assertThat(admitted(resolver, 0)).as("half the open duration").isFalse();
        breakerClock.advance(half.minusMillis(1));
        assertThat(admitted(resolver, 1)).as("1 ms before the end").isFalse();
        breakerClock.advance(Duration.ofMillis(1));
        assertThat(admitted(resolver, 2)).as("exactly at the end").isFalse();
        breakerClock.advance(Duration.ofMillis(1));
        assertThat(admitted(resolver, 3)).as("1 ms after the end").isTrue();
    }

    /**
     * Resolves one lookup against the failure ({@code null}: a connection error before any reply, twice) and returns
     * the attempts made. For a connection error they are the drops consumed; otherwise the requests that reached the
     * fake. Either way they must match the waits plus one.
     */
    private int attemptsOf(GatewayCourseCohortClient resolver, Reply failure) {
        int requests = fake.requestCount();
        int drops = 2;
        pauses.clear();
        if (failure == null) {
            connectionsToDrop.set(drops);
        } else {
            fake.respond(failure);
        }
        assertThat(lookup(resolver, 0)).isExactlyInstanceOf(CourseServiceUnavailableException.class);
        int attempts = failure == null ? drops - connectionsToDrop.get() : fake.requestCount() - requests;
        assertThat(pauses).as("one wait before each retry").hasSize(attempts - 1);
        assertThat(fake.requestCount() - requests).isEqualTo(failure == null ? 0 : attempts);
        return attempts;
    }

    /**
     * Resolves (C1, U1) once at each offset from the start of the test clock. Every lookup must end unavailable
     * after exactly one request and write exactly one line; the lines are returned in order.
     */
    private List<ILoggingEvent> resolveAt(GatewayCourseCohortClient resolver, List<Duration> offsets) {
        List<ILoggingEvent> written = new ArrayList<>();
        for (Duration offset : offsets) {
            clock.set(offset.toNanos());
            int linesBefore = logs.list.size();
            int requestsBefore = fake.requestCount();

            Throwable thrown = catchThrowable(() -> resolver.findMembership("C1", "U1"));

            assertThat(thrown).isExactlyInstanceOf(CourseServiceUnavailableException.class)
                    .hasCauseInstanceOf(HttpStatusCodeException.class);
            assertThat(fake.requestCount() - requestsBefore).isEqualTo(1);
            assertThat(logs.list.subList(linesBefore, logs.list.size())).hasSize(1);
            written.add(logs.list.get(linesBefore));
        }
        return written;
    }

    /**
     * Resolves with DEBUG on the resolver and on the Spring web and http loggers (the ones that could print a body),
     * capturing all three, and restores the levels afterwards.
     */
    private Throwable resolveWithDebugLogging(GatewayCourseCohortClient resolver) {
        Logger web = (Logger) LoggerFactory.getLogger(WEB_LOGGER);
        Logger http = (Logger) LoggerFactory.getLogger(HTTP_LOGGER);
        Level webLevel = web.getLevel();
        Level httpLevel = http.getLevel();
        resolverLogger.setLevel(Level.DEBUG);
        web.setLevel(Level.DEBUG);
        http.setLevel(Level.DEBUG);
        web.addAppender(logs);
        http.addAppender(logs);
        try {
            return catchThrowable(() -> resolver.findMembership("C1", "U1"));
        } finally {
            web.detachAppender(logs);
            http.detachAppender(logs);
            web.setLevel(webLevel);
            http.setLevel(httpLevel);
        }
    }

    /**
     * The marker, the stub token and the message of every cause of the failure, which may embed a reply body.
     */
    private static String[] forbiddenTexts(Throwable thrown) {
        Stream<String> messages = causeChain(thrown).stream()
                .map(Throwable::getMessage).filter(Objects::nonNull).filter(message -> !message.isBlank());
        return Stream.concat(Stream.of(MARKER, STUB_TOKEN), messages).toArray(String[]::new);
    }

    private static List<Throwable> causeChain(Throwable thrown) {
        return Stream.iterate(thrown, Objects::nonNull, Throwable::getCause).toList();
    }

    private void reply(int status, String contentType, String body, String location) {
        if (location == null) {
            fake.respond(status, contentType, body);
        } else {
            fake.redirect(status, location);
        }
    }

    /**
     * Runs the connect-timeout test only where it proves something: a raw connect to the blackhole must hang until
     * its own timeout. If the network accepts it or rejects it fast (no route, RST, ICMP), the resolver would fail
     * fast too, with or without a connect timeout, so the test is skipped instead of passing vacuously.
     */
    private static void assumeConnectAttemptsHang() {
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(BLACKHOLE_HOST, BLACKHOLE_PORT), PROBE_TIMEOUT_MS);
            Assumptions.abort("the blackhole accepted a connection on this network");
        } catch (SocketTimeoutException hangs) {
            // packets are dropped silently: only a connect timeout can cut the call
        } catch (IOException rejected) {
            Assumptions.abort("the blackhole is rejected fast on this network: " + rejected.getClass().getSimpleName());
        }
    }

    /** Resolver with the default {@link CourseClientProperties}: {@code /api/course}, 500 ms connect, 2500 ms read. */
    private GatewayCourseCohortClient resolver() {
        return resolver(new CourseClientProperties());
    }

    /** Resolver whose configured read timeout is short, so tests need not wait. */
    private GatewayCourseCohortClient resolver(Duration readTimeout) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setReadTimeoutMs(Math.toIntExact(readTimeout.toMillis()));
        return resolver(properties);
    }

    /** Resolver on a frozen clock and a sleeper that records each wait and advances the clock by it. */
    private GatewayCourseCohortClient resolver(CourseClientProperties properties) {
        return resolver(properties, wait -> {
            pauses.add(wait);
            clock.addAndGet(wait.toNanos());
        });
    }

    private GatewayCourseCohortClient resolver(CourseClientProperties properties, CourseRetryPolicy.Sleeper sleeper) {
        return new GatewayCourseCohortClient(gatewayClient(), tokenInterceptor(), properties,
                new CourseRetryPolicy(properties, clock::get, sleeper),
                new CourseCircuitBreaker(properties, breakerClock, resolverLogger),
                new CourseWarningThrottle(properties, clock::get, resolverLogger),
                new CohortRosterCache(properties, java.time.Clock.systemUTC()));
    }

    private ServiceTokenBearerInterceptor tokenInterceptor() {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(STUB_TOKEN);
        return new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
    }

    @Test
    @DisplayName("Given a request context, repeated lookups for the same cohort and user invoke Cursos only once (US-7362)")
    void findMembership_withRequestContext_sameParameters_callsRemoteOnlyOnce() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\",\"can_read\":true}");
        GatewayCourseCohortClient client = resolver();

        CohortMembership first = client.findMembership("C1", "U1");
        CohortMembership second = client.findMembership("C1", "U1");

        assertThat(first).isEqualTo(second);
        assertThat(first.isCohortActive()).isTrue();
        assertThat(fake.requestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Given a request context, lookups for different users or cohorts invoke Cursos separately (US-7362)")
    void findMembership_withRequestContext_differentParameters_callsRemoteForBoth() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\",\"can_read\":true}");
        GatewayCourseCohortClient client = resolver();

        client.findMembership("C1", "U1");
        client.findMembership("C1", "U2");

        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Given a request context, a 404 for one cohort is not reused for another cohort (US-7362 T06)")
    void findMembership_withRequestContext_differentCohorts_callsRemoteForEach() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(404, JSON, "{\"status\":404,\"message\":\"Cohort not found\"}");
        GatewayCourseCohortClient client = resolver();

        client.findMembership("C1", "U1");
        client.findMembership("C2", "U1");
        client.findMembership("C1", "U1");
        client.findMembership("C2", "U1");

        assertThat(fake.requestCount()).isEqualTo(2);
        assertThat(fake.requests()).extracting(FakeCursosServer.CapturedRequest::path)
                .allMatch(path -> path.endsWith("/membership"));
    }

    @Test
    @DisplayName("Given a request context, a 404 response is memoized as none and calls Cursos only once (US-7362)")
    void findMembership_withRequestContext_cursos404_memoizesNoneAndCallsRemoteOnlyOnce() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(404, JSON, "{\"status\":404,\"message\":\"Cohort not found\"}");
        GatewayCourseCohortClient client = resolver();

        CohortMembership first = client.findMembership("C1", "U1");
        CohortMembership second = client.findMembership("C1", "U1");

        assertThat(first).isEqualTo(CohortMembership.none());
        assertThat(second).isEqualTo(CohortMembership.none());
        assertThat(fake.requestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Given a request context, a failed call is not memoized and the next call hits the wire again (US-7362)")
    void findMembership_withRequestContext_failure_doesNotMemoizeAndCallsRemoteAgain() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(500, JSON, "{\"status\":500}");
        GatewayCourseCohortClient client = resolver();

        Throwable thrown = catchThrowable(() -> client.findMembership("C1", "U1"));
        assertThat(thrown).isInstanceOf(CourseServiceUnavailableException.class);
        // US-8067 T01: a 500 is retried once
        assertThat(fake.requestCount()).isEqualTo(2);

        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\",\"can_read\":true}");
        CohortMembership second = client.findMembership("C1", "U1");

        assertThat(second.isCohortActive()).isTrue();
        assertThat(fake.requestCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("Without a request context, repeated calls invoke Cursos every time (US-7362)")
    void findMembership_withoutRequestContext_callsRemoteEachTime() {
        RequestContextHolder.resetRequestAttributes();
        fake.respond(OK, JSON, "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\",\"can_read\":true}");
        GatewayCourseCohortClient client = resolver();

        client.findMembership("C1", "U1");
        client.findMembership("C1", "U1");

        assertThat(fake.requestCount()).isEqualTo(2);
    }

    /**
     * Base client with a trace-like interceptor that sets a wrong {@code Authorization}, so the fake only sees the
     * stub token when the token interceptor runs last, and an interceptor that refuses the first
     * {@link #connectionsToDrop} attempts. A refusal is simulated here because the JDK silently resends a GET when the
     * server closes the connection without a reply, which would hide an attempt from the request count.
     */
    private RestClient gatewayClient() {
        return RestClient.builder()
                .baseUrl(fake.baseUrl())
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().set(HttpHeaders.AUTHORIZATION, "Bearer wrong");
                    return execution.execute(request, body);
                })
                .requestInterceptor((request, body, execution) -> {
                    if (connectionsToDrop.getAndDecrement() > 0) {
                        throw new ConnectException("simulated connection refused");
                    }
                    return execution.execute(request, body);
                })
                .build();
    }
}
