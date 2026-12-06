package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.FakeCursosServer.CapturedRequest;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Behaviour of {@link GatewayCourseCohortClient#findCohortEndDate(String)} against a fake Cursos (Task #9331 B2):
 * {@code GET /course-cohorts/{id}} decides the cohort end date or fails closed, never unlimited.
 */
class GatewayCourseCohortEndDateTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.enrollment.read";
    private static final String STUB_TOKEN = "stub-token";
    private static final String JSON = "application/json";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final int OK = 200;
    private static final String ACTIVE_COHORT =
            "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"start_date\":\"2026-03-01\",\"end_date\":\"2026-11-30\"}";
    private static final LocalDate END_DATE = LocalDate.of(2026, 11, 30);

    @RegisterExtension
    final FakeCursosServer fake = new FakeCursosServer();

    private final AtomicLong clock = new AtomicLong();
    /** Wall time of the circuit breaker; the retry policy and the throttle use {@link #clock}. */
    private final MutableClock breakerClock = new MutableClock();
    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("a 200 with end_date returns it, sent as GET /course-cohorts/{id} with the Cursos service token")
    void findCohortEndDate_ok_returnsEndDate() {
        fake.respond(OK, JSON, ACTIVE_COHORT);

        Optional<LocalDate> endDate = client().findCohortEndDate("C1");

        assertThat(endDate).contains(END_DATE);
        assertThat(fake.requests()).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.path()).isEqualTo("/api/course/course-cohorts/C1");
            assertThat(request.authorization()).isEqualTo("Bearer " + STUB_TOKEN);
        });
    }

    @Test
    @DisplayName("a 404 of Cursos (cohort missing or not active) means no cohort: empty")
    void findCohortEndDate_cursos404_isEmpty() {
        fake.respond(404, JSON, "{\"status\":404,\"message\":\"Cohort not found\"}");

        assertThat(client().findCohortEndDate("C1")).isEmpty();
        assertThat(fake.requestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a 200 for a cohort that is not active means no cohort: empty")
    void findCohortEndDate_inactiveCohort_isEmpty() {
        fake.respond(OK, JSON, "{\"id\":\"C1\",\"status\":\"ARCHIVED\",\"end_date\":\"2026-11-30\"}");

        assertThat(client().findCohortEndDate("C1")).isEmpty();
    }

    @Test
    @DisplayName("a 403 of Cursos (missing scope) fails closed as unavailable")
    void findCohortEndDate_cursos403_isUnavailable() {
        fake.respond(403, JSON, "{\"status\":403}");

        assertUnavailable();
        assertThat(fake.requestCount()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    @DisplayName("a 5xx fails closed as unavailable after the bounded retry")
    void findCohortEndDate_serverError_isUnavailable(int status) {
        fake.respond(status, JSON, "{}");

        assertUnavailable();
        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"403, pending-account", "404, invalid-audience", "404, route-not-found"})
    @DisplayName("a Gateway rejection fails closed as unavailable, even a 404")
    void findCohortEndDate_gatewayRejection_isUnavailable(int status, String type) {
        fake.respond(status, PROBLEM_JSON, "{\"type\":\"https://tpi.utn.frc/errors/" + type + "\"}");

        assertUnavailable();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"id\":\"C1\",\"status\":\"ACTIVE\"}",
        "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":null}",
        "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":\"\"}",
        "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":\"30/11/2026\"}",
        "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":\"2026-11-30T23:59:00\"}",
        "{\"id\":\"C1\",\"status\":\"ACTIVE\",\"end_date\":\"2026-02-30\"}",
        "{\"id\":\"C2\",\"status\":\"ACTIVE\",\"end_date\":\"2026-11-30\"}",
        "null",
        "{not json"
    })
    @DisplayName("a missing, malformed or foreign end date fails closed as unavailable")
    void findCohortEndDate_badBody_isUnavailable(String body) {
        fake.respond(OK, JSON, body);

        assertUnavailable();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    @DisplayName("a blank cohort id makes no request and is empty")
    void findCohortEndDate_blankId_noRequest(String cohortId) {
        assertThat(client().findCohortEndDate(cohortId)).isEmpty();
        assertThat(fake.requestCount()).isZero();
    }

    @Test
    @DisplayName("within one request the end date is asked to Cursos only once per cohort")
    void findCohortEndDate_sameRequest_callsCursosOnce() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respondWith(request -> request.path().endsWith("/C2")
                ? ACTIVE_COHORT.replace("C1", "C2") : ACTIVE_COHORT);
        GatewayCourseCohortClient client = client();

        assertThat(client.findCohortEndDate("C1")).contains(END_DATE);
        assertThat(client.findCohortEndDate("C1")).contains(END_DATE);
        assertThat(client.findCohortEndDate("C2")).contains(END_DATE);

        assertThat(fake.requests()).extracting(CapturedRequest::path)
                .containsExactly("/api/course/course-cohorts/C1", "/api/course/course-cohorts/C2");
    }

    @Test
    @DisplayName("within one request a 404 is memoized as empty")
    void findCohortEndDate_sameRequest_memoizesNotFound() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(404, JSON, "{}");
        GatewayCourseCohortClient client = client();

        assertThat(client.findCohortEndDate("C1")).isEmpty();
        assertThat(client.findCohortEndDate("C1")).isEmpty();
        assertThat(fake.requestCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("a failure is not memoized: the next call in the same request asks Cursos again")
    void findCohortEndDate_failure_isNotMemoized() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respond(403, JSON, "{}");
        GatewayCourseCohortClient client = client();
        assertThatThrownBy(() -> client.findCohortEndDate("C1")).isInstanceOf(CourseServiceUnavailableException.class);

        fake.respond(OK, JSON, ACTIVE_COHORT);

        assertThat(client.findCohortEndDate("C1")).contains(END_DATE);
        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("there is no cache across requests: each request asks Cursos")
    void findCohortEndDate_differentRequests_callCursosEachTime() {
        fake.respond(OK, JSON, ACTIVE_COHORT);
        GatewayCourseCohortClient client = client();

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        client.findCohortEndDate("C1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        client.findCohortEndDate("C1");
        RequestContextHolder.resetRequestAttributes();
        client.findCohortEndDate("C1");
        client.findCohortEndDate("C1");

        assertThat(fake.requestCount()).isEqualTo(4);
    }

    @Test
    @DisplayName("the end date cache does not answer a membership lookup of the same cohort")
    void findCohortEndDate_cache_isSeparateFromMemberships() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        fake.respondWith(request -> request.path().endsWith("/membership")
                ? "{\"course_cohort_id\":\"C1\",\"cohort_status\":\"ACTIVE\",\"role\":\"STUDENT\",\"can_read\":true}"
                : ACTIVE_COHORT);
        GatewayCourseCohortClient client = client();

        assertThat(client.findCohortEndDate("C1")).contains(END_DATE);
        assertThat(client.findMembership("C1", "U1").isCohortActive()).isTrue();

        assertThat(fake.requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("an OPEN breaker rejects the end date lookup without a request: unavailable (B4, shared breaker)")
    void findCohortEndDate_openBreaker_isRejectedWithoutRequest() {
        GatewayCourseCohortClient client = client(breakerOfTwo());
        fake.respond(500, JSON, "{}");
        for (int n = 0; n < 2; n++) {
            String cohortId = "C" + n;
            assertThatThrownBy(() -> client.findMembership(cohortId, "U1"))
                    .isInstanceOf(CourseServiceUnavailableException.class);
        }
        int requests = fake.requestCount();
        fake.respond(OK, JSON, ACTIVE_COHORT);

        assertThatThrownBy(() -> client.findCohortEndDate("C1"))
                .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(CallNotPermittedException.class);
        assertThat(fake.requestCount()).as("rejected before any request").isEqualTo(requests);
    }

    @Test
    @DisplayName("end date lookups that fail with a 5xx count toward the breaker shared with memberships (B4)")
    void findCohortEndDate_serverErrors_openTheSharedBreaker() {
        GatewayCourseCohortClient client = client(breakerOfTwo());
        fake.respond(500, JSON, "{}");
        for (int n = 0; n < 2; n++) {
            String cohortId = "C" + n;
            assertThatThrownBy(() -> client.findCohortEndDate(cohortId))
                    .isInstanceOf(CourseServiceUnavailableException.class);
        }
        int requests = fake.requestCount();

        assertThatThrownBy(() -> client.findMembership("C1", "U1"))
                .isExactlyInstanceOf(CourseServiceUnavailableException.class)
                .hasCauseInstanceOf(CallNotPermittedException.class);
        assertThat(fake.requestCount()).as("the membership is rejected without a request").isEqualTo(requests);
    }

    @Test
    @DisplayName("a HALF_OPEN end date trial makes 1 attempt where a CLOSED lookup makes 2 (B4, attempt cap)")
    void findCohortEndDate_halfOpenTrial_obeysTheAttemptCap() {
        GatewayCourseCohortClient client = client(breakerOfTwo());
        fake.respond(500, JSON, "{}");
        for (int n = 0; n < 2; n++) {
            String cohortId = "C" + n;
            assertThatThrownBy(() -> client.findCohortEndDate(cohortId))
                    .isInstanceOf(CourseServiceUnavailableException.class);
        }
        assertThat(fake.requestCount()).as("CLOSED: each lookup retries once").isEqualTo(4);
        breakerClock.advance(Duration.ofMillis(CourseClientProperties.DEFAULT_BREAKER_OPEN_DURATION_MS + 1L));

        assertThatThrownBy(() -> client.findCohortEndDate("C2"))
                .isExactlyInstanceOf(CourseServiceUnavailableException.class);
        assertThat(fake.requestCount() - 4).as("HALF_OPEN trial: one attempt").isEqualTo(1);
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client().findCohortEndDate("C1"))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    /** Breaker with a window of 2, opened by 2 failures, and 2 half-open trials. */
    private static CourseClientProperties breakerOfTwo() {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setBreakerWindowSize(2);
        properties.setBreakerMinimumCalls(2);
        properties.setBreakerHalfOpenCalls(2);
        return properties;
    }

    private GatewayCourseCohortClient client() {
        return client(new CourseClientProperties());
    }

    private GatewayCourseCohortClient client(CourseClientProperties properties) {
        org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(GatewayCourseCohortEndDateTest.class);
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(STUB_TOKEN);
        return new GatewayCourseCohortClient(RestClient.builder().baseUrl(fake.baseUrl()).build(),
                new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE), properties,
                new CourseRetryPolicy(properties, clock::get, wait -> clock.addAndGet(wait.toNanos())),
                new CourseCircuitBreaker(properties, breakerClock, logger),
                new CourseWarningThrottle(properties, clock::get, logger),
                new CohortRosterCache(properties, java.time.Clock.systemUTC()));
    }
}
